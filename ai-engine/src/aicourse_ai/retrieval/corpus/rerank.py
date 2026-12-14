"""Cross-Encoder 重排。

模型缓存由检索内核持有；本模块只做语料策略允许的降级语义：模型不可用、打分异常
或候选不足 2 条时原样截断，不改变既有排序。
"""
from __future__ import annotations

from ..kernel import ranking as _kernel_ranking
from . import settings


def get_reranker():
    return _kernel_ranking.get_cross_encoder(
        settings.rerank_model_name(), settings.rerank_max_length())


def rerank_candidates(query: str, candidates: list[dict], top_k: int) -> list[dict]:
    """对 RRF 候选做 Cross-Encoder 重排，取前 `top_k`。

    契约：模型不可用 / 打分异常 / 候选不足 2 条 → **原样截断**返回，不改变原有排序语义。
    重排分写入附加字段 `rerank_score`（Java 侧 parse 只读已知字段，不受影响）。
    """
    if not candidates:
        return []
    if not settings.rerank_enabled() or len(candidates) <= 1:
        return candidates[:top_k]
    model = get_reranker()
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
    status = _kernel_ranking.reranker_status(
        settings.rerank_model_name(), settings.rerank_max_length())
    return {"enabled": settings.rerank_enabled(), **status}


def reset() -> None:
    _kernel_ranking.reset_rerankers()
