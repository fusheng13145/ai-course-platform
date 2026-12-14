"""语料检索能力的公开门面。

只重导出实现，不持有索引、缓存、模型或业务逻辑；实现按用例分布在
``settings``、``embedding``、``index_runtime``、``rerank``、``hyde``、``search``、
``generation``、``graph`` 与 ``llm``。外部（路由与测试）继续从本模块取同名能力，
因此 HTTP 契约与既有调用面不变。
"""
from __future__ import annotations

from . import embedding as _embedding
from . import hyde as _hyde
from . import index_runtime as _index_runtime
from . import rerank as _rerank
from . import search as _search
from .chunking import chunk_text
from .generation import generate_answer
from .graph import graph_enabled, graph_sources
from .hyde import hyde_status
from .hyde import llm_ready as hyde_llm_ready
from .index_runtime import (
    build_course_index,
    clear_course_index,
    course_files_signature,
    load_course_runtime,
)
from .llm import (
    llm_auth_rejected,
    llm_chat_url,
    llm_health,
    llm_provider,
    llm_usable,
    ollama_chat_url,
    ollama_trust_env,
    reset_llm_state,
    should_fallback_to_ollama,
)
from .rerank import get_reranker, rerank_candidates, rerank_status
from .search import search
from .settings import (
    ENGINE_VERSION,
    dep_errors,
    embed_model_cached,
    embed_model_name,
    engine_available,
    engine_functional,
    hf_cached,
    hyde_allow_ollama,
    hyde_enabled,
    hyde_timeout,
    rerank_enabled,
    rerank_max_length,
    rerank_model_name,
    rerank_pool,
)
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


def reset_store() -> None:
    """清空进程内所有语料检索状态（契约测试隔离用），不删磁盘快照。"""
    _index_runtime.reset_index_state()
    _search.reset_cache()
    _hyde.reset_state()
    _embedding.reset()
    _rerank.reset()


__all__ = [
    "ENGINE_VERSION",
    "StoreCorruptedError",
    "add_document",
    "build_course_index",
    "chunk_text",
    "clear_course_index",
    "course_files_signature",
    "data_dir",
    "delete_document",
    "dep_errors",
    "embed_model_cached",
    "embed_model_name",
    "engine_available",
    "engine_functional",
    "generate_answer",
    "get_document",
    "get_reranker",
    "graph_enabled",
    "graph_sources",
    "hf_cached",
    "hyde_allow_ollama",
    "hyde_enabled",
    "hyde_llm_ready",
    "hyde_status",
    "hyde_timeout",
    "index_status",
    "list_documents",
    "llm_auth_rejected",
    "llm_chat_url",
    "llm_health",
    "llm_provider",
    "llm_usable",
    "load_course_runtime",
    "ollama_chat_url",
    "ollama_trust_env",
    "rerank_candidates",
    "rerank_enabled",
    "rerank_max_length",
    "rerank_model_name",
    "rerank_pool",
    "rerank_status",
    "reset_llm_state",
    "reset_store",
    "search",
    "should_fallback_to_ollama",
    "update_document",
]
