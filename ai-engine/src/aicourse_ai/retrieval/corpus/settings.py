"""语料检索的环境配置与可选依赖可用性。

这里只回答“能不能用、用哪个模型、开关是什么”，不持有索引、缓存或业务状态。
依赖全部懒加载：缺 sentence-transformers / faiss 时服务按契约降级，CI 无需下载模型。
"""
from __future__ import annotations

import os
from typing import Optional

from ..kernel import embedding as _kernel_embedding
from . import store as _store

ENGINE_VERSION = _store.STORE_VERSION

# 项目统一口径：HuggingFace 走镜像。本地开发若未设，transformers 5.x 的
# AutoProcessor 会向官方站取 model info——本机实测官方站超时，重排模型加载因此报
# "Unrecognized processing class"（表现为模型损坏，实为网络不可达）。
os.environ.setdefault("HF_ENDPOINT", "https://hf-mirror.com")

# 可选依赖探测（懒加载 + 可用性标记）
_DEP_ERRORS: list[str] = []


def record_dep_error(name: str, exc: Exception) -> None:
    _DEP_ERRORS.append(f"{name}: {exc}")


try:
    import numpy as np
except Exception as exc:  # pragma: no cover - 环境相关
    np = None  # type: ignore[assignment]
    record_dep_error("numpy", exc)

try:
    import jieba
except Exception as exc:  # pragma: no cover
    jieba = None  # type: ignore[assignment]
    record_dep_error("jieba", exc)

try:
    from rank_bm25 import BM25Okapi
except Exception as exc:  # pragma: no cover
    BM25Okapi = None  # type: ignore[assignment]
    record_dep_error("rank_bm25", exc)

try:
    import faiss
except Exception as exc:  # pragma: no cover
    faiss = None  # type: ignore[assignment]
    record_dep_error("faiss", exc)

# Windows 实测坑（2026-11-15）：torch(cu126) 就绪后，首次加载 pyarrow.dataset 的 C 扩展会
# 触发 access violation（0xC0000005，进程直接死亡，Python 层 catch 不到正常异常）。
# 在 sentence_transformers 之前预加载即可规避——datasets 内部 `import pyarrow.dataset`
# 会命中 sys.modules，不再二次加载。CI 只装轻依赖时这里静默跳过（ImportError）。
try:
    import pyarrow.dataset as _pa_dataset  # noqa: F401
except Exception as exc:  # pragma: no cover
    record_dep_error("pyarrow.dataset", exc)

try:
    from sentence_transformers import SentenceTransformer
except Exception as exc:  # pragma: no cover
    SentenceTransformer = None  # type: ignore[assignment]
    record_dep_error("sentence-transformers", exc)

try:
    from sentence_transformers import CrossEncoder
except Exception as exc:  # pragma: no cover
    CrossEncoder = None  # type: ignore[assignment]
    record_dep_error("cross-encoder", exc)


def engine_available() -> bool:
    """混合检索所需的最低依赖集合是否齐备（不含网络/模型下载）。"""
    return all([np, jieba, BM25Okapi, faiss, SentenceTransformer])


def dep_errors() -> list[str]:
    return list(_DEP_ERRORS) + _kernel_embedding.dep_errors()


def embed_model_name() -> str:
    """向量模型名（`.env` 的 RAG_EMBED_MODEL 可覆盖）。

    默认值只在这里出现一份：健康检查上报的模型必须与真正加载/写入索引元数据的那个
    同名，分开写字面量迟早漂移。
    """
    return os.getenv("RAG_EMBED_MODEL", "BAAI/bge-small-zh-v1.5")


def embed_model_cached(model_name: Optional[str] = None) -> bool:
    """嵌入模型是否已本地缓存（**不触发联网**）。"""
    return _kernel_embedding.embed_model_cached(model_name or embed_model_name())


def hf_cached(model_name: str, probe_file: str = "config.json") -> bool:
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
