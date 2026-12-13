# -*- coding: utf-8 -*-
"""RAG 文本分块：按中文句末标点聚合，块间只保留尾部重叠。

独立成模块的原因：`knowledge_engine.py` 已接近结构棘轮 20% 增长线，
把纯文本处理搬出来既避免继续膨胀，也让分块规则有独立回归测试。

关键规则：换块时只带上一块**末尾** `overlap` 字（`buf[-overlap:]`）。
不能用 `buf[overlap:]`——那会把上一块大部分内容再带进下一块，
使 chunk 数放大 4~5 倍，重复上下文挤占 rerank 与生成窗口。
"""
from __future__ import annotations

import re

_SENT_SPLIT = re.compile(r"(?<=[。！？；!?;\n])")

try:
    import jieba as _jieba
except Exception:  # pragma: no cover - 依赖缺失时退化为空格切分
    _jieba = None


def tokenize(text: str) -> list[str]:
    """BM25 用词：jieba 搜索模式；缺依赖时退化为小写空格切分。"""
    if _jieba is None:
        return text.lower().split()
    return [t.strip().lower() for t in _jieba.cut_for_search(text) if t.strip()]



def chunk_text(text: str, chunk_size: int, overlap: int) -> list[str]:
    """按句子边界聚合的滑窗分块，兼容中英文标点与无标点长串。"""
    chunk_size = max(50, chunk_size)
    overlap = max(0, min(overlap, chunk_size - 10))
    sentences = [s.strip() for s in _SENT_SPLIT.split(text) if s and s.strip()]
    if not sentences:
        return [text.strip()] if text.strip() else []

    chunks: list[str] = []
    buf = ""
    for sent in sentences:
        # 单句超过 chunk_size：先把 buf 落块，再把长句按窗口硬切。
        if len(sent) > chunk_size:
            if buf.strip():
                chunks.append(buf.strip())
                buf = ""
            start = 0
            while start < len(sent):
                end = min(start + chunk_size, len(sent))
                piece = sent[start:end].strip()
                if piece:
                    chunks.append(piece)
                if end >= len(sent):
                    break
                start = end - overlap
            continue

        if len(buf) + len(sent) <= chunk_size:
            buf += sent
        else:
            if buf.strip():
                chunks.append(buf.strip())
            tail = buf[-overlap:] if overlap and buf else ""
            # 若 tail + 新句会超过 chunk_size，只保留能放下的尾部。
            room = chunk_size - len(sent)
            if room <= 0:
                tail = ""
            elif len(tail) > room:
                tail = tail[-room:]
            buf = tail + sent
    if buf.strip():
        chunks.append(buf.strip())
    return [c for c in chunks if c]
