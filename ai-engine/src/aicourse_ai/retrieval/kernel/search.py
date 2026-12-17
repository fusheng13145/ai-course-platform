"""统一检索编排：权限过滤 → 双路召回 → 加权 RRF → 可选重排。

策略只需提供索引、查询向量、融合权重与重排模型；候选池、截断顺序与来源
白名单语义由本模块固定，避免两条策略各自解释 top_k 与权限。
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Optional, Sequence

from .index import HybridIndex, normalize_query_vector
from .ranking import get_cross_encoder, score_with_model
from .source import SearchHit


@dataclass
class SearchConfig:
    top_k: int = 5
    pool: int | None = None
    fusion_weights: tuple[float, ...] = (1.0, 1.0)
    retrieval_label: str = "QUERY"
    rerank_model: str = ""
    rerank_max_length: int = 512
    rerank: bool = True
    min_pool: int = 20


def search_index(index: HybridIndex, query: str, query_vector=None,
                 document_names: Optional[Sequence[str]] = None,
                 config: Optional[SearchConfig] = None) -> list[SearchHit]:
    """对统一索引执行一次检索；没有可见片段时返回空（fail-closed）。"""
    if index is None or index.size == 0:
        return []
    cfg = config or SearchConfig()
    top_k = max(1, min(int(cfg.top_k or 5), 50))
    allowed = index.allowed_indices(document_names)
    if allowed is not None and not allowed:
        return []

    pool = cfg.pool
    if pool is None:
        pool = max(top_k * 4, cfg.min_pool)
    pool = max(top_k, min(int(pool), max(index.size, top_k)))
    qv = normalize_query_vector(query_vector, index.metric) if query_vector is not None else None
    sparse, dense = index.candidates(query or "", qv, pool, allowed_indices=allowed)
    if not sparse and not dense:
        return []

    from .ranking import rrf_fuse

    ordered = rrf_fuse(sparse, dense, top_k=pool, weights=cfg.fusion_weights)
    if not ordered:
        return []
    max_score = ordered[0][1] or 1.0
    hits = [
        SearchHit(chunk=index.chunks[i], score=round(min(1.0, score / max_score), 4),
                  retrieval=cfg.retrieval_label)
        for i, score in ordered
        if 0 <= i < index.size
    ]
    if not cfg.rerank or len(hits) <= 1 or not cfg.rerank_model:
        return hits[:top_k]

    model = get_cross_encoder(cfg.rerank_model, cfg.rerank_max_length)
    scores = score_with_model(model, query, [hit.chunk.text for hit in hits])
    if scores is None:
        return hits[:top_k]
    for hit, score in zip(hits, scores):
        hit.rerank_score = round(float(score), 4)
    hits.sort(key=lambda hit: (hit.rerank_score is not None, hit.rerank_score or 0.0), reverse=True)
    return hits[:top_k]


def hits_to_results(hits: Sequence[SearchHit], snippet_chars: int = 500) -> list[dict[str, Any]]:
    """统一结果投影；语料契约的字段名在这里保持稳定。"""
    results = []
    for hit in hits:
        meta = hit.chunk.metadata or {}
        char_start = meta.get("char_start", meta.get("charStart"))
        char_end = meta.get("char_end", meta.get("charEnd"))
        if char_start is None:
            char_start = 0
        if char_end is None:
            char_end = char_start + min(len(hit.chunk.text), snippet_chars)
        locator = {
            "page": meta.get("page"),
            "charStart": char_start,
            "charEnd": char_end,
            "chunkNo": hit.chunk.chunk_no,
            "precise": bool(meta.get("page") is not None or meta.get("char_start") is not None or meta.get("charStart") is not None),
        }
        item = {
            "document_id": hit.chunk.doc_id,
            "document_name": hit.chunk.doc_name,
            "relevance_score": hit.score,
            "snippet": hit.chunk.text[:snippet_chars],
            "retrieval": hit.retrieval,
            "locator": locator,
        }
        if hit.rerank_score is not None:
            item["rerank_score"] = hit.rerank_score
        results.append(item)
    return results
