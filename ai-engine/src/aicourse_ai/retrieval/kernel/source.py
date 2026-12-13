"""检索片段的统一来源模型与权限过滤。

为什么需要：语料策略返回 dict，文档图谱策略返回 LangChain ``Document``；
两种形状各自做白名单过滤，权限语义迟早分叉。本模块只认一种 ``Chunk``，
两种策略在边界处做一次适配，权限过滤只在这里实现。
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Iterable, Mapping, Optional, Sequence


@dataclass
class Chunk:
    """一个可检索片段及其来源身份。"""

    text: str
    doc_id: Optional[int | str] = None
    doc_name: str = ""
    chunk_no: int = 0
    metadata: dict[str, Any] = field(default_factory=dict)

    def to_dict(self) -> dict[str, Any]:
        payload = {
            "doc_id": self.doc_id,
            "doc_name": self.doc_name,
            "chunk_no": self.chunk_no,
            "text": self.text,
        }
        if self.metadata:
            payload["metadata"] = dict(self.metadata)
        return payload

    @classmethod
    def from_mapping(cls, item: Mapping[str, Any]) -> "Chunk":
        return cls(
            text=str(item.get("text") or item.get("page_content") or ""),
            doc_id=item.get("doc_id"),
            doc_name=str(item.get("doc_name") or item.get("document_name") or ""),
            chunk_no=int(item.get("chunk_no") or 0),
            metadata=dict(item.get("metadata") or {}),
        )

    @classmethod
    def from_document(cls, document: Any, chunk_no: int = 0) -> "Chunk":
        """适配 LangChain ``Document`` / 任意 ``page_content`` 对象。"""
        metadata = getattr(document, "metadata", None) or {}
        if not isinstance(metadata, dict):
            metadata = {}
        return cls(
            text=str(getattr(document, "page_content", "") or ""),
            doc_name=str(metadata.get("source") or metadata.get("document_name") or ""),
            chunk_no=chunk_no,
            metadata=dict(metadata),
        )

    @property
    def snippet(self) -> str:
        return self.text[:500]


@dataclass
class SearchHit:
    """一条召回结果；``score`` 是融合后的相对分，``rerank_score`` 只在重排后出现。"""

    chunk: Chunk
    score: float
    retrieval: str = "QUERY"
    rerank_score: Optional[float] = None


_PREFIXES = ("[资源] ", "[章节] ", "[课程简介] ")


def normalize_document_names(document_names: Optional[Sequence[str]]) -> Optional[set[str]]:
    """把 Java 侧文档白名单归一化为可比较集合。

    ``None`` 表示不收窄（教师/管理员）；空列表表示没有可见文档，必须 fail-closed，
    不能退化成不过滤。带来源前缀的展示名同时接受去前缀裸名，chunk 名只做精确比较。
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
        for prefix in _PREFIXES:
            if raw.startswith(prefix) and len(raw) > len(prefix):
                accepted.add(raw[len(prefix):])
    return accepted


def allowed_chunk_indices(chunks: Sequence[Chunk],
                          accepted: Optional[set[str]]) -> Optional[set[int]]:
    """白名单命中的 chunk 下标；``None`` 不限制，空集合表示无可见片段。"""
    if accepted is None:
        return None
    return {i for i, chunk in enumerate(chunks) if chunk.doc_name in accepted}


def text_of(item: Any) -> str:
    """从 Chunk / dict / Document / 字符串提取正文，边界适配只做这一处。"""
    if isinstance(item, str):
        return item
    if isinstance(item, Chunk):
        return item.text
    if isinstance(item, Mapping):
        return str(item.get("text") or item.get("page_content") or "")
    return str(getattr(item, "page_content", "") or "")


def doc_name_of(item: Any) -> str:
    if isinstance(item, Chunk):
        return item.doc_name
    if isinstance(item, Mapping):
        return str(item.get("doc_name") or item.get("document_name") or "")
    metadata = getattr(item, "metadata", None) or {}
    return str(metadata.get("source") or metadata.get("document_name") or "") if isinstance(metadata, dict) else ""


def documents_to_chunks(documents: Iterable[Any]) -> list[Chunk]:
    counters: dict[str, int] = {}
    chunks: list[Chunk] = []
    for document in documents:
        chunk = Chunk.from_document(document)
        name = chunk.doc_name
        chunk.chunk_no = counters.get(name, 0)
        counters[name] = chunk.chunk_no + 1
        if chunk.text.strip():
            chunks.append(chunk)
    return chunks
