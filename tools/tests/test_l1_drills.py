# -*- coding: utf-8 -*-
"""L1-02/03/06/14/15 真栈专项演练脚本静态契约守卫。"""
from __future__ import annotations

import ast
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OPS = ROOT / "tools" / "ops"


def test_l1_drill_common_exists_and_compiles():
    path = OPS / "l1_drill_common.py"
    text = path.read_text(encoding="utf-8")
    ast.parse(text)
    for token in ("create_temp_course", "cleanup_temp_course", "teacherVisible", "definitionPresent"):
        assert token in text, f"共用演练设施缺少：{token}"


def test_l1_02_grade_drill_script_contract():
    path = OPS / "l1-02-grade-drill.py"
    text = path.read_text(encoding="utf-8")
    ast.parse(text)
    for token in (
        "grade/publish/course/",
        "grade/freeze/course/",
        "grade/appeals",
        "grade/report/course/",
        "snapshot-weighted-total",
        "cleanup_temp_course",
        "write_report",
    ):
        assert token in text, f"L1-02 演练缺少：{token}"


def test_l1_02_browser_e2e_exists():
    path = ROOT / "frontend" / "e2e" / "grade-backlog.spec.ts"
    text = path.read_text(encoding="utf-8")
    assert "成绩公示" in text and "成绩冻结/解冻" in text
    assert "/api/grade/final/me/" in text and "84" in text


def test_l1_03_exam_drill_script_contract():
    path = OPS / "l1-03-exam-drill.py"
    text = path.read_text(encoding="utf-8")
    ast.parse(text)
    for token in (
        "/exam-sessions/{session1}/attendance",
        "/exam-sessions/{session1}/makeup",
        "/exam-papers/{paper_id}/aggregate/student/4",
        "/exam-sessions/start",
        "entry-deadline-rejected",
        "entry-deadline-allows-open",
        "cleanup_temp_course",
        "write_report",
    ):
        assert token in text, f"L1-03 演练缺少：{token}"


def test_l1_03_makeup_writes_start_time_and_order_snapshot():
    svc = ROOT / "backend/src/main/java/com/aicourse/extension/application/GradeBacklogService.java"
    text = svc.read_text(encoding="utf-8")
    assert "VALUES(?,?,'STARTED',?,1,?,?,NOW(),?,?,NOW(),NOW())" in text
    assert "ps.setString(6, src.get(\"question_order\")" in text
    assert "ps.setString(7, src.get(\"option_orders\")" in text