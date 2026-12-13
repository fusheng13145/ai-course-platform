"""统一混合索引：片段、BM25、向量矩阵与融合候选的唯一载体。

物理持久化保留两种兼容形态：
* 语料策略：课程级 ``chunks.json`` + ``index.faiss``；
* 文档图谱策略：文档级 LangChain FAISS 目录。

它们是**存量数据适配器**，不是第二套检索算法。索引的构建、加载、合并、
候选生成与权限过滤全部由 ``HybridIndex`` 承担；新写入优先落统一快照
（``chunks.json`` + ``vectors.npy`` + ``meta.json``），旧格式只读兼容。
"""
from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Optional, Sequence

from .chunking import tokenize
from .ranking import BM25Okapi, bm25_rank, vector_rank
from .source import Chunk, allowed_chunk_indices, normalize_document_names

try:
    import numpy as np
except Exception:  # pragma: no cover
    np = None


def _write_bytes(path: Path, payload: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(f".{path.name}.tmp")
    with open(tmp, "wb") as fh:
        fh.write(payload)
        fh.flush()
        os.fsync(fh.fileno())
    os.replace(tmp, path)


def _write_text(path: Path, text: str) -> None:
    _write_bytes(path, text.encode("utf-8"))


@dataclass
class HybridIndex:
    """一个课程/文档的混合索引；``vectors`` 必须与 ``chunks`` 行对齐。"""

    chunks: list[Chunk]
    vectors: Any = None
    metric: str = "ip"
    corpus_tokens: list[list[str]] = field(default_factory=list)
    bm25: Any = None
    embed_model: str = ""
    signature: tuple = ()

    def __post_init__(self):
        if self.vectors is not None and np is not None:
            self.vectors = np.asarray(self.vectors, dtype="float32")
        if not self.corpus_tokens:
            self.corpus_tokens = [tokenize(chunk.text) for chunk in self.chunks]
        if self.bm25 is None and BM25Okapi is not None and any(self.corpus_tokens):
            self.bm25 = BM25Okapi(self.corpus_tokens)

    @property
    def size(self) -> int:
        return len(self.chunks)

    def allowed_indices(self, document_names: Optional[Sequence[str]]) -> Optional[set[int]]:
        return allowed_chunk_indices(self.chunks, normalize_document_names(document_names))

    def candidates(self, query: str, query_vec, pool: int,
                   allowed_indices: Optional[set[int]] = None) -> tuple[list, list]:
        """返回 (BM25 命中, 向量命中)；两路都在白名单过滤后才截断。"""
        sparse = bm25_rank(self.corpus_tokens, tokenize(query), pool, self.bm25,
                           allowed_indices=allowed_indices)
        dense = []
        if query_vec is not None:
            dense = vector_rank(self.vectors, query_vec, pool,
                                allowed_indices=allowed_indices, metric=self.metric)
        return sparse, dense

    def merge(self, other: "HybridIndex") -> "HybridIndex":
        if other is None or other.size == 0:
            return self
        chunks = list(self.chunks) + list(other.chunks)
        vectors = None
        if self.vectors is not None and other.vectors is not None and np is not None:
            vectors = np.vstack([self.vectors, other.vectors])
        metric = self.metric if self.vectors is not None else other.metric
        return HybridIndex(
            chunks=chunks,
            vectors=vectors,
            metric=metric,
            embed_model=self.embed_model or other.embed_model,
        )

    def save_snapshot(self, directory: Path | str) -> None:
        """统一快照落盘；调用方负责目录隔离。"""
        if np is None:
            raise RuntimeError("numpy 不可用，无法保存索引快照")
        target = Path(directory)
        target.mkdir(parents=True, exist_ok=True)
        _write_text(target / "chunks.json",
                    json.dumps([chunk.to_dict() for chunk in self.chunks], ensure_ascii=False))
        if self.vectors is None:
            raise RuntimeError("索引没有向量，拒绝落盘为统一快照")
        tmp = target / f".vectors.npy.tmp"
        with open(tmp, "wb") as fh:
            np.save(fh, np.asarray(self.vectors, dtype="float32"))
            fh.flush()
            os.fsync(fh.fileno())
        os.replace(tmp, target / "vectors.npy")
        _write_text(target / "meta.json", json.dumps({
            "version": "1",
            "metric": self.metric,
            "embed_model": self.embed_model,
            "chunk_count": self.size,
            "dimension": int(self.vectors.shape[1]) if getattr(self.vectors, "ndim", 0) == 2 else 0,
        }, ensure_ascii=False))

    @classmethod
    def load_snapshot(cls, directory: Path | str) -> Optional["HybridIndex"]:
        target = Path(directory)
        chunks_path = target / "chunks.json"
        vectors_path = target / "vectors.npy"
        if np is None or not chunks_path.exists() or not vectors_path.exists():
            return None
        try:
            raw_chunks = json.loads(chunks_path.read_text(encoding="utf-8"))
            chunks = [Chunk.from_mapping(item) for item in raw_chunks if item.get("text")]
            vectors = np.load(vectors_path).astype("float32")
            meta_path = target / "meta.json"
            meta = json.loads(meta_path.read_text(encoding="utf-8")) if meta_path.exists() else {}
            if len(chunks) != len(vectors):
                return None
            return cls(chunks=chunks, vectors=vectors,
                       metric=str(meta.get("metric") or "ip"),
                       embed_model=str(meta.get("embed_model") or ""),
                       signature=_dir_signature(target))
        except Exception:
            return None

    @classmethod
    def from_chunks(cls, chunks: Sequence[Chunk], vectors, metric: str = "ip",
                    embed_model: str = "") -> "HybridIndex":
        return cls(chunks=list(chunks), vectors=vectors, metric=metric, embed_model=embed_model)

    @classmethod
    def from_faiss_index(cls, faiss_index, chunks: Sequence[Chunk],
                         metric: str = "ip", embed_model: str = "") -> Optional["HybridIndex"]:
        """从 FAISS IndexFlat 重建（存量语料索引兼容）。"""
        if np is None or faiss_index is None:
            return None
        try:
            vectors = faiss_index.reconstruct_n(0, faiss_index.ntotal)
        except Exception:
            return None
        if len(chunks) != len(vectors):
            return None
        return cls(chunks=list(chunks), vectors=vectors, metric=metric, embed_model=embed_model)

    @classmethod
    def from_langchain_faiss(cls, faiss_db, metric: str = "l2",
                             embed_model: str = "") -> Optional["HybridIndex"]:
        """从 LangChain FAISS 重建（存量文档图谱索引兼容）。"""
        if faiss_db is None or np is None:
            return None
        try:
            index = faiss_db.index
            ntotal = int(index.ntotal)
            mapping = faiss_db.index_to_docstore_id
            chunks: list[Chunk] = []
            counters: dict[str, int] = {}
            for row in range(ntotal):
                doc = faiss_db.docstore.search(mapping[row])
                if doc is None or not getattr(doc, "page_content", ""):
                    return None
                chunk = Chunk.from_document(doc)
                chunk.chunk_no = counters.get(chunk.doc_name, 0)
                counters[chunk.doc_name] = chunk.chunk_no + 1
                chunks.append(chunk)
            vectors = index.reconstruct_n(0, ntotal)
            if len(chunks) != len(vectors):
                return None
            return cls(chunks=chunks, vectors=vectors, metric=metric, embed_model=embed_model)
        except Exception:
            return None


def _dir_signature(path: Path) -> tuple:
    parts = []
    for name in ("chunks.json", "vectors.npy", "meta.json"):
        f = path / name
        if not f.exists():
            return ()
        stat = f.stat()
        parts.append((name, stat.st_mtime_ns, stat.st_size))
    return tuple(parts)


def normalize_query_vector(vector, metric: str = "ip"):
    """内积检索要求单位向量；L2 保留原始向量。"""
    if vector is None or np is None:
        return vector
    arr = np.asarray(vector, dtype="float32")
    if arr.ndim == 1:
        arr = arr.reshape(1, -1)
    if metric != "ip":
        return arr
    norms = np.linalg.norm(arr, axis=1, keepdims=True)
    norms = np.where(norms == 0, 1.0, norms)
    return arr / norms
