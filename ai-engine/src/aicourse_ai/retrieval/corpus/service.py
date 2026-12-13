"""
知识库检索引擎（混合召回：BM25 + 向量，RRF 融合）
====================================================
由 `rag_service/rag_engine.py` 迁入合并服务；分块与分词已拆到 `chunking.py`，
本模块只保留存储、检索、重排、HyDE、生成与索引生命周期。

依赖（jieba / rank_bm25 / sentence-transformers / faiss / numpy）全部懒加载；
缺失时 `engine_available()` 为 False，服务按契约降级，CI 无需下载模型。
数据目录由 `RAG_DATA_DIR` 指定（默认 `data/`，已 gitignore）。

环境变量：RAG_DATA_DIR / RAG_EMBED_MODEL / RAG_CHUNK_SIZE / RAG_CHUNK_OVERLAP /
DEEPSEEK_API_KEY / DEEPSEEK_MODEL / AI_PROVIDER / OLLAMA_BASE_URL / OLLAMA_MODEL。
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

from .chunking import chunk_text
from .retrieval import accepted_document_names as _accepted_document_names
from ..kernel import embedding as _kernel_embedding
from ..kernel import ranking as _kernel_ranking
from ..kernel.index import HybridIndex
from ..kernel.search import SearchConfig, hits_to_results, search_index
from ..kernel.source import Chunk
from . import store as _store
from .store import (
    StoreCorruptedError,
    add_document,
    data_dir,
    delete_document,
    get_document,
    index_status,
    list_documents,
    update_document,
)

logger = logging.getLogger(__name__)

ENGINE_VERSION = _store.STORE_VERSION   # 1.0 → 1.1：新增 HyDE 查询扩展与 Cross-Encoder 重排

_LOCK = threading.RLock()

# 存储函数与表的兼容别名：保留 engine 模块作为既有测试/调用的补丁面。
_load_store = _store.load_store
_save_store = _store.save_store
_course_dir = _store.course_dir
_docs_path = _store.docs_path
_INDEX_META = _store.INDEX_META
_atomic_write_text = _store._atomic_write_text
_atomic_write_bytes = _store._atomic_write_bytes

# 项目统一口径：HuggingFace 走镜像（docker-compose / deploy/env.production.template /
# rag_service/Dockerfile 均设 hf-mirror）。本地开发若未设，transformers 5.x 的
# AutoProcessor 会向官方站取 model info——本机实测官方站超时，重排模型加载因此报
# "Unrecognized processing class"（表现为模型损坏，实为网络不可达）。
# setdefault：部署方仍可用环境变量覆盖。
os.environ.setdefault("HF_ENDPOINT", "https://hf-mirror.com")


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
    return list(_DEP_ERRORS) + _kernel_embedding.dep_errors()


def embed_model_name() -> str:
    """向量模型名（`.env` 的 RAG_EMBED_MODEL 可覆盖）。默认值只在这里出现一份：
    健康检查上报的模型必须与真正加载/写入索引元数据的那个同名，分开写字面量迟早漂移。"""
    return os.getenv("RAG_EMBED_MODEL", "BAAI/bge-small-zh-v1.5")


def embed_model_cached(model_name: Optional[str] = None) -> bool:
    """嵌入模型是否已本地缓存（**不触发联网**）。"""
    return _kernel_embedding.embed_model_cached(model_name or embed_model_name())


def _hf_cached(model_name: str, probe_file: str = "config.json") -> bool:
    """通用 HF 缓存探测（**不联网**）。"""
    return _kernel_embedding.hf_cached(model_name, probe_file)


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


# ---------------------------------------------------------------- 向量模型

# 检索热路径缓存：chunks / 分词 / BM25 / FAISS 索引按课程常驻内存。
# 用文件 mtime+size 做签名，索引重建或删除后自动失效，避免多进程重建时读到旧索引。
_COURSE_RUNTIME: dict[int, dict] = {}


def reset_store() -> None:
    """清空进程内存储（契约测试隔离用），不删磁盘快照。"""
    global _HYDE_FAIL_COUNT, _HYDE_FAIL_UNTIL
    with _LOCK:
        _store.reset_memory()
        _COURSE_RUNTIME.clear()
        with _SEARCH_CACHE_LOCK:
            _SEARCH_CACHE.clear()
        with _HYDE_CACHE_LOCK:
            _HYDE_CACHE.clear()
            _HYDE_FAIL_COUNT = 0
            _HYDE_FAIL_UNTIL = 0.0
        _kernel_embedding.reset_embedders()
        _kernel_ranking.reset_rerankers()


def _get_model():
    """兼容入口：模型生命周期由检索内核统一持有；保留本函数供测试补丁面使用。"""
    spec = _kernel_embedding.EmbeddingSpec.sentence_transformer(embed_model_name())
    return _kernel_embedding.get_embedder(spec)._load()


def _as_unit_vectors(vecs):
    return _kernel_embedding.as_unit_vectors(vecs)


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

RRF_K = _kernel_ranking.RRF_K


def rrf_fuse(*rank_lists, top_k: int, k: float = RRF_K,
             weights=None) -> list[tuple[int, float]]:
    """兼容入口：加权 RRF 的唯一实现在 ``retrieval.kernel.ranking``。"""
    return _kernel_ranking.rrf_fuse(*rank_lists, top_k=top_k, k=k, weights=weights)


# ---------------------------------------------------------------- Cross-Encoder 重排

def _get_reranker():
    """兼容入口：CrossEncoder 缓存由检索内核统一持有。"""
    return _kernel_ranking.get_cross_encoder(rerank_model_name(), rerank_max_length())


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
    scores = _kernel_ranking.score_with_model(
        model, query, [c.get("snippet", "") for c in candidates])
    if scores is None:
        return candidates[:top_k]
    order = sorted(range(len(candidates)), key=lambda i: scores[i], reverse=True)
    out: list[dict] = []
    for i in order[:top_k]:
        item = dict(candidates[i])
        item["rerank_score"] = round(float(scores[i]), 4)
        out.append(item)
    return out


def rerank_status() -> dict:
    """health 用：如实上报重排能力（未加载 ≠ 不可用，只有失败才写 failed）。"""
    status = _kernel_ranking.reranker_status(rerank_model_name(), rerank_max_length())
    return {"enabled": rerank_enabled(), **status}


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

    chunks: list[Chunk] = []
    for doc in docs:
        for i, piece in enumerate(chunk_text(doc["content"], chunk_size, overlap)):
            chunks.append(Chunk(
                text=piece,
                doc_id=doc["id"],
                doc_name=doc["document_name"],
                chunk_no=i,
            ))
    if not chunks:
        return {"success": False, "indexed_chunks": 0, "error": "文档内容为空，无有效分块"}

    with _LOCK:
        vectorized = _embed([c.text for c in chunks])  # 一次批量编码
        hybrid = HybridIndex.from_chunks(
            chunks, vectorized, metric="ip", embed_model=embed_model_name())

        cdir = _course_dir(course_id)
        cdir.mkdir(parents=True, exist_ok=True)
        # 统一快照是新内核的标准落盘形态；旧 FAISS 文件同时保留，供回滚与既有
        # 读取路径兼容（两者内容同源，不构成第二套索引算法）。
        hybrid.save_snapshot(cdir)
        if _faiss is not None:
            faiss_index = _faiss.IndexFlatIP(vectorized.shape[1])
            faiss_index.add(vectorized)
            # faiss 的 C++ 文件 API 在 Windows 非 ASCII 路径下不可用（本仓库目录含中文），
            # 故用内存序列化自行落盘（同样走原子替换，避免崩溃留半截索引）。
            _atomic_write_bytes(
                cdir / "index.faiss",
                _np.ascontiguousarray(_faiss.serialize_index(faiss_index)).tobytes(),
            )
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


def _course_files_signature(course_dir: Path):
    """索引文件签名；统一快照优先，旧 FAISS 文件作为回退。"""
    chunks_path = course_dir / "chunks.json"
    if not chunks_path.exists():
        return None
    vector_path = course_dir / "vectors.npy"
    if not vector_path.exists():
        vector_path = course_dir / "index.faiss"
    if not vector_path.exists():
        return None
    parts = []
    for path in (chunks_path, vector_path):
        stat = path.stat()
        parts.append((path.name, stat.st_mtime_ns, stat.st_size))
    return tuple(parts)


def _load_course_runtime(course_id: int) -> Optional[dict]:
    """按课程懒加载统一 HybridIndex；统一快照优先，旧 FAISS 兼容。"""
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
        hybrid = HybridIndex.load_snapshot(course_dir)
        if hybrid is None:
            faiss_path = course_dir / "index.faiss"
            if not faiss_path.exists():
                return None
            chunks_raw = json.loads((course_dir / "chunks.json").read_text(encoding="utf-8"))
            chunks = [Chunk.from_mapping(item) for item in chunks_raw]
            raw = _np.frombuffer(faiss_path.read_bytes(), dtype=_np.uint8)
            faiss_index = _faiss.deserialize_index(raw)
            hybrid = HybridIndex.from_faiss_index(
                faiss_index, chunks, metric="ip", embed_model=embed_model_name())
        if hybrid is None or hybrid.size == 0:
            return None
        hybrid.signature = signature
        runtime = {"signature": signature, "index": hybrid}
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
            for name in ("index.faiss", "vectors.npy", "chunks.json", "meta.json"):
                (cdir / name).unlink(missing_ok=True)
            for f in cdir.glob("index.*"):
                f.unlink(missing_ok=True)
        _save_store()


def search(query: str, course_id: Optional[int], top_k: int,
           document_names: Optional[list[str]] = None) -> Optional[list[dict]]:
    """混合检索。课程无有效索引时返回 None（调用方决定降级语义）。

    返回 [{"document_id","document_name","relevance_score","snippet"}...]，
    分数为 RRF 融合后的归一化相对分（0~1）。

    `document_names` 是学生视角的可见文档白名单（None=不限制）。过滤发生在
    BM25/向量候选截断之前，保证权限收窄不会把可见文档挤出 topK；缓存键同时
    纳入白名单，防止同一 query 在不同班级/角色之间复用越权结果。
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
    hybrid = runtime.get("index")
    if hybrid is None or hybrid.size == 0:
        return None

    allowed = hybrid.allowed_indices(document_names)
    if allowed is not None and not allowed:
        # 白名单非空但没有任何命中：直接判无结果，连 embedding/HyDE 都不该发生。
        return []
    accepted = _accepted_document_names(document_names)

    top_k = max(1, min(top_k or 5, 50))
    allowed_key = None if accepted is None else tuple(sorted(accepted))
    cache_key = (course_id, (query or "").strip(), top_k, runtime["signature"], allowed_key)
    now = time.monotonic()
    if _SEARCH_CACHE_TTL > 0:
        with _SEARCH_CACHE_LOCK:
            cached = _SEARCH_CACHE.get(cache_key)
            if cached and now - cached[0] < _SEARCH_CACHE_TTL:
                _SEARCH_CACHE.move_to_end(cache_key)
                return [dict(item) for item in cached[1]]
            if cached:
                _SEARCH_CACHE.pop(cache_key, None)

    # --- HyDE：生成假设答案，仅替换向量支路的查询文本 ---
    hyde_text = _hyde_generate(query)
    vec_query = hyde_text or query
    query_vector = _embed([vec_query])[0] if hybrid.vectors is not None else None

    config = SearchConfig(
        top_k=top_k,
        pool=max(top_k * 4, rerank_pool() if rerank_enabled() else 20, 20),
        retrieval_label="HYDE" if hyde_text else "QUERY",
        rerank_model=rerank_model_name() if rerank_enabled() else "",
        rerank_max_length=rerank_max_length(),
        rerank=rerank_enabled(),
    )
    hits = search_index(
        hybrid, query, query_vector=query_vector,
        document_names=document_names, config=config,
    )
    result = hits_to_results(hits, snippet_chars=500)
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


