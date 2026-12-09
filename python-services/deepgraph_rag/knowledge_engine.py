"""
知识库检索引擎（混合召回：BM25 + 向量，RRF 融合）
====================================================
本模块由平台内部 `rag_service/rag_engine.py` 迁入 8501 合并服务（Q-03「双引擎收敛」），
承载知识库 9 个端点的检索实现；除数据目录默认值外检索语义保持不变，能力只升级不降级。
`test_merged_contract.py` 以源码标记守卫混合召回、HyDE、重排与索引生命周期。

依赖策略：

- 重依赖（jieba / rank_bm25 / sentence-transformers / faiss / numpy）**全部懒加载**，
  缺失时 `engine_available()` 返回 False，服务按契约返回降级/占位响应——
  CI（只装 fastapi/pytest）无需下载模型即可保持全绿。
- 存储为文件持久化（JSON + numpy + faiss），目录由 `RAG_DATA_DIR` 指定，
  默认 `data/`（已 gitignore）。测试可用该变量隔离。

环境变量：
  RAG_DATA_DIR        数据目录（默认 ./data）
  RAG_EMBED_MODEL     向量模型（默认 BAAI/bge-small-zh-v1.5，走 HF_ENDPOINT 镜像）
  RAG_CHUNK_SIZE      分块字符数（默认 300）
  RAG_CHUNK_OVERLAP   块重叠字符（默认 50）
  DEEPSEEK_API_KEY    生成模型密钥（缺省时 /ask 返回抽取式回答，不调外部 API）
  DEEPSEEK_MODEL      生成模型名（默认 deepseek-chat）
  AI_PROVIDER         生成后端：deepseek（默认，等同旧行为）/ ollama（本地 Ollama）
  OLLAMA_BASE_URL     Ollama 地址（默认 http://localhost:11434）
  OLLAMA_MODEL        Ollama 模型名（默认 qwen2.5:7b-instruct）
  OLLAMA_THINK        留空=模型模板决定；true/false=显式开关；思考内容不进正式答案
"""
from __future__ import annotations

import json
import logging
import os
import re
import threading
import time
from collections import OrderedDict
from pathlib import Path
from typing import Optional

logger = logging.getLogger(__name__)

ENGINE_VERSION = "1.1"   # 1.0 → 1.1：新增 HyDE 查询扩展与 Cross-Encoder 重排

_LOCK = threading.RLock()

# 项目统一口径：HuggingFace 走镜像（docker-compose / deploy/env.production.template /
# rag_service/Dockerfile 均设 hf-mirror）。本地开发若未设，transformers 5.x 的
# AutoProcessor 会向官方站取 model info——本机实测官方站超时，重排模型加载因此报
# "Unrecognized processing class"（表现为模型损坏，实为网络不可达）。
# setdefault：部署方仍可用环境变量覆盖。
os.environ.setdefault("HF_ENDPOINT", "https://hf-mirror.com")


class StoreCorruptedError(RuntimeError):
    """文档存储文件损坏且无法解析时抛出。

    保留"引擎故障"的显式语义：调用方（检索/健康检查）不应把它当作"无结果"静默处理，
    而应向上报错或按契约降级，避免损坏后检索悄悄返回空。
    """

# 可选依赖探测（懒加载 + 可用性标记）
_DEP_ERRORS: list[str] = []


def _record_dep_error(name: str, exc: Exception) -> None:
    _DEP_ERRORS.append(f"{name}: {exc}")


try:
    import numpy as _np
except Exception as e:  # pragma: no cover - 环境相关
    _np = None
    _record_dep_error("numpy", e)

try:
    import jieba as _jieba
except Exception as e:  # pragma: no cover
    _jieba = None
    _record_dep_error("jieba", e)

try:
    from rank_bm25 import BM25Okapi as _BM25Okapi
except Exception as e:  # pragma: no cover
    _BM25Okapi = None
    _record_dep_error("rank_bm25", e)

try:
    import faiss as _faiss
except Exception as e:  # pragma: no cover
    _faiss = None
    _record_dep_error("faiss", e)

# Windows 实测坑（2026-11-15）：torch(cu126) 就绪后，首次加载 pyarrow.dataset 的 C 扩展会
# 触发 access violation（0xC0000005，进程直接死亡，Python 层 catch 不到正常异常）。
# 在 sentence_transformers 之前预加载即可规避——datasets 内部 `import pyarrow.dataset`
# 会命中 sys.modules，不再二次加载。CI 只装轻依赖时这里静默跳过（ImportError），
# 与"重依赖缺失"的既有语义一致。
try:
    import pyarrow.dataset as _pa_dataset  # noqa: F401
except Exception as e:  # pragma: no cover
    _pa_dataset = None
    _record_dep_error("pyarrow.dataset", e)

try:
    from sentence_transformers import SentenceTransformer as _SentenceTransformer
except Exception as e:  # pragma: no cover
    _SentenceTransformer = None
    _record_dep_error("sentence-transformers", e)

try:
    from sentence_transformers import CrossEncoder as _CrossEncoder
except Exception as e:  # pragma: no cover
    _CrossEncoder = None
    _record_dep_error("cross-encoder", e)


def engine_available() -> bool:
    """混合检索所需的最低依赖集合是否齐备（不含网络/模型下载）。"""
    return all([_np, _jieba, _BM25Okapi, _faiss, _SentenceTransformer])


def dep_errors() -> list[str]:
    return list(_DEP_ERRORS)


def embed_model_name() -> str:
    """向量模型名（`.env` 的 RAG_EMBED_MODEL 可覆盖）。默认值只在这里出现一份：
    健康检查上报的模型必须与真正加载/写入索引元数据的那个同名，分开写字面量迟早漂移。"""
    return os.getenv("RAG_EMBED_MODEL", "BAAI/bge-small-zh-v1.5")


def embed_model_cached(model_name: Optional[str] = None) -> bool:
    """嵌入模型是否已本地缓存（**不触发联网**）。

    语义：仅检查本地 HF 缓存是否已有该模型的实质文件，绝不发起网络请求。
    用途：
      1) `_get_model` 命中缓存时以 `local_files_only=True` 离线加载——否则
         `SentenceTransformer` 即便文件已缓存也会向 HF 发连通性探测请求，
         离线 / CI 环境会因此长时间挂起；
      2) 真实引擎测试门禁：模型未缓存则跳过而非联网挂起。
    """
    if not engine_available():
        return False
    model_name = model_name or embed_model_name()
    try:
        from huggingface_hub import try_to_load_from_cache
        # config_sentence_transformers.json 是 sentence-transformers 加载任一模型
        # 都会落盘的标记文件，命中即代表该模型已被完整缓存。
        return try_to_load_from_cache(
            model_name, "config_sentence_transformers.json") is not None
    except Exception:
        # huggingface_hub 不可用 / 探测异常：回退到文件系统检查（同样免联网）。
        norm = model_name.replace("/", "--")
        for base in (
            os.path.join(os.getenv("HF_HUB_CACHE", ""), "hub") if os.getenv("HF_HUB_CACHE") else "",
            os.path.join(os.getenv("HF_HOME", os.path.expanduser("~/.cache/huggingface")), "hub"),
        ):
            cache = Path(base) / f"models--{norm}" / "snapshots"
            if cache.exists() and any(p.suffix in {".safetensors", ".bin", ".json"}
                                      for p in cache.rglob("*") if p.is_file()):
                return True
        return False


