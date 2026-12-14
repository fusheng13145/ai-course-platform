"""微调任务的状态机：创建、进度、取消、查询与删除。

这里不启动训练线程；`training.start_training` 负责把 `run_training` 放到后台。
"""
from __future__ import annotations

import shutil
from pathlib import Path
from typing import Optional

from . import state
from .config import resolve_base_model
from .datasets import latest_dataset_id


def task_error(cfg: dict, course_id: int) -> Optional[str]:
    """任务可启动性检查：本课程无数据集时给可操作文案（同 rag_service._degrade_error 口径）。

    必须按 `course_id` 判定而不是"全局有没有数据集"：否则课程 A 有数据时，
    课程 B 的 /start 会放行并建出一个 `dataset_id=None`、永远练不成的任务。
    文案里带真实课程号，调用方照抄就能跑通下一步。
    """
    if cfg.get("dataset_id") or latest_dataset_id(course_id):
        return None
    return (f"尚无训练数据集，请先 POST /api/v1/fine-tune/datasets/build/{course_id}"
            "（或 POST /api/v1/fine-tune/datasets 上传 JSONL）")


def create_task(course_id: int, base_model: str, cfg: dict) -> dict:
    with state._LOCK:
        state.load_store()
        task_id = state.next_task_id()
        dataset_id = cfg.get("dataset_id") or latest_dataset_id(course_id)
        task = {
            "task_id": task_id,
            "course_id": course_id,
            "base_model": base_model,
            "hf_model_id": resolve_base_model(base_model),
            "dataset_id": dataset_id,
            "status": "pending",
            "progress": 0.0,
            "current_epoch": 0,
            "total_epochs": cfg["epochs"],
            "loss": None,
            "config": dict(cfg),
            "created_at": state.now_iso(),
            "updated_at": state.now_iso(),
            "error": None,
            "loss_history": [],
            "adapter_dir": str(state.data_dir() / "runs" / task_id),
        }
        state._TASKS[task_id] = task
        state.save_tasks()
        return dict(task)


def get_task(task_id: str) -> Optional[dict]:
    with state._LOCK:
        state.load_store()
        rec = state._TASKS.get(task_id)
        return dict(rec) if rec else None


def update_task(task_id: str, **fields) -> Optional[dict]:
    with state._LOCK:
        state.load_store()
        rec = state._TASKS.get(task_id)
        if not rec:
            return None
        rec.update(fields)
        if "loss_history" in fields:
            hist = fields["loss_history"] or []
            rec["loss"] = hist[-1] if hist else rec.get("loss")
        rec["updated_at"] = state.now_iso()
        state.save_tasks()
        return dict(rec)


def list_tasks(course_id: Optional[int] = None) -> list[dict]:
    with state._LOCK:
        state.load_store()
        rows = [dict(t) for t in state._TASKS.values()]
    if course_id is not None:
        rows = [t for t in rows if t["course_id"] == course_id]
    return sorted(rows, key=lambda t: t["created_at"])


def cancel_task(task_id: str) -> dict:
    rec = get_task(task_id)
    if not rec:
        return {"success": False, "status": "not_found", "error": "任务不存在"}
    if rec["status"] in ("completed", "failed", "cancelled"):
        return {"success": False, "status": rec["status"],
                "error": f"任务已结束（{rec['status']}），无法取消"}
    state._CANCEL_FLAGS[task_id] = True
    if rec["status"] == "pending":  # 训练线程尚未起跑：直接定终态
        update_task(task_id, status="cancelled", progress=0.0)
        return {"success": True, "status": "cancelled"}
    update_task(task_id, status="cancelling")
    return {"success": True, "status": "cancelled"}


def delete_task(task_id: str) -> Optional[dict]:
    with state._LOCK:
        state.load_store()
        rec = state._TASKS.pop(task_id, None)
        if not rec:
            return None
        state.save_tasks()
    shutil.rmtree(Path(rec["adapter_dir"]), ignore_errors=True)
    return dict(rec)


def _progress_pct(step: int, total: int) -> float:
    if not total or total <= 0:
        return 0.0
    return round(max(0.0, min(step / total * 100.0, 99.5)), 1)


def _record_progress(task_id: str, total_steps: int, global_step: int,
                     epoch: float, loss: Optional[float]) -> None:
    """把 Trainer 回调的一次日志写成存储真值。

    单列成函数是为了让「步数/轮次来自 TrainerState」这件事在 CI 里可断言：
    `logs` 只有 loss，`step`/`epoch` 若从 kwargs 取会恒为 None、progress 永远 0.0。
    轮次上限读 `total_epochs`（`create_task` 已冻结），不由调用方重复传。
    """
    if loss is None:
        return
    row = get_task(task_id)
    if not row:
        return
    hist = list(row.get("loss_history") or []) + [round(float(loss), 6)]
    update_task(task_id, loss_history=hist,
                progress=_progress_pct(int(global_step), int(total_steps)),
                current_epoch=min(int(row.get("total_epochs") or 1),
                                  int(float(epoch or 0.0)) + 1))
