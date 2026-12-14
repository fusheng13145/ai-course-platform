"""微调能力的进程内状态与持久化表。

数据集/任务表、按天序号、模型缓存与取消标志都在这里；任何用例模块只通过
本模块读写，避免同一状态被多个 `global` 各自复制一份。
"""
from __future__ import annotations

import json
import threading
from datetime import datetime
from pathlib import Path
from typing import Optional

from ..core.paths import legacy_finetune_dir, resolve_data_dir
from .config import ENGINE_VERSION
from .errors import StoreCorruptedError
from .storage import atomic_write_text, quarantine_corrupt

_LOCK = threading.RLock()

# 数据集： {dataset_id: {"dataset_id","course_id","source","sample_count","created_at","dir"}}
_DATASETS: dict[str, dict] = {}
_TASKS: dict[str, dict] = {}
# 按天序号（数据集/任务各一张）： {"20261017": 3}——删除后不得复用旧号，否则 ID 撞车
_DATASET_SEQ: dict[str, int] = {}
_TASK_SEQ: dict[str, int] = {}
_loaded = False

# 进程内模型/分词器缓存：训练与推理共用，换基座即失效重建。
# task_id 是 adapter 的归属：缓存的是「基座+某个 adapter」，换任务必须重载，否则会拿 A 的权重冒充 B 推理。
_MODEL_HOLDER: dict = {"model": None, "tokenizer": None, "hf_id": None, "task_id": None}

# 协作式取消标志（task_id → 是否已请求取消）：由 cancel_task 置位、训练回调在 step 边界读取
_CANCEL_FLAGS: dict[str, bool] = {}


def data_dir() -> Path:
    """数据目录：显式 `FT_DATA_DIR` > 统一根 > `data/fine_tuning` > 旧 `fine_tune_service/data`。"""
    return resolve_data_dir(("FT_DATA_DIR",), "fine_tuning", legacy_finetune_dir())


def now_iso() -> str:
    """带时区的 ISO 时间戳（`created_at`/`updated_at` 与契约响应同形）。"""
    return datetime.now().astimezone().isoformat(timespec="seconds")


def _today_str() -> str:
    """ID 的日期段。单独成函数是为了让测试**钉日期而不是 monkeypatch 标准库**。"""
    return datetime.now().strftime("%Y%m%d")


def datasets_path() -> Path:
    return data_dir() / "datasets.json"


def tasks_path() -> Path:
    return data_dir() / "tasks.json"


def load_store() -> None:
    global _loaded
    if _loaded:
        return
    for path, table, seq in ((datasets_path(), _DATASETS, _DATASET_SEQ),
                             (tasks_path(), _TASKS, _TASK_SEQ)):
        if not path.exists():
            continue
        try:
            payload = json.loads(path.read_text(encoding="utf-8"))
        except (json.JSONDecodeError, ValueError, OSError) as exc:
            quarantined = quarantine_corrupt(path)
            raise StoreCorruptedError(
                f"引擎存储损坏（{exc}），已隔离至 {quarantined.name}") from exc
        table.clear()
        table.update(payload.get("records", {}))
        seq.clear()
        seq.update({k: int(v) for k, v in (payload.get("seq") or {}).items()})
    _loaded = True


def save_datasets() -> None:
    atomic_write_text(datasets_path(), json.dumps(
        {"version": ENGINE_VERSION, "records": _DATASETS, "seq": _DATASET_SEQ},
        ensure_ascii=False, indent=2))


def save_tasks() -> None:
    atomic_write_text(tasks_path(), json.dumps(
        {"version": ENGINE_VERSION, "records": _TASKS, "seq": _TASK_SEQ},
        ensure_ascii=False, indent=2))


def reset_store() -> None:
    """清空进程内存储（契约测试隔离用）。"""
    global _loaded
    with _LOCK:
        _DATASETS.clear()
        _TASKS.clear()
        _DATASET_SEQ.clear()
        _TASK_SEQ.clear()
        _MODEL_HOLDER.update({"model": None, "tokenizer": None, "hf_id": None, "task_id": None})
        _CANCEL_FLAGS.clear()  # 按天序号会重号，残留的取消标志会把新任务一起跑就判死
        _loaded = False


def next_dataset_id() -> str:
    day = _today_str()
    _DATASET_SEQ[day] = _DATASET_SEQ.get(day, 0) + 1
    return f"ds_{day}_{_DATASET_SEQ[day]:03d}"


def next_task_id() -> str:
    day = _today_str()
    _TASK_SEQ[day] = _TASK_SEQ.get(day, 0) + 1
    return f"ft_{day}_{_TASK_SEQ[day]:03d}"
