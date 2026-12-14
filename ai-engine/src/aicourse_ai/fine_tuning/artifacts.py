"""训练权重的导出与下载元数据。"""
from __future__ import annotations

import os
import zipfile
from pathlib import Path
from typing import Optional

from . import state
from .config import format_size
from .tasks import get_task


def weights_dir() -> Path:
    return state.data_dir() / "weights"


def export_weights(task_id: str, public_base: Optional[str] = None) -> dict:
    """把 adapter 目录打成 zip 落 `data/weights/`，由契约层的 `/weights/{name}` 路由真实可下载。

    file_size 与 download_url 均为落盘真值——§37 的 "15.2MB" 形状不是装饰，
    它是「导出确实发生」的取证点。
    """
    rec = get_task(task_id)
    if not rec:
        return {"error": "任务不存在", "code": 404, "mode": "UNAVAILABLE"}
    if rec["status"] != "completed":
        return {"error": f"任务 {task_id} 尚未完成（当前 {rec['status']}），无权重可导出",
                "code": 503, "mode": "UNAVAILABLE"}
    adir = Path(rec["adapter_dir"])
    if not adir.exists() or (not any(adir.glob("adapter_*.json")) and not any(adir.glob("*.safetensors"))):
        return {"error": f"任务 {task_id} 的 adapter 目录缺失，无法导出",
                "code": 503, "mode": "UNAVAILABLE"}
    weights_dir().mkdir(parents=True, exist_ok=True)
    zip_path = weights_dir() / f"{task_id}.zip"
    tmp = weights_dir() / f".{task_id}.zip.tmp"
    with zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zf:
        for f in sorted(adir.rglob("*")):
            if f.is_file() and "trainer" not in f.parts:
                zf.write(f, arcname=f.relative_to(adir).as_posix())
    os.replace(tmp, zip_path)
    size = zip_path.stat().st_size
    base = (public_base or os.getenv("FT_PUBLIC_BASE", "http://localhost:8600")).rstrip("/")
    return {"download_url": f"{base}/weights/{task_id}.zip", "file_size": format_size(size),
            "size_bytes": size, "format": "peft_lora", "task_id": task_id,
            "local_path": str(zip_path), "code": 200, "mode": "ENGINE"}
