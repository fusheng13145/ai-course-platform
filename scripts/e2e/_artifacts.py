# -*- coding: utf-8 -*-
"""E2E 结果文件的统一落点：`logs/test-runs/e2e/`（已被 .gitignore 忽略）。

为什么要这个模块：四个 e2e 脚本原先各写各的——三个写在 `scripts/e2e/`（源码树内），
`e2e_security_verify.py` 用相对路径 `open("e2e_security_result.json")`，在仓库根跑一次
就在根目录留一个 JSON。落点统一走本模块，产物不再散落在仓库根或源码目录。

需要换目录（临时沙箱、CI）时设环境变量 `E2E_ARTIFACT_DIR`。
"""
import json
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def artifact_dir() -> Path:
    override = os.environ.get("E2E_ARTIFACT_DIR")
    path = Path(override) if override else ROOT / "logs" / "test-runs" / "e2e"
    path.mkdir(parents=True, exist_ok=True)
    return path


def write_result(name: str, payload) -> Path:
    """把结果写进统一目录，返回实际路径（脚本打印它，便于取证时定位）。"""
    path = artifact_dir() / name
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    return path
