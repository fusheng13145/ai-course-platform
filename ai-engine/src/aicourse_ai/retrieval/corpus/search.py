"""语料策略的混合检索入口：BM25 + 向量 → RRF → 可选重排。

权限白名单在候选截断之前过滤，缓存键包含白名单；课程无有效索引返回 None，
由路由层决定降级语义。
"""
from __future__ import annotations

import os
import threading
import time
from collections import OrderedDict
from typing import Optional

from ..kernel import source as kernel_source
from ..kernel.search import SearchConfig, hits_to_results, search_index
from . import embedding, hyde, index_runtime, settings

_LOCK = threading.Lock()
# 检索结果短 TTL 缓存：同课程、同 query、同 top_k 且索引文件签名未变时直接复用。
# 索引重建/删除会改变签名，旧条目自然不再命中；TTL 兜底防止长期占用内存。
_CACHE: "OrderedDict[tuple, tuple[float, list[dict]]]" = OrderedDict()
_CACHE_MAX = max(16, int(os.getenv("RAG_SEARCH_CACHE_MAX", "256")))
_CACHE_TTL = max(0.0, float(os.getenv("RAG_SEARCH_CACHE_TTL", "60")))
# 最小证据长度：占位型文档（章节标题、资源说明，常见 15–50 字）命中后无法支撑作答，
# 却会因相对分归一化占到 top-1（X-06 消融实测：相关分 1.0 的片段里没有所问概念）。
# 默认 60 字，可用 RAG_MIN_EVIDENCE_CHARS 调整；设为 0 关闭过滤。
MIN_EVIDENCE_CHARS = max(0, int(os.getenv("RAG_MIN_EVIDENCE_CHARS", "60")))


def filter_min_evidence(results: Optional[list[dict]], min_chars: int = MIN_EVIDENCE_CHARS) -> list[dict]:
    """丢弃正文过短的命中；全部过短时返回空列表（由上层走“无证据”降级）。"""
    if not results:
        return []
    if min_chars <= 0:
        return results
    return [item for item in results if len((item.get("snippet") or "").strip()) >= min_chars]


def search(query: str, course_id: Optional[int], top_k: int,
           document_names: Optional[list[str]] = None) -> Optional[list[dict]]:
    """混合检索。课程无有效索引时返回 None（调用方决定降级语义）。

    返回 [{"document_id","document_name","relevance_score","snippet"}...]，
    分数为 RRF 融合后的归一化相对分（0~1）。

    `document_names` 是学生视角的可见文档白名单（None=不限制）。过滤发生在
    BM25/向量候选截断之前，保证权限收窄不会把可见文档挤出 topK；缓存键同时
    纳入白名单，防止同一 query 在不同班级/角色之间复用越权结果。
    """
    if not settings.engine_available() or course_id is None:
        return None
    meta = index_runtime.INDEX_META.get(course_id)
    if not meta:
        return None
    runtime = index_runtime.load_course_runtime(course_id)
    if not runtime:
        return None
    hybrid = runtime.get("index")
    if hybrid is None or hybrid.size == 0:
        return None

    allowed = hybrid.allowed_indices(document_names)
    if allowed is not None and not allowed:
        # 白名单非空但没有任何命中：直接判无结果，连 embedding/HyDE 都不该发生。
        return []
    accepted = kernel_source.normalize_document_names(document_names)

    top_k = max(1, min(top_k or 5, 50))
    allowed_key = None if accepted is None else tuple(sorted(accepted))
    cache_key = (course_id, (query or "").strip(), top_k, runtime["signature"], allowed_key)
    now = time.monotonic()
    if _CACHE_TTL > 0:
        with _LOCK:
            cached = _CACHE.get(cache_key)
            if cached and now - cached[0] < _CACHE_TTL:
                _CACHE.move_to_end(cache_key)
                return [dict(item) for item in cached[1]]
            if cached:
                _CACHE.pop(cache_key, None)

    # --- HyDE：生成假设答案，仅替换向量支路的查询文本 ---
    hyde_text = hyde.generate(query)
    vec_query = hyde_text or query
    query_vector = embedding.embed_texts([vec_query])[0] if hybrid.vectors is not None else None

    config = SearchConfig(
        top_k=top_k,
        pool=max(top_k * 4, settings.rerank_pool() if settings.rerank_enabled() else 20, 20),
        retrieval_label="HYDE" if hyde_text else "QUERY",
        rerank_model=settings.rerank_model_name() if settings.rerank_enabled() else "",
        rerank_max_length=settings.rerank_max_length(),
        rerank=settings.rerank_enabled(),
    )
    hits = search_index(
        hybrid, query, query_vector=query_vector,
        document_names=document_names, config=config,
    )
    result = filter_min_evidence(hits_to_results(hits, snippet_chars=500))
    if result and _CACHE_TTL > 0:
        with _LOCK:
            _CACHE[cache_key] = (now, [dict(item) for item in result])
            _CACHE.move_to_end(cache_key)
            while len(_CACHE) > _CACHE_MAX:
                _CACHE.popitem(last=False)
    return result


def reset_cache() -> None:
    with _LOCK:
        _CACHE.clear()
