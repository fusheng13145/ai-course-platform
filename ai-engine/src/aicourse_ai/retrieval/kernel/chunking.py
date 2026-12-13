"""统一分块与 BM25 分词。

两种策略只通过参数区分：
* 语料策略：按中文句末标点聚合，``separators=None``；
* 文档图谱策略：递归字符切分，传入 ``separators``。

分块语义由本模块唯一实现；策略目录不得再各自维护 splitter。
"""
from __future__ import annotations

import re
from typing import Optional, Sequence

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
    """按句子边界聚合的滑窗分块，兼容中英文标点与无标点长串。

    换块时只带上一块**末尾** ``overlap`` 字（``buf[-overlap:]``）。不能用
    ``buf[overlap:]``——那会把上一块大部分内容再带进下一块，使 chunk 数放大
    4~5 倍，重复上下文挤占 rerank 与生成窗口。
    """
    chunk_size = max(50, chunk_size)
    overlap = max(0, min(overlap, chunk_size - 10))
    sentences = [s.strip() for s in _SENT_SPLIT.split(text) if s and s.strip()]
    if not sentences:
        return [text.strip()] if text.strip() else []

    chunks: list[str] = []
    buf = ""
    for sent in sentences:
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
            room = chunk_size - len(sent)
            if room <= 0:
                tail = ""
            elif len(tail) > room:
                tail = tail[-room:]
            buf = tail + sent
    if buf.strip():
        chunks.append(buf.strip())
    return [c for c in chunks if c]


def split_text(text: str, chunk_size: int, overlap: int,
               separators: Optional[Sequence[str]] = None,
               keep_separator: bool = True) -> list[str]:
    """分块入口：``separators`` 为空走句末聚合，否则走递归字符切分。"""
    if not separators:
        return chunk_text(text, chunk_size, overlap)

    body = str(text or "")
    if not body.strip():
        return []
    try:
        from langchain_text_splitters import RecursiveCharacterTextSplitter
    except Exception:  # pragma: no cover - 老版本 LangChain 兼容
        from langchain.text_splitter import RecursiveCharacterTextSplitter  # type: ignore[no-redef]

    splitter = RecursiveCharacterTextSplitter(
        chunk_size=max(50, int(chunk_size)),
        chunk_overlap=max(0, min(int(overlap), max(50, int(chunk_size)) - 10)),
        separators=list(separators),
        keep_separator=keep_separator,
    )
    return [piece.strip() for piece in splitter.split_text(body) if piece.strip()]
