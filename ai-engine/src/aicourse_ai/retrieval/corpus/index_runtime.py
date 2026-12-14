"""语料索引的生命周期与课程热缓存。

构建、加载、清理由本模块负责；文档 CRUD 与快照目录归 ``store``，向量编码归
``embedding``，这里只编排两者。课程运行时缓存用文件签名失效，保证索引重建或删除后
不会继续读到旧索引。
"""
from __future__ import annotations

import json
import os
import threading
from pathlib import Path
from typing import Optional

from ..kernel.index import HybridIndex
from ..kernel.source import Chunk
from . import embedding, settings
from . import store as _store
from .chunking import chunk_text

_LOCK = threading.RLock()

# 检索热路径缓存：chunks / 分词 / BM25 / FAISS 索引按课程常驻内存。
_COURSE_RUNTIME: dict[int, dict] = {}

# 与 store 共用同一份索引元数据；测试与清空路径都按模块引用操作。
INDEX_META = _store.INDEX_META


def build_course_index(course_id: int) -> dict:
    """为该课程全部文档建混合索引（BM25 + FAISS 向量），落盘持久化。

    返回 {success, indexed_chunks, error?}。依赖缺失时 success=False，
    调用方按契约降级，不抛异常。
    """
    if not settings.engine_available():
        return {
            "success": False,
            "indexed_chunks": 0,
            "error": "引擎依赖未安装：" + "; ".join(settings.dep_errors())
            + "。请 pip install -r requirements-engine.txt 后重启服务。",
        }
    docs = _store.list_documents(course_id)
    if not docs:
        return {"success": False, "indexed_chunks": 0,
                "error": f"课程 {course_id} 尚无文档，无法建索引"}

    chunk_size = int(os.getenv("RAG_CHUNK_SIZE", "300"))
    overlap = int(os.getenv("RAG_CHUNK_OVERLAP", "50"))

    chunks: list[Chunk] = []
    for doc in docs:
        for i, piece in enumerate(chunk_text(doc["content"], chunk_size, overlap)):
            chunks.append(Chunk(
                text=piece,
                doc_id=doc["id"],
                doc_name=doc["document_name"],
                chunk_no=i,
            ))
    if not chunks:
        return {"success": False, "indexed_chunks": 0, "error": "文档内容为空，无有效分块"}

    with _LOCK:
        vectorized = embedding.embed_texts([c.text for c in chunks])  # 一次批量编码
        hybrid = HybridIndex.from_chunks(
            chunks, vectorized, metric="ip", embed_model=settings.embed_model_name())

        cdir = _store.course_dir(course_id)
        cdir.mkdir(parents=True, exist_ok=True)
        # 统一快照是新内核的标准落盘形态；旧 FAISS 文件同时保留，供回滚与既有
        # 读取路径兼容（两者内容同源，不构成第二套索引算法）。
        hybrid.save_snapshot(cdir)
        if settings.faiss is not None:
            faiss_index = settings.faiss.IndexFlatIP(vectorized.shape[1])
            faiss_index.add(vectorized)
            # faiss 的 C++ 文件 API 在 Windows 非 ASCII 路径下不可用（本仓库目录含中文），
            # 故用内存序列化自行落盘（同样走原子替换，避免崩溃留半截索引）。
            _store.atomic_write_bytes(
                cdir / "index.faiss",
                settings.np.ascontiguousarray(
                    settings.faiss.serialize_index(faiss_index)).tobytes(),
            )
        INDEX_META[course_id] = {
            "indexed_chunks": len(chunks),
            "doc_ids": [d["id"] for d in docs],
            "embed_model": settings.embed_model_name(),
        }
        _COURSE_RUNTIME.pop(course_id, None)
        _store.save_store()
    return {"success": True, "indexed_chunks": len(chunks)}


def course_files_signature(course_dir: Path):
    """索引文件签名；统一快照优先，旧 FAISS 文件作为回退。"""
    chunks_path = course_dir / "chunks.json"
    if not chunks_path.exists():
        return None
    vector_path = course_dir / "vectors.npy"
    if not vector_path.exists():
        vector_path = course_dir / "index.faiss"
    if not vector_path.exists():
        return None
    parts = []
    for path in (chunks_path, vector_path):
        stat = path.stat()
        parts.append((path.name, stat.st_mtime_ns, stat.st_size))
    return tuple(parts)


def load_course_runtime(course_id: int) -> Optional[dict]:
    """按课程懒加载统一 HybridIndex；统一快照优先，旧 FAISS 兼容。"""
    course_dir = _store.course_dir(course_id)
    signature = course_files_signature(course_dir)
    if signature is None:
        _COURSE_RUNTIME.pop(course_id, None)
        return None
    cached = _COURSE_RUNTIME.get(course_id)
    if cached and cached.get("signature") == signature:
        return cached
    with _LOCK:
        cached = _COURSE_RUNTIME.get(course_id)
        if cached and cached.get("signature") == signature:
            return cached
        hybrid = HybridIndex.load_snapshot(course_dir)
        if hybrid is None:
            faiss_path = course_dir / "index.faiss"
            if not faiss_path.exists():
                return None
            chunks_raw = json.loads((course_dir / "chunks.json").read_text(encoding="utf-8"))
            chunks = [Chunk.from_mapping(item) for item in chunks_raw]
            raw = settings.np.frombuffer(faiss_path.read_bytes(), dtype=settings.np.uint8)
            faiss_index = settings.faiss.deserialize_index(raw)
            hybrid = HybridIndex.from_faiss_index(
                faiss_index, chunks, metric="ip", embed_model=settings.embed_model_name())
        if hybrid is None or hybrid.size == 0:
            return None
        hybrid.signature = signature
        runtime = {"signature": signature, "index": hybrid}
        _COURSE_RUNTIME[course_id] = runtime
        return runtime


def clear_course_index(course_id: int) -> None:
    with _LOCK:
        _store.load_store()
        INDEX_META.pop(course_id, None)
        _COURSE_RUNTIME.pop(course_id, None)
        cdir = _store.course_dir(course_id)
        if cdir.exists():
            for name in ("index.faiss", "vectors.npy", "chunks.json", "meta.json"):
                (cdir / name).unlink(missing_ok=True)
            for f in cdir.glob("index.*"):
                f.unlink(missing_ok=True)
        _store.save_store()


def reset_index_state() -> None:
    """清空进程内存储与课程热缓存（契约测试隔离用），不删磁盘快照。"""
    with _LOCK:
        _store.reset_memory()
        _COURSE_RUNTIME.clear()
