"""召回排序、RRF 融合与 CrossEncoder 重排。

语料策略与文档图谱策略的差异只在参数：融合权重、重排模型、候选池大小。
算法实现、模型缓存与失败降级由本模块唯一承担。
"""
from __future__ import annotations

import logging
import threading
from typing import Any, Optional, Sequence

from .embedding import hf_cached, record_dep_error

logger = logging.getLogger(__name__)

try:
    import numpy as np
except Exception:  # pragma: no cover - 上层按降级处理
    np = None

try:
    from rank_bm25 import BM25Okapi
except Exception:  # pragma: no cover
    BM25Okapi = None

try:
    from sentence_transformers import CrossEncoder
except Exception as exc:  # pragma: no cover
    CrossEncoder = None
    record_dep_error("cross-encoder", exc)

RRF_K = 60.0


def bm25_rank(corpus_tokens: list[list[str]], query_tokens: list[str],
              pool: int, bm25=None,
              allowed_indices: Optional[set[int]] = None) -> list[tuple[int, float]]:
    """BM25 召回：正分、降序，截断到 ``pool``；白名单必须在截断前过滤。"""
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


def vector_rank(vectors, query_vec, pool: int,
                allowed_indices: Optional[set[int]] = None,
                metric: str = "ip") -> list[tuple[int, float]]:
    """在内存向量矩阵上召回；``ip`` 用内积，``l2`` 用负平方距离保持降序语义。

    白名单非 None 时必须全量排序后再过滤，避免可见 chunk 被候选池截断挤掉。
    """
    if np is None or vectors is None:
        return []
    arr = np.asarray(vectors, dtype="float32")
    if arr.ndim != 2 or arr.size == 0:
        return []
    qv = np.asarray(query_vec, dtype="float32")
    if qv.ndim == 1:
        qv = qv.reshape(1, -1)
    if qv.shape[1] != arr.shape[1]:
        raise ValueError(f"查询向量维度({qv.shape[1]})与索引维度({arr.shape[1]})不匹配")

    q = np.ascontiguousarray(qv[0])
    if metric == "l2":
        diff = arr - q
        scores = -np.einsum("ij,ij->i", diff, diff)
    else:
        scores = arr @ q
    ranked = np.argsort(scores)[::-1]
    if allowed_indices is not None:
        ranked = [int(i) for i in ranked if int(i) in allowed_indices]
    else:
        ranked = [int(i) for i in ranked[:pool]]
    return [(int(i), float(scores[int(i)])) for i in ranked[:pool]]


def vector_rank_from_index(index, query_vec, pool: int,
                           allowed_indices: Optional[set[int]] = None) -> list[tuple[int, float]]:
    """FAISS IndexFlat 兼容入口（供历史调用与测试保留）。"""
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
    _d, ids = index.search(np.ascontiguousarray(qv), search_k)
    hits = [(int(i), float(score)) for score, i in zip(_d[0], ids[0]) if i >= 0]
    if allowed_indices is not None:
        hits = [(i, score) for i, score in hits if i in allowed_indices]
    return hits[:pool]


def rrf_fuse(*rank_lists, top_k: int, k: float = RRF_K,
             weights: Optional[Sequence[float]] = None) -> list[tuple[int, float]]:
    """加权 Reciprocal Rank Fusion：``Σ weight_i / (k + rank + 1)``。

    LangChain ``EnsembleRetriever`` 默认也是加权 RRF；此前语料策略用无权 RRF、
    文档图谱策略用 0.4/0.6，现在收敛为同一函数，权重由策略参数传入。
    """
    if weights is None:
        weights = [1.0] * len(rank_lists)
    fused: dict[int, float] = {}
    for weight, hits in zip(weights, rank_lists):
        for rank, hit in enumerate(hits):
            idx = hit[0] if isinstance(hit, tuple) else hit
            fused[idx] = fused.get(idx, 0.0) + float(weight) / (k + rank + 1)
    return sorted(fused.items(), key=lambda kv: kv[1], reverse=True)[:top_k]


# ---------------------------------------------------------------- CrossEncoder

_RERANKERS: dict[tuple[str, int], dict[str, Any]] = {}
_RERANK_LOCK = threading.Lock()


def get_cross_encoder(model_name: str, max_length: int = 512):
    """按 (模型, 最大长度) 缓存；失败一次即记 failed，不在热路径反复重试。"""
    key = (str(model_name), int(max_length))
    with _RERANK_LOCK:
        holder = _RERANKERS.setdefault(key, {"model": None, "failed": False})
    if holder["failed"]:
        return None
    if holder["model"] is None:
        if CrossEncoder is None:
            holder["failed"] = True
            return None
        kwargs: dict[str, Any] = {
            "max_length": max(64, min(int(max_length), 1024)),
            "tokenizer_args": {"use_fast": True},
        }
        if hf_cached(model_name):
            kwargs["local_files_only"] = True
        try:
            holder["model"] = CrossEncoder(model_name, **kwargs)
        except Exception as exc:  # pragma: no cover - 环境相关
            record_dep_error("cross-encoder-load", exc)
            logger.warning("Cross-Encoder 加载失败，退回融合排序：%s", exc)
            holder["failed"] = True
            return None
    return holder["model"]


def score_with_model(model, query: str, texts: Sequence[str]) -> Optional[list[float]]:
    """用给定重排模型打分；模型缺失/异常返回 None，不伪造序号分。"""
    if model is None or not texts:
        return None
    try:
        pairs = [[query, str(text or "")] for text in texts]
        try:
            scores = model.predict(pairs, batch_size=16, show_progress_bar=False)
        except TypeError:
            # 测试替身/第三方适配器可能只接受 pairs；不改变生产模型的批量参数。
            scores = model.predict(pairs)
        return [float(score) for score in scores]
    except Exception as exc:  # pragma: no cover - 环境相关
        record_dep_error("cross-encoder-predict", exc)
        logger.warning("Cross-Encoder 打分失败，保持召回顺序：%s", exc)
        return None


def rerank_texts(query: str, texts: Sequence[str], model_name: str,
                 top_k: Optional[int] = None, max_length: int = 512) -> Optional[list[tuple[int, float]]]:
    """对文本列表重排，返回 ``(原下标, 分数)`` 降序；不可用时 None。"""
    model = get_cross_encoder(model_name, max_length)
    scores = score_with_model(model, query, texts)
    if scores is None:
        return None
    order = sorted(range(len(texts)), key=lambda i: scores[i], reverse=True)
    if top_k is not None:
        order = order[:max(1, int(top_k))]
    return [(i, scores[i]) for i in order]


def reranker_status(model_name: str, max_length: int = 512) -> dict:
    key = (str(model_name), int(max_length))
    holder = _RERANKERS.get(key) or {"model": None, "failed": False}
    return {
        "model": model_name,
        "cached": hf_cached(model_name),
        "loaded": holder["model"] is not None,
        "failed": holder["failed"],
    }


def reset_rerankers() -> None:
    with _RERANK_LOCK:
        _RERANKERS.clear()