def _hf_cached(model_name: str, probe_file: str = "config.json") -> bool:
    """通用 HF 缓存探测（**不联网**）。

    与 `embed_model_cached` 的区别：后者探 `config_sentence_transformers.json`，
    只有 SentenceTransformer 形态的仓库才有；CrossEncoder 仓库（如 bge-reranker-base）
    不含该文件，复用它会被误判成"未缓存"从而发起联网探测。
    """
    try:
        from huggingface_hub import try_to_load_from_cache
        # 命中返回本地路径(str)；确定不存在返回 _CACHED_NO_EXIST；不在缓存返回 None
        return isinstance(try_to_load_from_cache(model_name, probe_file), str)
    except Exception:
        pass
    norm = model_name.replace("/", "--")
    for base in (
        os.path.join(os.getenv("HF_HUB_CACHE", ""), "hub") if os.getenv("HF_HUB_CACHE") else "",
        os.path.join(os.getenv("HF_HOME", os.path.expanduser("~/.cache/huggingface")), "hub"),
    ):
        snap = Path(base) / f"models--{norm}" / "snapshots"
        if snap.exists() and any(p.name == probe_file for p in snap.rglob("*") if p.is_file()):
            return True
    return False


def rerank_enabled() -> bool:
    """Cross-Encoder 重排开关。默认开启；模型不可用/加载失败时自动降级为不重排。"""
    return os.getenv("RAG_RERANK_ENABLED", "true").strip().lower() in ("1", "true", "yes", "on")


def rerank_model_name() -> str:
    return os.getenv("RAG_RERANK_MODEL", "BAAI/bge-reranker-base")


def rerank_pool() -> int:
    """进入重排的候选数（RRF 融合后池大小）。"""
    try:
        return max(1, min(int(os.getenv("RAG_RERANK_POOL", "20")), 50))
    except ValueError:
        return 20


def rerank_max_length() -> int:
    try:
        return max(64, min(int(os.getenv("RAG_RERANK_MAX_LENGTH", "512")), 1024))
    except ValueError:
        return 512


def hyde_enabled() -> bool:
    """HyDE 查询扩展开关。默认开启；LLM 不可用/超时/无密钥时自动回退原 query。"""
    return os.getenv("RAG_HYDE_ENABLED", "true").strip().lower() in ("1", "true", "yes", "on")


def hyde_timeout() -> float:
    try:
        return max(1.0, float(os.getenv("RAG_HYDE_TIMEOUT", "8")))
    except ValueError:
        return 8.0


def hyde_allow_ollama() -> bool:
    """Ollama 是否参与 HyDE。默认 False：本地 7B/8B 单次生成常 5–15s，
    在 /ask 上再叠一次会把端到端推到不可用；需要时显式置 true。"""
    return os.getenv("RAG_HYDE_ALLOW_OLLAMA", "false").strip().lower() in ("1", "true", "yes", "on")


def engine_functional() -> bool:
    """引擎是否**真实可用**：重依赖齐备 **且** 嵌入模型已本地缓存（可离线加载）。

    区别于 `engine_available()`（仅检查 import 层依赖齐备）：本函数 additionally
    要求嵌入模型已缓存，使真实引擎用例既能在无网环境安全运行（`local_files_only`
    加载），也能在模型未缓存时被 `requires_engine` 收敛跳过，而非联网挂起。
    """
    return engine_available() and embed_model_cached()


# ---------------------------------------------------------------- 存储目录

def data_dir() -> Path:
    """数据目录：`RAG_DATA_DIR` 显式指定优先，否则 `deepgraph_rag/data/knowledge`。

    **为什么不默认沿用 8002 的 `rag_service/data`**：本地启动器在收敛窗口内仍可能把
    8002 拉起来（其退役在 3B-2 处理），两个进程同时写同一个 JSON/FAISS 目录必然互相
    覆盖。收敛时已把原语料整体**拷贝**到本目录（见 docs/阶段3_批次3B1 报告），因此
    默认走自有目录既保住既有语料，又杜绝双写。
    """
    override = os.getenv("RAG_DATA_DIR")
    if override:
        return Path(override)
    return Path(__file__).resolve().parent / "data" / "knowledge"


def _course_dir(course_id: int) -> Path:
    return data_dir() / f"course_{course_id}"


def _docs_path() -> Path:
    return data_dir() / "documents.json"


# ---------------------------------------------------------------- 文档存储

# 全局文档表： {id: {id, course_id, document_name, content}}
_DOCS: dict[int, dict] = {}
_NEXT_ID = 1
_loaded = False

# 已建索引标记： {course_id: {"indexed_chunks": n, "doc_ids": [...], "built_at": ts}}
_INDEX_META: dict[int, dict] = {}

# 检索热路径缓存：chunks / 分词 / BM25 / FAISS 索引按课程常驻内存。
# 用文件 mtime+size 做签名，索引重建或删除后自动失效，避免多进程重建时读到旧索引。
_COURSE_RUNTIME: dict[int, dict] = {}


def _load_store() -> None:
    """载入全局文档表。

    损坏恢复语义：文件存在但解析失败时，**不静默清空**——先把损坏文件另存为
    `.corrupt` 以便排查，再抛出 `StoreCorruptedError`，让上层（检索/健康检查）显式
    感知引擎故障，而不是返回空结果伪装成功。正常载入后才置 `_loaded`。
    """
    global _NEXT_ID, _loaded
    if _loaded:
        return
    path = _docs_path()
    if path.exists():
        try:
            payload = json.loads(path.read_text(encoding="utf-8"))
        except (json.JSONDecodeError, ValueError, OSError) as exc:
            quarantined = _quarantine_corrupt(path)
            raise StoreCorruptedError(
                f"文档存储损坏（{exc}），已隔离至 {quarantined.name}"
            ) from exc
        _DOCS.clear()
        _DOCS.update({int(k): v for k, v in payload.get("documents", {}).items()})
        _INDEX_META.clear()
        _INDEX_META.update({int(k): v for k, v in payload.get("indexes", {}).items()})
        _NEXT_ID = payload.get("next_id", max(_DOCS, default=0) + 1)
    _loaded = True


def _quarantine_corrupt(path: Path) -> Path:
    """把损坏的存储文件改名保留（加时间戳），供事后排查而非直接删除。"""
    from datetime import datetime

    stamp = datetime.now().strftime("%Y%m%d%H%M%S")
    target = path.with_name(f"{path.name}.corrupt.{stamp}")
    try:
        os.replace(path, target)
    except OSError:
        # 改名失败（例如同秒冲突）时退回带随机后缀，确保原文件不被后续写入覆盖
        target = path.with_name(f"{path.name}.corrupt.{stamp}.{os.getpid()}")
        try:
            os.replace(path, target)
        except OSError:
            pass
    return target


def _atomic_write_text(path: Path, text: str) -> None:
    """先写临时文件再 os.replace 原子替换，避免进程崩溃留下半截 JSON。"""
    _atomic_write_bytes(path, text.encode("utf-8"))


