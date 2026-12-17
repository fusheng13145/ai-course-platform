# -*- coding: utf-8 -*-
"""SC-11 推广就绪审计纯函数测试（不连接数据库）。"""
from __future__ import annotations

import importlib.util
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def _load():
    spec = importlib.util.spec_from_file_location("pilot_readiness", ROOT / "tools/ops/pilot-readiness.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


pilot = _load()


def test_scale_gap_reports_exact_remaining():
    colleges = [{"id": 1, "status": "ACTIVE"}, {"id": 2, "status": "ACTIVE"}, {"id": 3, "status": "ACTIVE"}]
    courses = [{"id": 4178, "college_id": 1, "status": "ACTIVE", "is_active": 1},
               {"id": 4343, "college_id": 1, "status": "ACTIVE", "is_active": 1}]
    result = pilot.evaluate_pilot(colleges, courses)
    assert result["scale_ready"] is False
    assert result["actual"]["active_colleges"] == 3
    assert result["actual"]["active_courses"] == 2
    assert result["adoption"] == "NOT_MEASURED"
    assert any("还差 8 门" in g for g in result["gaps"])


def test_scale_ready_requires_confirmed_cohort():
    colleges = [{"id": i, "status": "ACTIVE"} for i in range(1, 4)]
    courses = [{"id": i, "college_id": 1, "status": "ACTIVE", "is_active": 1} for i in range(10)]
    pending = pilot.evaluate_pilot(colleges, courses)
    assert pending["scale_ready"] is True
    assert pending["status"] == "PILOT_SCALE_MET_CONFIRM_PENDING"
    confirmed = pilot.evaluate_pilot(colleges, courses, confirmed=True)
    assert confirmed["status"] == "PILOT_SCALE_READY"


def test_inactive_colleges_and_courses_are_excluded():
    colleges = [{"id": 1, "status": "ACTIVE"}, {"id": 2, "status": "DISABLED"}]
    courses = [
        {"id": 1, "college_id": 1, "status": "ACTIVE", "is_active": 1},
        {"id": 2, "college_id": 1, "status": "ACTIVE", "is_active": 0},
        {"id": 3, "college_id": 1, "status": "DRAFT", "is_active": 1},
    ]
    result = pilot.evaluate_pilot(colleges, courses, college_target=2, course_target=3)
    assert result["actual"]["active_colleges"] == 1
    assert result["actual"]["active_courses"] == 1
    assert any("启用院系 1/2" in g for g in result["gaps"])