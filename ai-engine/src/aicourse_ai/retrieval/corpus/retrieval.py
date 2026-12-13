"""兼容出口：候选排序、白名单归一化已收口到 ``retrieval.kernel``。

历史调用方仍可从本模块取到同名函数；实现只有一份，避免权限过滤在两条策略
之间出现语义分叉。
"""
from __future__ import annotations

from ..kernel.ranking import bm25_rank, vector_rank_from_index
from ..kernel.source import (
    allowed_chunk_indices,
    normalize_document_names as accepted_document_names,
)

__all__ = [
    "accepted_document_names",
    "allowed_chunk_indices",
    "bm25_rank",
    "vector_rank_from_index",
]
