"""知识库检索的候选排序与文档白名单过滤。

这些函数不依赖 `knowledge_engine` 的全局索引状态，单独成模块是为了：
1. 让 chunk 级权限过滤可以被单测直接验证；
2. 避免 `knowledge_engine.py` 因权限逻辑持续膨胀（仓库有超大文件棘轮）。
"""
from typing import Optional

try:
    import numpy as np
except Exception:  # pragma: no cover - 引擎环境缺失时由上层降级
    np = None

try:
    from rank_bm25 import BM25Okapi
except Exception:  # pragma: no cover
    BM25Okapi = None


def bm25_rank(corpus_tokens: list[list[str]], query_tokens: list[str],
              pool: int, bm25=None,
              allowed_indices: Optional[set[int]] = None) -> list[tuple[int, float]]:
    """BM25 召回：返回按分数降序、仅保留正分、截断到 pool 的 (chunk_idx, score)。

    `allowed_indices` 非 None 时先按 chunk 白名单过滤再截断：权限过滤必须在
    `pool` 截断之前完成，否则被禁文档占满候选池后，可见文档即使相关也召不回来。
    """
    if BM25Okapi is None or not query_tokens or not corpus_tokens:
        return []
    if not any(corpus_tokens):
        return []
    scorer = bm25 if bm25 is not None else BM25Okapi(corpus_tokens)
    scores = scorer.get_scores(query_tokens)
    ranked = sorted(range(len(scores)), key=lambda i: scores[i], reverse=True)
    if allowed_indices is not None:
        ranked = [i for i in ranked if i in allowed_indices]
    return [(i, float(scores[i])) for i in ranked[:pool] if scores[i] > 0]


def vector_rank_from_index(index, query_vec, pool: int,
                           allowed_indices: Optional[set[int]] = None) -> list[tuple[int, float]]:
    """在 FAISS IndexFlatIP 上取回 top-`pool`，过滤 -1（无命中）。

    `allowed_indices` 非 None 时必须全量搜索后再过滤：只取 top-`pool` 再过滤会
    漏掉排名靠后的可见 chunk，把权限收窄变成召回率下降。
    """
    if np is None:
        return []
    qv = np.asarray(query_vec, dtype="float32")
    if qv.ndim == 1:
        qv = qv.reshape(1, -1)
    if index.ntotal == 0:
        return []
    if qv.shape[1] != index.d:
        raise ValueError(f"查询向量维度({qv.shape[1]})与索引维度({index.d})不匹配")
    search_k = index.ntotal if allowed_indices is not None else min(pool, index.ntotal)
    D, I = index.search(np.ascontiguousarray(qv), search_k)
    hits = [(int(i), float(d)) for d, i in zip(D[0], I[0]) if i >= 0]
    if allowed_indices is not None:
        hits = [(i, d) for i, d in hits if i in allowed_indices]
    return hits[:pool]


def accepted_document_names(document_names: Optional[list[str]]) -> Optional[set[str]]:
    """把 Java 侧传来的文档白名单归一化为可比较集合。

    None 表示不做文档收窄（教师/管理员视角）；空列表表示「没有可召回文档」，
    必须 fail-closed 返回空结果，不能退化成不过滤。

    同时接受带来源前缀的完整名与去前缀裸名：Java 侧 ``visibleDocumentNames``
    返回资源/章节展示名（如 ``[资源] 讲义.pdf``），引擎 chunks 里可能存裸文件名。
    只对白名单项扩展，不对 chunk 名去前缀，避免把两个不同前缀的同名文档误合并。
    """
    if document_names is None:
        return None
    accepted: set[str] = set()
    for name in document_names:
        if not isinstance(name, str):
            continue
        raw = name.strip()
        if not raw:
            continue
        accepted.add(raw)
        for prefix in ("[资源] ", "[章节] ", "[课程简介] "):
            if raw.startswith(prefix) and len(raw) > len(prefix):
                accepted.add(raw[len(prefix):])
    return accepted


def allowed_chunk_indices(chunks: list[dict],
                          accepted: Optional[set[str]]) -> Optional[set[int]]:
    """白名单命中的 chunk 下标；None 表示不限制，空集合表示无可见 chunk。"""
    if accepted is None:
        return None
    return {i for i, chunk in enumerate(chunks) if chunk.get("doc_name") in accepted}
