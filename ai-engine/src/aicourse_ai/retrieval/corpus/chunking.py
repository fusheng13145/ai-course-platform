"""兼容出口：分块与 BM25 分词已收口到 ``retrieval.kernel.chunking``。

保留本模块是为了既有 import、测试补丁面与历史文档引用不失效；实现只有一份。
"""
from __future__ import annotations

from ..kernel.chunking import chunk_text, split_text, tokenize

__all__ = ["chunk_text", "split_text", "tokenize"]
