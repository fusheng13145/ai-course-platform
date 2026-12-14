"""微调引擎的原子落盘与损坏隔离工具。

与 ``retrieval/corpus/store.py`` 的原子落盘语义一致：先写临时文件、flush/fsync 后再
``os.replace``，避免进程崩溃留下半截 JSON；损坏文件改名保留供排查，不直接删除。
"""
from __future__ import annotations

import os
from datetime import datetime
from pathlib import Path


def quarantine_corrupt(path: Path) -> Path:
    """把损坏的存储文件改名保留（加时间戳），供事后排查而非直接删除。"""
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


def atomic_write_text(path: Path, text: str) -> None:
    """先写临时文件再 os.replace 原子替换，避免进程崩溃留下半截 JSON。"""
    atomic_write_bytes(path, text.encode("utf-8"))


def atomic_write_bytes(path: Path, payload: bytes) -> None:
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
