# -*- coding: utf-8 -*-
"""D-04 真库第三门课演练脚本静态契约守卫。"""
from __future__ import annotations

import ast
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "ops" / "d04-pipeline-new-course-drill.py"


def test_d04_drill_script_exists_and_compiles():
    text = SCRIPT.read_text(encoding="utf-8")
    ast.parse(text)
    for token in (
        "pipe.run_plan(",
        "pipe.run_apply(",
        "pipe.run_verify(",
        "PLAN_READY",
        "APPLY_OK",
        "VERIFY_OK",
        "cleanupClean",
        "course-definitions/recycle",
        "SET FOREIGN_KEY_CHECKS=0",
    ):
        assert token in text, f"演练脚本缺少关键步骤：{token}"


def test_d04_drill_uses_isolated_temp_root_and_cleans_up():
    text = SCRIPT.read_text(encoding="utf-8")
    assert "TemporaryDirectory" in text
    assert 'root=root' in text
    assert "if args.keep:" in text  # 默认清理，仅显式 --keep 才保留
    assert "if not result.get(\"ok\")" in text or "cleanupClean" in text