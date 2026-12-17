"""训练数据集的创建、读取、派生与删除。"""
from __future__ import annotations

import json
import shutil
from pathlib import Path
from typing import Optional

from . import state
from .corpus import corpus_dir_or_none, corpus_source, repo_corpus_path
from .samples import build_samples, validate_samples
from .errors import StoreCorruptedError
from .storage import atomic_write_text

__all__ = ["add_dataset", "build_course_dataset", "list_datasets", "get_dataset",
           "latest_dataset_id", "load_samples", "delete_dataset", "validate_samples"]


def add_dataset(course_id: int, samples: list[dict], source: str = "上传") -> dict:
    """登记一份数据集（样本落 `<dir>/datasets/<id>/samples.json`，可人工检视）。"""
    with state._LOCK:
        state.load_store()
        dataset_id = state.next_dataset_id()
        ddir = state.data_dir() / "datasets" / dataset_id
        ddir.mkdir(parents=True, exist_ok=True)
        atomic_write_text(ddir / "samples.json",
                          json.dumps(samples, ensure_ascii=False, indent=2))
        record = {
            "dataset_id": dataset_id,
            "course_id": course_id,
            "source": source,
            "sample_count": len(samples),
            "created_at": state.now_iso(),
            "dir": str(ddir),
        }
        state._DATASETS[dataset_id] = record
        state.save_datasets()
        return dict(record)


def build_course_dataset(course_id: int, source: Optional[str] = None) -> dict:
    """从课程讲义语料派生数据集。`source` 是调用方**可选**提供的原始文本。

    回落链：`source` → `FT_CORPUS_DIR/<course_id>.*` → 仓库内已版本化 `tools/db/data/rag_corpus.json`。
    `source` 之所以可选：Java 端不会传语料体，强制要求 body 会让 `FT_ENABLED=true` 时
    `/start` 恒 503、链路仍不可用（手册 §4 的设计缺口，计划期补出）。
    """
    if source and source.strip():
        kind, text = "inline", source
    else:
        kind, text = corpus_source(course_id)
        if kind == "none":
            return {"success": False, "sample_count": 0,
                    "error": (f"课程 {course_id} 无可派生讲义语料：回落链三级皆空——"
                              f"请在 body 传 source，或设置 FT_CORPUS_DIR / FT_CORPUS_JSON，"
                              f"或改用 POST /api/v1/fine-tune/datasets 上传样本")}
    samples = build_samples(text, f"{kind}#course_{course_id}")
    if not samples:
        return {"success": False, "sample_count": 0,
                "error": f"课程 {course_id} 语料无有效片段，未生成数据集"}
    cdir = corpus_dir_or_none()
    label = {"inline": "调用方提供",
             "repo-json": f"{repo_corpus_path().name} 派生",
             "dir-json": f"{cdir} 派生", "dir-text": f"{cdir} 派生"}[kind]
    saved = add_dataset(course_id, samples, source=label)
    return {"success": True, "dataset_id": saved["dataset_id"],
            "sample_count": saved["sample_count"], "source": saved["source"],
            "created_at": saved["created_at"]}


def list_datasets(course_id: Optional[int] = None) -> list[dict]:
    with state._LOCK:
        state.load_store()
        rows = [dict(d) for d in state._DATASETS.values()]
    if course_id is not None:
        rows = [d for d in rows if d["course_id"] == course_id]
    return sorted(rows, key=lambda d: d["created_at"])


def get_dataset(dataset_id: str) -> Optional[dict]:
    with state._LOCK:
        state.load_store()
        rec = state._DATASETS.get(dataset_id)
        return dict(rec) if rec else None


def latest_dataset_id(course_id: Optional[int]) -> Optional[str]:
    rows = list_datasets(course_id)
    return rows[-1]["dataset_id"] if rows else None


def load_samples(dataset_id: str) -> list[dict]:
    rec = get_dataset(dataset_id)
    if not rec:
        return []
    path = Path(rec["dir"]) / "samples.json"
    if not path.exists():
        return []
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (json.JSONDecodeError, ValueError):
        raise StoreCorruptedError(f"数据集样本文件损坏：{path}")


def delete_dataset(dataset_id: str) -> Optional[dict]:
    with state._LOCK:
        state.load_store()
        rec = state._DATASETS.pop(dataset_id, None)
        if not rec:
            return None
        state.save_datasets()
    shutil.rmtree(Path(rec["dir"]), ignore_errors=True)
    return dict(rec)