# ---------------------------------------------------------------- 生成后端 facade
# 传输实现已移到 llm.py；以下薄包装保留原有补丁面（测试/调用方仍可替换
# service._call_deepseek 等方法），行为与拆分前一致。
from . import llm as _llm  # noqa: E402


def _record_llm_failure(exc: Exception) -> None:
    return _llm._record_llm_failure(exc)


def _record_llm_success() -> None:
    return _llm._record_llm_success()


def llm_auth_rejected() -> bool:
    return _llm.llm_auth_rejected()


def llm_usable() -> bool:
    return _llm.llm_usable()


def reset_llm_state() -> None:
    return _llm.reset_llm_state()


def llm_chat_url() -> str:
    return _llm.llm_chat_url()


def _call_deepseek(api_key: str, question: str, contexts: str) -> Optional[str]:
    return _llm._call_deepseek(api_key, question, contexts)


def llm_provider() -> str:
    return _llm.llm_provider()


def should_fallback_to_ollama(exc: Exception) -> bool:
    return _llm.should_fallback_to_ollama(exc)


def ollama_chat_url() -> str:
    return _llm.ollama_chat_url()


def _trust_env_for(base_url: str) -> bool:
    return _llm._trust_env_for(base_url)


def ollama_trust_env() -> bool:
    return _llm.ollama_trust_env()


def _call_ollama(question: str, contexts: str) -> Optional[str]:
    return _llm._call_ollama(question, contexts)


def llm_health() -> dict:
    return _llm.llm_health()