def _atomic_write_bytes(path: Path, payload: bytes) -> None:
    """字节级原子替换落盘（先写临时文件、flush/fsync 再 os.replace）。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(f".{path.name}.tmp")
    try:
        with open(tmp, "wb") as fh:
            fh.write(payload)
            fh.flush()
            os.fsync(fh.fileno())
        os.replace(tmp, path)
    finally:
        if tmp.exists():
            try:
                tmp.unlink()
            except OSError:
                pass


def _save_store() -> None:
    _atomic_write_text(
        _docs_path(),
        json.dumps(
            {
                "version": ENGINE_VERSION,
                "next_id": _NEXT_ID,
                "documents": {str(k): v for k, v in _DOCS.items()},
                "indexes": {str(k): v for k, v in _INDEX_META.items()},
            },
            ensure_ascii=False,
            indent=2,
        ),
    )


def reset_store() -> None:
    """清空<b>进程内</b>存储（契约测试隔离用）。

    <p><b>不删磁盘</b>（2026-11-15 修正：原注释写「清空并重建」，实际既不删盘也不重建）。
    落盘快照由 docs / index / faiss 多份文件组成，按名字猜测删除存在误删索引的风险，
    因此重建不在此处实现——正确流程是「停 RAG 服务 → 清空 ``RAG_DATA_DIR`` → 重启 → 重新灌库」。
    调用本函数后 ``_loaded=False``，下次访问会重新从磁盘加载现有快照。</p>
    """
    global _NEXT_ID, _loaded, _HYDE_FAIL_COUNT, _HYDE_FAIL_UNTIL
    with _LOCK:
        _DOCS.clear()
        _INDEX_META.clear()
        _COURSE_RUNTIME.clear()
        with _SEARCH_CACHE_LOCK:
            _SEARCH_CACHE.clear()
        with _HYDE_CACHE_LOCK:
            _HYDE_CACHE.clear()
            _HYDE_FAIL_COUNT = 0
            _HYDE_FAIL_UNTIL = 0.0
        _model_holder["model"] = None
        _NEXT_ID = 1
        _loaded = False


def add_document(course_id: int, document_name: str, content: str) -> dict:
    global _NEXT_ID
    with _LOCK:
        _load_store()
        doc_id = _NEXT_ID
        _NEXT_ID += 1
        doc = {
            "id": doc_id,
            "course_id": course_id,
            "document_name": document_name,
            "content": content,
        }
        _DOCS[doc_id] = doc
        # 新增资料后旧索引不再覆盖最新语料；必须失效并要求重新 build，
        # 否则检索会继续命中旧 chunk，且从响应上完全看不出资料已变。
        _invalidate_course_index(course_id)
        _save_store()
        return dict(doc)


def get_document(document_id: int) -> Optional[dict]:
    with _LOCK:
        _load_store()
        doc = _DOCS.get(document_id)
        return dict(doc) if doc else None


def update_document(document_id: int, content: str) -> Optional[dict]:
    with _LOCK:
        _load_store()
        doc = _DOCS.get(document_id)
        if not doc:
            return None
        doc["content"] = content
        # 改内容同样会让旧 chunk 与原文不一致；失效后按既有契约提示重新建索引。
        _invalidate_course_index(doc["course_id"])
        _save_store()
        return dict(doc)


def delete_document(document_id: int) -> Optional[dict]:
    with _LOCK:
        _load_store()
        doc = _DOCS.pop(document_id, None)
        if not doc:
            return None
        _invalidate_course_index(doc["course_id"])
        _save_store()
        return dict(doc)


def list_documents(course_id: Optional[int] = None) -> list[dict]:
    with _LOCK:
        _load_store()
        docs = [dict(d) for d in _DOCS.values()]
    if course_id is not None:
        docs = [d for d in docs if d["course_id"] == course_id]
    return sorted(docs, key=lambda d: d["id"])


def index_status(course_id: int) -> Optional[dict]:
    with _LOCK:
        _load_store()
        meta = _INDEX_META.get(course_id)
        return dict(meta) if meta else None


def _invalidate_course_index(course_id: int) -> None:
    """文档变更后该课程索引视为过期（检索时回退降级语义，需重新 build）。

    同时删除 `index.*` 与 `chunks.json`，避免旧分块残留被检索复用。
    """
    meta = _INDEX_META.pop(course_id, None)
    if meta:
        cdir = _course_dir(course_id)
        for f in list(cdir.glob("index.*")) + [cdir / "chunks.json"]:
            try:
                f.unlink(missing_ok=True)
            except OSError:
                pass


# ---------------------------------------------------------------- 分块与分词

_SENT_SPLIT = re.compile(r"(?<=[。！？；!?;\n])")


def chunk_text(text: str, chunk_size: int, overlap: int) -> list[str]:
    """按句子边界聚合的定长滑窗分块，兼容中英文标点。"""
    chunk_size = max(50, chunk_size)
    overlap = max(0, min(overlap, chunk_size - 10))
    sentences = [s for s in _SENT_SPLIT.split(text) if s and s.strip()]
    if not sentences:
        return [text.strip()] if text.strip() else []

    chunks: list[str] = []
    buf = ""
    for sent in sentences:
        if len(buf) + len(sent) <= chunk_size:
            buf += sent
        else:
            if buf:
                chunks.append(buf.strip())
            # 单句超长时硬切
            while len(sent) > chunk_size:
                chunks.append(sent[:chunk_size].strip())
                sent = sent[chunk_size - overlap:]
            buf = buf[overlap:] + sent if buf and overlap else sent
    if buf.strip():
        chunks.append(buf.strip())
    return [c for c in chunks if c]


def tokenize(text: str) -> list[str]:
    if _jieba is None:  # pragma: no cover - 依赖缺失时不参与 BM25
        return text.lower().split()
    return [t.strip().lower() for t in _jieba.cut_for_search(text) if t.strip()]


# ---------------------------------------------------------------- 向量模型

_model_holder: dict = {"model": None}


def _get_model():
    if _model_holder["model"] is None:
        model_name = embed_model_name()
        load_kwargs: dict = {}
        # 模型已本地缓存时强制 offline 加载：SentenceTransformer 默认即便文件已缓存
        # 也会向 HF 发连通性探测请求，离线 / CI 环境会因此长时间挂起；local_files_only=True
        # 直接读缓存规避该问题。未缓存时保留在线行为，以支持首次部署下载模型。
        if embed_model_cached(model_name):
            load_kwargs["local_files_only"] = True
        _model_holder["model"] = _SentenceTransformer(model_name, **load_kwargs)
    return _model_holder["model"]


def _as_unit_vectors(vecs):
    """把向量矩阵按行 L2 归一化（模型已 normalize，此处兜底并保证幂等）。

    输入可为 1D 或 2D；返回 float32 的 2D 数组。零向量保持为全 0（除零保护）。
    维度不匹配的输入直接抛 ValueError，交由上层按引擎故障处理。
    """
    arr = _np.asarray(vecs, dtype="float32")
    if arr.ndim == 1:
        arr = arr.reshape(1, -1)
    if arr.ndim != 2:
        raise ValueError(f"向量维度非法：期望 1D/2D，实际 ndim={arr.ndim}")
    norms = _np.linalg.norm(arr, axis=1, keepdims=True)
    norms = _np.where(norms == 0, 1.0, norms)
    return arr / norms


def _embed(texts: list[str]):
    model = _get_model()
    vecs = model.encode(
        texts,
        normalize_embeddings=True,
        show_progress_bar=False,
        batch_size=16,
    )
    return _as_unit_vectors(vecs)


# ---------------------------------------------------------------- 索引构建 / 检索

# ---------------------------------------------------------------- 召回与融合（可独立测试）

# RRF 融合常数：与历史实现严格保持一致（原代码 k0=60.0），改此值会影响排名语义。
RRF_K = 60.0


def bm25_rank(corpus_tokens: list[list[str]], query_tokens: list[str],
              pool: int, bm25=None) -> list[tuple[int, float]]:
    """BM25 召回：返回按分数降序、仅保留正分、截断到 pool 的 (chunk_idx, score)。

    空查询 / 纯标点（分词后为空） / 全未知词都返回 []，不抛异常。
    传入已构建好的 `bm25` 时复用其统计量，避免每次查询重建整个语料的 BM25。
    """
    if _BM25Okapi is None or not query_tokens or not corpus_tokens:
        return []
    if not any(corpus_tokens):
        return []
    scorer = bm25 if bm25 is not None else _BM25Okapi(corpus_tokens)
    scores = scorer.get_scores(query_tokens)
    ranked = sorted(range(len(scores)), key=lambda i: scores[i], reverse=True)
    return [(i, float(scores[i])) for i in ranked[:pool] if scores[i] > 0]


def vector_rank_from_index(index, query_vec, pool: int) -> list[tuple[int, float]]:
    """在 FAISS IndexFlatIP 上取回 top-`pool`，过滤 -1（无命中）。

    空索引（ntotal==0）返回 []；查询向量维度与索引维度不符抛 ValueError，
    交由调用方按引擎故障处理，而不是静默返回空。
    """
    qv = _np.asarray(query_vec, dtype="float32")
    if qv.ndim == 1:
        qv = qv.reshape(1, -1)
    if index.ntotal == 0:
        return []
    if qv.shape[1] != index.d:
        raise ValueError(f"查询向量维度({qv.shape[1]})与索引维度({index.d})不匹配")
    D, I = index.search(_np.ascontiguousarray(qv), min(pool, index.ntotal))
    return [(int(i), float(d)) for d, i in zip(D[0], I[0]) if i >= 0]


def rrf_fuse(*rank_lists, top_k: int, k: float = RRF_K) -> list[tuple[int, float]]:
    """Reciprocal Rank Fusion：score(d) = Σ_各路 1/(k + rank + 1)，rank 为 0 基排名。

    每个入参是一路的有序命中（元素为 (idx, score) 元组或纯 idx）。返回按融合分降序、
    截断到 top_k 的 (idx, fused_score) 列表。同一元素在多路命中会累加。
    """
    fused: dict[int, float] = {}
    for hits in rank_lists:
        for rank, hit in enumerate(hits):
            idx = hit[0] if isinstance(hit, tuple) else hit
            fused[idx] = fused.get(idx, 0.0) + 1.0 / (k + rank + 1)
    return sorted(fused.items(), key=lambda kv: kv[1], reverse=True)[:top_k]


# ---------------------------------------------------------------- Cross-Encoder 重排

_reranker_holder: dict = {"model": None, "failed": False}


def _get_reranker():
    """懒加载 CrossEncoder。失败一次即置 failed，后续请求直接降级——不在热路径反复重试。"""
    if _reranker_holder["failed"]:
        return None
    if _reranker_holder["model"] is None:
        if _CrossEncoder is None:
            _reranker_holder["failed"] = True
            return None
        name = rerank_model_name()
        # transformers 5.x 对 XLMRoberta **slow** tokenizer 的 AutoProcessor 识别失败
        # （实测 bge-reranker-base 报 "Unrecognized processing class"），强制 fast 可正常加载。
        kwargs: dict = {"max_length": rerank_max_length(),
                        "tokenizer_args": {"use_fast": True}}
        if _hf_cached(name):
            kwargs["local_files_only"] = True
        try:
            _reranker_holder["model"] = _CrossEncoder(name, **kwargs)
        except Exception as e:  # pragma: no cover - 环境相关
            _record_dep_error("cross-encoder-load", e)
            logger.warning("Cross-Encoder 加载失败，本次退回 RRF 排序：%s", e)
            _reranker_holder["failed"] = True
            return None
    return _reranker_holder["model"]


def rerank_candidates(query: str, candidates: list[dict], top_k: int) -> list[dict]:
    """对 RRF 候选做 Cross-Encoder 重排，取前 `top_k`。

    契约：模型不可用 / 打分异常 / 候选不足 2 条 → **原样截断**返回，不改变原有排序语义。
    重排分写入附加字段 `rerank_score`（Java 侧 parse 只读已知字段，不受影响）。
    """
    if not candidates:
        return []
    if not rerank_enabled() or len(candidates) <= 1:
        return candidates[:top_k]
    model = _get_reranker()
    if model is None:
        return candidates[:top_k]
    try:
        pairs = [(query, c.get("snippet", "")) for c in candidates]
        scores = model.predict(pairs, batch_size=16, show_progress_bar=False)
        order = sorted(range(len(candidates)), key=lambda i: float(scores[i]), reverse=True)
        out: list[dict] = []
        for i in order[:top_k]:
            item = dict(candidates[i])
            item["rerank_score"] = round(float(scores[i]), 4)
            out.append(item)
        return out
    except Exception as e:  # pragma: no cover - 环境相关
        _record_dep_error("cross-encoder-predict", e)
        logger.warning("Cross-Encoder 打分失败，退回 RRF 排序：%s", e)
        return candidates[:top_k]


def rerank_status() -> dict:
    """health 用：如实上报重排能力（未加载 ≠ 不可用，只有失败才写 failed）。"""
    return {
        "enabled": rerank_enabled(),
        "model": rerank_model_name(),
        "cached": _hf_cached(rerank_model_name()),
        "loaded": _reranker_holder["model"] is not None,
        "failed": _reranker_holder["failed"],
    }


def build_course_index(course_id: int) -> dict:
    """为该课程全部文档建混合索引（BM25 + FAISS 向量），落盘持久化。

    返回 {success, indexed_chunks, error?}。依赖缺失时 success=False，
    调用方（rag_service）按契约降级，不抛异常。
    """
    if not engine_available():
        return {
            "success": False,
            "indexed_chunks": 0,
            "error": "引擎依赖未安装：" + "; ".join(dep_errors())
            + "。请 pip install -r requirements-engine.txt 后重启服务。",
        }
    docs = list_documents(course_id)
    if not docs:
        return {"success": False, "indexed_chunks": 0,
                "error": f"课程 {course_id} 尚无文档，无法建索引"}

    chunk_size = int(os.getenv("RAG_CHUNK_SIZE", "300"))
    overlap = int(os.getenv("RAG_CHUNK_OVERLAP", "50"))

    chunks: list[dict] = []
    for doc in docs:
        for i, piece in enumerate(chunk_text(doc["content"], chunk_size, overlap)):
            chunks.append({
                "doc_id": doc["id"],
                "doc_name": doc["document_name"],
                "chunk_no": i,
                "text": piece,
            })
    if not chunks:
        return {"success": False, "indexed_chunks": 0, "error": "文档内容为空，无有效分块"}

    with _LOCK:
        vectorized = _embed([c["text"] for c in chunks])  # 一次批量编码

        index = _faiss.IndexFlatIP(vectorized.shape[1])
        index.add(vectorized)

        cdir = _course_dir(course_id)
        cdir.mkdir(parents=True, exist_ok=True)
        # faiss 的 C++ 文件 API 在 Windows 非 ASCII 路径下不可用（本仓库目录含中文），
        # 故用内存序列化自行落盘（同样走原子替换，避免崩溃留半截索引）。
        _atomic_write_bytes(
            cdir / "index.faiss",
            _np.ascontiguousarray(_faiss.serialize_index(index)).tobytes(),
        )
        _atomic_write_text(cdir / "chunks.json", json.dumps(chunks, ensure_ascii=False))
        _INDEX_META[course_id] = {
            "indexed_chunks": len(chunks),
            "doc_ids": [d["id"] for d in docs],
            "embed_model": embed_model_name(),
        }
        _COURSE_RUNTIME.pop(course_id, None)
        with _SEARCH_CACHE_LOCK:
            _SEARCH_CACHE.clear()
        _save_store()
    return {"success": True, "indexed_chunks": len(chunks)}


def _load_course_chunks(course_id: int) -> Optional[list[dict]]:
    path = _course_dir(course_id) / "chunks.json"
    if not path.exists():
        return None
    return json.loads(path.read_text(encoding="utf-8"))


def _course_files_signature(course_dir: Path):
    """索引文件的 mtime+size 签名；任一文件缺失返回 None。"""
    parts = []
    for name in ("chunks.json", "index.faiss"):
        path = course_dir / name
        if not path.exists():
            return None
        stat = path.stat()
        parts.append((name, stat.st_mtime_ns, stat.st_size))
    return tuple(parts)


def _load_course_runtime(course_id: int) -> Optional[dict]:
    """按课程懒加载并缓存检索运行时（chunks / BM25 / FAISS）。

    文件签名变化（重建、删除、外部进程覆写）时自动重载，避免读到旧索引。
    """
    course_dir = _course_dir(course_id)
    signature = _course_files_signature(course_dir)
    if signature is None:
        _COURSE_RUNTIME.pop(course_id, None)
        return None
    cached = _COURSE_RUNTIME.get(course_id)
    if cached and cached.get("signature") == signature:
        return cached
    with _LOCK:
        cached = _COURSE_RUNTIME.get(course_id)
        if cached and cached.get("signature") == signature:
            return cached
        chunks = json.loads((course_dir / "chunks.json").read_text(encoding="utf-8"))
        corpus_tokens = [tokenize(chunk["text"]) for chunk in chunks]
        bm25 = _BM25Okapi(corpus_tokens) if (_BM25Okapi is not None and corpus_tokens) else None
        raw = _np.frombuffer((course_dir / "index.faiss").read_bytes(), dtype=_np.uint8)
        index = _faiss.deserialize_index(raw)
        runtime = {
            "signature": signature,
            "chunks": chunks,
            "corpus_tokens": corpus_tokens,
            "bm25": bm25,
            "index": index,
        }
        _COURSE_RUNTIME[course_id] = runtime
        return runtime


def clear_course_index(course_id: int) -> None:
    with _LOCK:
        _load_store()
        _INDEX_META.pop(course_id, None)
        _COURSE_RUNTIME.pop(course_id, None)
        with _SEARCH_CACHE_LOCK:
            _SEARCH_CACHE.clear()
        cdir = _course_dir(course_id)
        if cdir.exists():
            for f in cdir.glob("index.*"):
                f.unlink(missing_ok=True)
            (cdir / "chunks.json").unlink(missing_ok=True)
        _save_store()


def search(query: str, course_id: Optional[int], top_k: int) -> Optional[list[dict]]:
    """混合检索。课程无有效索引时返回 None（调用方决定降级语义）。

    返回 [{"document_id","document_name","relevance_score","snippet"}...]，
    分数为 RRF 融合后的归一化相对分（0~1）。
    """
    if not engine_available() or course_id is None:
        return None
    with _LOCK:
        _load_store()
        meta = _INDEX_META.get(course_id)
    if not meta:
        return None
    runtime = _load_course_runtime(course_id)
    if not runtime:
        return None
    chunks = runtime["chunks"]
    if not chunks:
        return None

    top_k = max(1, min(top_k or 5, 50))
    cache_key = (course_id, (query or "").strip(), top_k, runtime["signature"])
    now = time.monotonic()
    if _SEARCH_CACHE_TTL > 0:
        with _SEARCH_CACHE_LOCK:
            cached = _SEARCH_CACHE.get(cache_key)
            if cached and now - cached[0] < _SEARCH_CACHE_TTL:
                _SEARCH_CACHE.move_to_end(cache_key)
                return [dict(item) for item in cached[1]]
            if cached:
                _SEARCH_CACHE.pop(cache_key, None)
    # 召回池：兼顾 top_k×4、重排池与下限 20 —— 重排要有比 top_k 更宽的候选面才有意义
    pool = max(top_k * 4, rerank_pool() if rerank_enabled() else 20, 20)

    # --- BM25 支路（始终用原 query：假设答案只在向量空间生效）---
    bm25_scores = bm25_rank(runtime["corpus_tokens"], tokenize(query), pool, runtime["bm25"])

    # --- HyDE：生成假设答案，仅替换向量支路的查询文本 ---
    hyde_text = _hyde_generate(query)
    vec_query = hyde_text or query

    # --- 向量支路 ---
    vec_scores: list[tuple[int, float]] = []
    index = runtime.get("index")
    if index is not None:
        qv = _embed([vec_query])
        vec_scores = vector_rank_from_index(index, qv, pool)

    if not bm25_scores and not vec_scores:
        return []

    # --- RRF 融合（先取重排池，重排后再截 top_k）---
    ordered = rrf_fuse(bm25_scores, vec_scores, top_k=pool)
    if not ordered:
        return []
    max_rrf = ordered[0][1] or 1.0

    candidates = []
    for i, rrf in ordered:
        c = chunks[i]
        candidates.append({
            "document_id": c["doc_id"],
            "document_name": c["doc_name"],
            "relevance_score": round(min(1.0, rrf / max_rrf), 4),
            "snippet": c["text"][:500],
            "retrieval": "HYDE" if hyde_text else "QUERY",
        })

    result = rerank_candidates(query, candidates, top_k)
    if result and _SEARCH_CACHE_TTL > 0:
        with _SEARCH_CACHE_LOCK:
            _SEARCH_CACHE[cache_key] = (now, [dict(item) for item in result])
            _SEARCH_CACHE.move_to_end(cache_key)
            while len(_SEARCH_CACHE) > _SEARCH_CACHE_MAX:
                _SEARCH_CACHE.popitem(last=False)
    return result


# ---------------------------------------------------------------- HyDE（查询扩展）

_HYDE_PROMPT = (
    "以课程教材的口吻，写一段不超过 150 字的解释段落，直接回答下面的问题。"
    "只输出段落正文：不要分点、不要复述问题、不要写“根据资料”这类开场。"
)

# HyDE 是检索里唯一的外网 LLM 调用（本机实测约 300ms）。同一问题在短 TTL 内复用
# 假设答案，不改变单次检索语义；缓存键带 provider，切换模型不会串结果。
_HYDE_CACHE: "OrderedDict[tuple[str, str], tuple[float, str]]" = OrderedDict()
_HYDE_CACHE_LOCK = threading.Lock()
_HYDE_CACHE_MAX = max(16, int(os.getenv("RAG_HYDE_CACHE_MAX", "512")))
_HYDE_CACHE_TTL = max(0.0, float(os.getenv("RAG_HYDE_CACHE_TTL", "300")))

# HyDE 熔断：密钥失效（401）或持续超时时，每次检索都白等一个外网往返。
# 连续失败达到阈值后冷却一段时间，期间直接回退原 query；成功后立即恢复。
_HYDE_FAIL_COUNT = 0
_HYDE_FAIL_UNTIL = 0.0
_HYDE_FAIL_LOCK = threading.Lock()
_HYDE_FAIL_THRESHOLD = max(1, int(os.getenv("RAG_HYDE_FAIL_THRESHOLD", "3")))
_HYDE_FAIL_COOLDOWN = max(1.0, float(os.getenv("RAG_HYDE_FAIL_COOLDOWN", "60")))

# 云端 LLM 的"真实可用性"状态：只看密钥是否非空会把 401 报成健康。
# 这里记录实际调用结果，供 /health 与 HyDE 就绪判断使用；密钥轮换后需重启引擎。
_LLM_STATE_LOCK = threading.Lock()
_LLM_AUTH_REJECTED = False
_LLM_LAST_ERROR = ""
_LLM_LAST_ERROR_AT = 0.0
_LLM_LAST_OK_AT = 0.0


def _record_llm_failure(exc: Exception) -> None:
    """记录云端调用失败；401/403 或响应体明示鉴权失败时视为凭据被拒。

    部分 OpenAI 兼容网关把鉴权失败包装成非 401（本机实测见过 550），只看状态码会漏判。
    """
    global _LLM_AUTH_REJECTED, _LLM_LAST_ERROR, _LLM_LAST_ERROR_AT
    response = getattr(exc, "response", None)
    status = getattr(response, "status_code", None)
    body = ""
    try:
        body = (response.text or "").strip()[:200]
    except Exception:
        body = ""
    lowered = body.lower()
    auth_hint = any(word in lowered for word in (
        "authentication", "unauthorized", "invalid api key", "api key is invalid",
        "permission denied", "凭据", "鉴权",
    ))
    with _LLM_STATE_LOCK:
        if status in (401, 403) or auth_hint:
            _LLM_AUTH_REJECTED = True
        _LLM_LAST_ERROR = (f"HTTP {status}: {body}" if status else f"{type(exc).__name__}: {exc}")[:300]
        _LLM_LAST_ERROR_AT = time.time()


def _record_llm_success() -> None:
    """云端生成真实成功：清除凭据失败与最近错误。Ollama 兜底成功不得调用本函数。"""
    global _LLM_AUTH_REJECTED, _LLM_LAST_ERROR, _LLM_LAST_ERROR_AT, _LLM_LAST_OK_AT
    with _LLM_STATE_LOCK:
        _LLM_AUTH_REJECTED = False
        _LLM_LAST_ERROR = ""
        _LLM_LAST_ERROR_AT = 0.0
        _LLM_LAST_OK_AT = time.time()


def llm_auth_rejected() -> bool:
    with _LLM_STATE_LOCK:
        return _LLM_AUTH_REJECTED


def llm_usable() -> bool:
    """最近一次真实调用未失败且未被判凭据拒绝；仅用于健康读数与 HyDE 就绪判断。"""
    with _LLM_STATE_LOCK:
        return not _LLM_AUTH_REJECTED and not _LLM_LAST_ERROR


def reset_llm_state() -> None:
    """测试与密钥轮换后的显式复位入口。"""
    global _LLM_AUTH_REJECTED, _LLM_LAST_ERROR, _LLM_LAST_ERROR_AT, _LLM_LAST_OK_AT
    with _LLM_STATE_LOCK:
        _LLM_AUTH_REJECTED = False
        _LLM_LAST_ERROR = ""
        _LLM_LAST_ERROR_AT = 0.0
        _LLM_LAST_OK_AT = 0.0


# 检索结果短 TTL 缓存：同课程、同 query、同 top_k 且索引文件签名未变时直接复用。
# 索引重建/删除会改变签名，旧条目自然不再命中；TTL 兜底防止长期占用内存。
_SEARCH_CACHE: "OrderedDict[tuple, tuple[float, list[dict]]]" = OrderedDict()
_SEARCH_CACHE_LOCK = threading.Lock()
_SEARCH_CACHE_MAX = max(16, int(os.getenv("RAG_SEARCH_CACHE_MAX", "256")))
_SEARCH_CACHE_TTL = max(0.0, float(os.getenv("RAG_SEARCH_CACHE_TTL", "60")))


def hyde_llm_ready() -> bool:
    """HyDE 能否真调 LLM。DeepSeek 看密钥且未被实际调用判 401/403；
    Ollama 需显式放行（见 `hyde_allow_ollama`）。"""
    if not hyde_enabled():
        return False
    if llm_provider() == "deepseek":
        return bool(os.getenv("DEEPSEEK_API_KEY", "").strip()) and llm_usable()
    return hyde_allow_ollama()


def _hyde_generate(query: str) -> Optional[str]:
    """生成假设答案（Hypothetical Document Embeddings）。

    返回 None 表示未启用或生成失败——调用方必须原样退回原 query，不得把空串当查询，
    否则向量支路会检出一个"语义空"的向量、把排名悄悄拉偏。
    """
    text = (query or "").strip()
    if not text or not hyde_llm_ready():
        return None
    global _HYDE_FAIL_COUNT, _HYDE_FAIL_UNTIL
    now = time.monotonic()
    with _HYDE_FAIL_LOCK:
        if now < _HYDE_FAIL_UNTIL:
            return None
    cache_key = (llm_provider(), text)
    if _HYDE_CACHE_TTL > 0:
        with _HYDE_CACHE_LOCK:
            cached = _HYDE_CACHE.get(cache_key)
            if cached and now - cached[0] < _HYDE_CACHE_TTL:
                _HYDE_CACHE.move_to_end(cache_key)
                return cached[1]
            if cached:
                _HYDE_CACHE.pop(cache_key, None)
    try:
        import httpx

        if llm_provider() == "deepseek":
            payload = {
                "model": os.getenv("DEEPSEEK_MODEL", "deepseek-chat"),
                "messages": [
                    {"role": "system", "content": _HYDE_PROMPT},
                    {"role": "user", "content": text},
                ],
                "temperature": 0.3,
                "max_tokens": 256,
            }
            resp = httpx.post(
                llm_chat_url(),
                headers={"Authorization": f"Bearer {os.getenv('DEEPSEEK_API_KEY', '').strip()}"},
                json=payload,
                timeout=hyde_timeout(),
            )
            resp.raise_for_status()
            content = (resp.json()["choices"][0]["message"]["content"] or "").strip()
        else:
            payload = {
                "model": os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct"),
                "stream": False,
                "messages": [
                    {"role": "system", "content": _HYDE_PROMPT},
                    {"role": "user", "content": text},
                ],
                "options": {"temperature": 0.3, "num_predict": 256},
            }
            resp = httpx.post(ollama_chat_url(), json=payload,
                              timeout=hyde_timeout(), trust_env=ollama_trust_env())
            resp.raise_for_status()
            # 思考内容不进假设答案（与生成链路同口径）
            content = ((resp.json().get("message") or {}).get("content") or "").strip()
        value = content[:600] or None
        if value:
            if llm_provider() == "deepseek":
                _record_llm_success()
            with _HYDE_FAIL_LOCK:
                _HYDE_FAIL_COUNT = 0
                _HYDE_FAIL_UNTIL = 0.0
            if _HYDE_CACHE_TTL > 0:
                with _HYDE_CACHE_LOCK:
                    _HYDE_CACHE[cache_key] = (now, value)
                    _HYDE_CACHE.move_to_end(cache_key)
                    while len(_HYDE_CACHE) > _HYDE_CACHE_MAX:
                        _HYDE_CACHE.popitem(last=False)
        return value
    except Exception as e:
        # 不记 dep_error：HyDE 是增强项，单次失败不代表引擎故障
        if llm_provider() == "deepseek":
            _record_llm_failure(e)
        with _HYDE_FAIL_LOCK:
            _HYDE_FAIL_COUNT += 1
            if _HYDE_FAIL_COUNT >= _HYDE_FAIL_THRESHOLD:
                _HYDE_FAIL_UNTIL = time.monotonic() + _HYDE_FAIL_COOLDOWN
                _HYDE_FAIL_COUNT = 0
        logger.debug("HyDE 生成失败，回退原 query：%s: %s", type(e).__name__, e)
        return None


def hyde_status() -> dict:
    return {"enabled": hyde_enabled(), "llm_ready": hyde_llm_ready(),
            "timeout_sec": hyde_timeout(), "provider": llm_provider()}


# ---------------------------------------------------------------- LLM 生成

def generate_answer(question: str, contexts: list[dict]) -> tuple[str, str]:
    """基于检索上下文生成回答。返回 (answer, mode_tag)。

    mode_tag（第三态语义，供调用方区分成功/降级/失败）：
      - "LLM"         DeepSeek 生成成功；
      - "EXTRACTIVE"  无密钥或调用失败，但有检索资料——抽取式兜底；
      - "UNAVAILABLE" LLM 不可用且无检索资料——**可识别的失败**，answer 置空，
                      调用方（rag_service）据此不把它当作成功回答。
    """
    joined = "\n\n".join(
        f"[资料{i + 1}] {r['document_name']}：{r['snippet']}"
        for i, r in enumerate(contexts)
    ) or "（无检索资料）"

    provider = llm_provider()
    if provider == "ollama":
        try:
            answer = _call_ollama(question, joined)
            if answer:
                return answer, "LLM"
            logger.warning("Ollama 未产出最终答案，降级为抽取式回答（model=%s）",
                           os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct"))
        except Exception as exc:
            # 与 DeepSeek 同一条降级语义：失败只留痕，不阻断契约响应。
            logger.warning("Ollama 调用失败，降级为抽取式回答：%s: %s",
                           type(exc).__name__, exc)
    else:
        api_key = os.getenv("DEEPSEEK_API_KEY", "").strip()
        if api_key:
            try:
                answer = _call_deepseek(api_key, question, joined)
                if answer:
                    _record_llm_success()
                    return answer, "LLM"
                # 200 但空内容同样是不成功的生成，留痕后走抽取式
                logger.warning("LLM 返回空内容，降级为抽取式回答（model=%s）",
                               os.getenv("DEEPSEEK_MODEL", "deepseek-chat"))
            except Exception as exc:
                _record_llm_failure(exc)
                # 必须留痕：401（密钥失效）/超时/配额用尽/DNS 失败的处置完全不同，
                # 若一律 `pass`，「真实 LLM 从未成功」这类故障在日志里无从定位。
                # 降级本身不阻断契约响应（抽取式兜底照常返回）。
                logger.warning("LLM 调用失败：%s: %s", type(exc).__name__, exc)
                if should_fallback_to_ollama(exc):
                    try:
                        answer = _call_ollama(question, joined)
                        if answer:
                            logger.warning("云端生成不可用（%s），已回落本机 Ollama（model=%s）",
                                           type(exc).__name__,
                                           os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct"))
                            return answer, "LLM"
                    except Exception as exc2:
                        logger.warning("本机 Ollama 兜底也失败：%s: %s", type(exc2).__name__, exc2)
                logger.warning("降级为抽取式回答")
        else:
            # 未配密钥是预期内的部署形态（Java 侧 RAG_ENABLED=false 亦回退纯 LLM），
            # 记 info 而非 warning，避免与真实故障混成一类。
            logger.info("未配置 DEEPSEEK_API_KEY，直接使用抽取式回答")

    # 抽取式兜底：取最相关块的首句拼接
    picks = [r["snippet"].strip() for r in contexts[:3] if r.get("snippet", "").strip()]
    if picks:
        return "根据课程资料：" + "；".join(p[:120] for p in picks), "EXTRACTIVE"
    # LLM 不可用且无检索资料：返回可识别的失败（空 answer + UNAVAILABLE 标记），
    # 绝不返回看起来像成功的占位字符串。
    return "", "UNAVAILABLE"


def llm_chat_url() -> str:
    """LLM 聊天端点（DR-84）：默认 DeepSeek 官方，可经 `DEEPSEEK_BASE_URL` 指向任意 OpenAI 兼容网关。

    与 Java 侧 `ai.deepseek.base-url` 同一口径、同一默认值。此前这里把 URL 写死，
    于是"网关 Key"在引擎侧必然 401，且现象与"密钥无效"同形——修一半等于没修。
    """
    base = os.getenv("DEEPSEEK_BASE_URL", "https://api.deepseek.com/v1").strip().rstrip("/")
    return base + "/chat/completions"


def _call_deepseek(api_key: str, question: str, contexts: str) -> Optional[str]:
    import httpx

    model = os.getenv("DEEPSEEK_MODEL", "deepseek-chat")
    payload = {
        "model": model,
        "messages": [
            {"role": "system", "content": (
                "你是一个智能教学助手。请严格依据给定课程资料回答学生问题；"
                "资料不足时明确说明，不要编造。回答使用简体中文，简明、有条理。"
            )},
            {"role": "user", "content": f"课程资料：\n{contexts}\n\n问题：{question}"},
        ],
        "temperature": 0.3,
        "max_tokens": 1024,
    }
    resp = httpx.post(
        llm_chat_url(),
        headers={"Authorization": f"Bearer {api_key}"},
        json=payload,
        timeout=60.0,
    )
    resp.raise_for_status()
    data = resp.json()
    return data["choices"][0]["message"]["content"].strip() or None


# ---------------------------------------------------------------- Ollama 生成

def llm_provider() -> str:
    """生成后端开关：`AI_PROVIDER` 缺省为 deepseek（与旧行为逐字一致）。

    取值与 Java 侧 `RoutingLLMProvider` 同一口径：ollama／local 都走本地 Ollama，
    其余（含未配置、拼错）一律回落 DeepSeek，避免因一个拼写错误让引擎静默停摆。
    """
    provider = os.getenv("AI_PROVIDER", "deepseek").strip().lower()
    return "ollama" if provider in ("ollama", "local") else "deepseek"


def should_fallback_to_ollama(exc: Exception) -> bool:
    """云端生成失败的哪些情况回落本机 Ollama：401/403（Key 失效）、402/429（欠费/限流）、
    DNS/拒绝连接（离线演示常态）。超时、5xx、空内容不回落——一次等待不能再变成两次。"""
    status = getattr(getattr(exc, "response", None), "status_code", None)
    if status in (401, 402, 403, 429):
        return True
    try:
        import httpx
    except Exception:  # pragma: no cover - 依赖缺失时只能按状态码判定
        return False
    if isinstance(exc, httpx.TimeoutException):
        return False
    return isinstance(exc, httpx.ConnectError)


def ollama_chat_url() -> str:
    """Ollama 原生聊天端点（非 OpenAI 兼容路径）。"""
    base = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434").strip().rstrip("/")
    return base + "/api/chat"


def _trust_env_for(base_url: str) -> bool:
    """本机回环地址必须绕过系统代理。

    Windows 的系统代理（注册表 ProxyServer）会被 httpx 的 trust_env 读到；若代理不代理
    localhost，发往 127.0.0.1:11434 的请求会得到 502 而不是模型响应（本机实测如此）。
    远程服务（内网 KG／远程 Ollama）仍保留代理支持，交由部署方按 NO_PROXY 处理。
    """
    from urllib.parse import urlparse

    host = (urlparse(base_url.strip()).hostname or "").lower()
    return host not in ("localhost", "127.0.0.1", "::1")


def ollama_trust_env() -> bool:
    return _trust_env_for(os.getenv("OLLAMA_BASE_URL", "http://localhost:11434"))


def _call_ollama(question: str, contexts: str) -> Optional[str]:
    """调用 Ollama `/api/chat`，只取最终答案。

    deepseek-r1 等思考模型会在 `message.thinking` 里返回推理过程；它**不进入正式答案**，
    也不参与空值判定以外的任何拼装——与 Java 侧 `OllamaProvider` 的分离口径一致。
    """
    import httpx

    model = os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct")
    payload = {
        "model": model,
        "stream": False,
        "messages": [
            {"role": "system", "content": (
                "你是一个智能教学助手。请严格依据给定课程资料回答学生问题；"
                "资料不足时明确说明，不要编造。回答使用简体中文，简明、有条理。"
            )},
            {"role": "user", "content": f"课程资料：\n{contexts}\n\n问题：{question}"},
        ],
        "options": {"temperature": 0.3},
    }
    think = os.getenv("OLLAMA_THINK", "").strip().lower()
    if think in ("true", "false"):
        payload["think"] = think == "true"
    resp = httpx.post(ollama_chat_url(), json=payload, timeout=60.0,
                      trust_env=ollama_trust_env())
    resp.raise_for_status()
    message = resp.json().get("message") or {}
    content = (message.get("content") or "").strip()
    if not content:
        thinking = message.get("thinking") or ""
        logger.warning("Ollama 返回空答案（model=%s, thinking=%d 字符）", model, len(thinking))
        return None
    return content


# ---------------------------------------------------------------- GraphRAG 增强

def graph_enabled() -> bool:
    """主路径图谱开关：缺省开启；显式 false/0/no/off 才关闭（与启动器同口径）。"""
    flag = os.getenv("RAG_GRAPH_ENABLED", "true").strip().lower()
    return flag not in ("false", "0", "no", "off")


def graph_sources(course_id: int, question: str, limit: int = 5) -> list:
    """从 KG 取该课程的图证据，返回与检索结果同形的字典列表。

    - 图不可达／超时／无命中：返回空列表且**不抛异常**（检索与生成仍按原路径继续）。
    - 只在问题与节点名／内容有实际命中时才取，避免把整门课的知识点硬塞进上下文。
    - 每个命中节点带出 1 跳关系，构成多跳（节点→关系→邻居）证据，snippet 里显式写出边。
    """
    if not graph_enabled():
        return []
    import httpx

    base = os.getenv("KG_BASE_URL", "http://localhost:8600").strip().rstrip("/")
    try:
        resp = httpx.get(f"{base}/api/v1/graph/course/{course_id}", timeout=2.0,
                         trust_env=_trust_env_for(base))
        resp.raise_for_status()
        nodes = resp.json().get("nodes") or []
        edges = resp.json().get("edges") or []
    except Exception as exc:
        logger.warning("知识图谱不可用，按纯检索继续：%s: %s", type(exc).__name__, exc)
        return []
    if not nodes:
        return []

    tokens = _keywords(question)
    if not tokens:
        return []
    name_by_id = {n.get("id"): n.get("name") or "" for n in nodes}
    scored = []
    for node in nodes:
        haystack = f"{node.get('name') or ''} {node.get('content') or ''}".lower()
        hits = sum(1 for t in tokens if t in haystack)
        if hits:
            scored.append((hits, node))
    scored.sort(key=lambda x: (-x[0], str(x[1].get("name") or "")))

    selected = [n for _, n in scored[:limit]]
    selected_ids = {n.get("id") for n in selected}
    out = []
    for node in selected:
        relations = []
        for edge in edges:
            if edge.get("source_id") == node.get("id") and edge.get("target_id") in name_by_id:
                target = edge.get("target_id")
                relations.append(f"{node.get('name')} -[{edge.get('relation_type')}]-> {name_by_id.get(target)}")
                if target in selected_ids:
                    # 1 跳邻居也命中时补一句反向说明，保证 snippet 自身可读
                    relations.append(f"{name_by_id.get(target)} ← {node.get('name')}")
            elif edge.get("target_id") == node.get("id") and edge.get("source_id") in name_by_id:
                relations.append(f"{name_by_id.get(edge.get('source_id'))} -[{edge.get('relation_type')}]-> {node.get('name')}")
        snippet = (node.get("content") or "").strip()
        if relations:
            snippet = (snippet + "；" if snippet else "") + "图谱关系：" + "；".join(dict.fromkeys(relations))
        if not snippet:
            continue
        out.append({
            "document_id": None,
            "document_name": f"知识图谱：{node.get('name') or ''}",
            "relevance_score": None,
            "snippet": snippet[:500],
        })
    return out


def _keywords(text: str) -> set:
    """极简关键词提取：ASCII 词 + 中文二元组；不引入分词依赖。"""
    import re

    lower = (text or "").lower()
    tokens = {w for w in re.findall(r"[a-z0-9_]+", lower) if len(w) >= 2}
    cjk = re.sub(r"[^\u4e00-\u9fff]", "", lower)
    tokens.update(cjk[i:i + 2] for i in range(max(0, len(cjk) - 1)))
    return tokens


def llm_health() -> dict:
    """健康检查用的生成后端状态：**不改变服务自身 status**。

    Ollama 不可达时只把 `available` 置 false 并给出原因，调用方（rag_service / Java 探针）
    仍看到服务 200、status=ok——生成层降级是既有语义，不等于检索服务下线。

    DeepSeek 侧不主动发起网络请求：`configured` 只表示密钥非空；`available` 还要求
    运行期没有记录到调用失败——只看密钥存在会把失效 Key 报成健康（2026-12-09 实测）。
    `auth_rejected` 单独标识 401/403（含网关鉴权包装）这一确定性病因。
    """
    provider = llm_provider()
    if provider == "ollama":
        import httpx

        base = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434").strip().rstrip("/")
        model = os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct")
        try:
            resp = httpx.get(base + "/api/tags", timeout=1.0,
                             trust_env=ollama_trust_env())
            resp.raise_for_status()
            names = [m.get("name", "") for m in (resp.json().get("models") or [])]
            installed = model in names or f"{model}:latest" in names
            return {
                "provider": "ollama",
                "model": model,
                "available": installed,
                "detail": "ok" if installed else f"model {model} not installed (ollama pull {model})",
            }
        except Exception as exc:
            return {"provider": "ollama", "model": model, "available": False,
                    "detail": f"{type(exc).__name__}: {exc}"}

    configured = bool(os.getenv("DEEPSEEK_API_KEY", "").strip())
    with _LLM_STATE_LOCK:
        auth_rejected = _LLM_AUTH_REJECTED
        last_error = _LLM_LAST_ERROR
    available = configured and not auth_rejected and not last_error
    if not configured:
        detail = "DEEPSEEK_API_KEY 未配置"
    elif auth_rejected:
        status_part = last_error.split(":", 1)[0]
        detail = f"凭据被拒（{status_part or '401/403'}）"
    elif last_error:
        detail = f"最近调用失败：{last_error}"
    else:
        detail = "ok"
    return {
        "provider": "deepseek",
        "model": os.getenv("DEEPSEEK_MODEL", "deepseek-chat"),
        "available": available,
        "detail": detail,
        "configured": configured,
        "auth_rejected": auth_rejected,
        "degraded": bool(last_error),
    }
