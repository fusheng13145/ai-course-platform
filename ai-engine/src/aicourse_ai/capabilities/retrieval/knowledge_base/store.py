"""知识库文档存储与索引元数据（进程内表 + 原子落盘）。"""
from __future__ import annotations

import json
import os
import threading
from pathlib import Path
from typing import Optional

from ....core.paths import legacy_knowledge_dir, resolve_data_dir

STORE_VERSION = "1.1"

_LOCK = threading.RLock()

# 全局文档表： {id: {id, course_id, document_name, content}}
DOCS: dict[int, dict] = {}
NEXT_ID = 1
loaded = False

# 已建索引标记： {course_id: {"indexed_chunks": n, "doc_ids": [...], "built_at": ts}}
INDEX_META: dict[int, dict] = {}


class StoreCorruptedError(RuntimeError):
    """文档存储文件损坏且无法解析时抛出。

    保留"引擎故障"的显式语义：调用方（检索/健康检查）不应把它当作"无结果"静默处理，
    而应向上报错或按契约降级，避免损坏后检索悄悄返回空。
    """


def data_dir() -> Path:
    """数据目录：显式 `RAG_DATA_DIR` > 统一根 `AICOURSE_ENGINE_DATA_DIR` >
    `python-services/data/knowledge`（目录已存在时）> 旧 `deepgraph_rag/data/knowledge`。

    统一根与旧目录的裁决集中在 `aicourse_engine.data_paths`；存量部署不设新变量时
    仍读旧目录，保证 4178 语料与索引不失效。
    """
    return resolve_data_dir(("RAG_DATA_DIR",), "knowledge_base", legacy_knowledge_dir())


def course_dir(course_id: int) -> Path:
    return data_dir() / f"course_{course_id}"


def docs_path() -> Path:
    return data_dir() / "documents.json"


def load_store() -> None:
    """载入全局文档表。

    损坏恢复语义：文件存在但解析失败时，**不静默清空**——先把损坏文件另存为
    `.corrupt` 以便排查，再抛出 `StoreCorruptedError`，让上层（检索/健康检查）显式
    感知引擎故障，而不是返回空结果伪装成功。正常载入后才置 `loaded`。
    """
    global NEXT_ID, loaded
    if loaded:
        return
    path = docs_path()
    if path.exists():
        try:
            payload = json.loads(path.read_text(encoding="utf-8"))
        except (json.JSONDecodeError, ValueError, OSError) as exc:
            quarantined = quarantine_corrupt(path)
            raise StoreCorruptedError(
                f"文档存储损坏（{exc}），已隔离至 {quarantined.name}"
            ) from exc
        DOCS.clear()
        DOCS.update({int(k): v for k, v in payload.get("documents", {}).items()})
        INDEX_META.clear()
        INDEX_META.update({int(k): v for k, v in payload.get("indexes", {}).items()})
        NEXT_ID = payload.get("next_id", max(DOCS, default=0) + 1)
    loaded = True


def quarantine_corrupt(path: Path) -> Path:
    """把损坏的存储文件改名保留（加时间戳），供事后排查而非直接删除。"""
    from datetime import datetime

    stamp = datetime.now().strftime("%Y%m%d%H%M%S")
    target = path.with_name(f"{path.name}.corrupt.{stamp}")
    try:
        os.replace(path, target)
    except OSError:
        # 改名失败（例如同秒冲突）时退回带随机后缀，确保原文件不被后续写入覆盖
        target = path.with_name(f"{path.name}.corrupt.{stamp}.{os.getpid()}")
        try:
            os.replace(path, target)
        except OSError:
            pass
    return target


def _atomic_write_text(path: Path, text: str) -> None:
    """先写临时文件再 os.replace 原子替换，避免进程崩溃留下半截 JSON。"""
    _atomic_write_bytes(path, text.encode("utf-8"))


def _atomic_write_bytes(path: Path, payload: bytes) -> None:
    """字节级原子替换落盘（先写临时文件、flush/fsync 再 os.replace）。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(f".{path.name}.tmp")
    try:
        with open(tmp, "wb") as fh:
            fh.write(payload)
            fh.flush()
            os.fsync(fh.fileno())
        os.replace(tmp, path)
    finally:
        if tmp.exists():
            try:
                tmp.unlink()
            except OSError:
                pass


def save_store() -> None:
    _atomic_write_text(
        docs_path(),
        json.dumps(
            {
                "version": STORE_VERSION,
                "next_id": NEXT_ID,
                "documents": {str(k): v for k, v in DOCS.items()},
                "indexes": {str(k): v for k, v in INDEX_META.items()},
            },
            ensure_ascii=False,
            indent=2,
        ),
    )


def reset_memory() -> None:
    """清空进程内文档表与索引元数据（不删磁盘快照）。"""
    global NEXT_ID, loaded
    with _LOCK:
        DOCS.clear()
        INDEX_META.clear()
        NEXT_ID = 1
        loaded = False


def add_document(course_id: int, document_name: str, content: str) -> dict:
    global NEXT_ID
    with _LOCK:
        load_store()
        doc_id = NEXT_ID
        NEXT_ID += 1
        doc = {
            "id": doc_id,
            "course_id": course_id,
            "document_name": document_name,
            "content": content,
        }
        DOCS[doc_id] = doc
        # 新增资料后旧索引不再覆盖最新语料；必须失效并要求重新 build，
        # 否则检索会继续命中旧 chunk，且从响应上完全看不出资料已变。
        invalidate_course_index(course_id)
        save_store()
        return dict(doc)


def get_document(document_id: int) -> Optional[dict]:
    with _LOCK:
        load_store()
        doc = DOCS.get(document_id)
        return dict(doc) if doc else None


def update_document(document_id: int, content: str) -> Optional[dict]:
    with _LOCK:
        load_store()
        doc = DOCS.get(document_id)
        if not doc:
            return None
        doc["content"] = content
        # 改内容同样会让旧 chunk 与原文不一致；失效后按既有契约提示重新建索引。
        invalidate_course_index(doc["course_id"])
        save_store()
        return dict(doc)


def delete_document(document_id: int) -> Optional[dict]:
    with _LOCK:
        load_store()
        doc = DOCS.pop(document_id, None)
        if not doc:
            return None
        invalidate_course_index(doc["course_id"])
        save_store()
        return dict(doc)


def list_documents(course_id: Optional[int] = None) -> list[dict]:
    with _LOCK:
        load_store()
        docs = [dict(d) for d in DOCS.values()]
    if course_id is not None:
        docs = [d for d in docs if d["course_id"] == course_id]
    return sorted(docs, key=lambda d: d["id"])


def index_status(course_id: int) -> Optional[dict]:
    with _LOCK:
        load_store()
        meta = INDEX_META.get(course_id)
        return dict(meta) if meta else None


def invalidate_course_index(course_id: int) -> None:
    """文档变更后该课程索引视为过期（检索时回退降级语义，需重新 build）。

    同时删除 `index.*` 与 `chunks.json`，避免旧分块残留被检索复用。
    """
    meta = INDEX_META.pop(course_id, None)
    if meta:
        cdir = course_dir(course_id)
        for f in list(cdir.glob("index.*")) + [cdir / "chunks.json"]:
            try:
                f.unlink(missing_ok=True)
            except OSError:
                pass
