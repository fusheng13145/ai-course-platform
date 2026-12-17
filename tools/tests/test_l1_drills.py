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


def test_l1_06_quiz_drill_script_contract():
    path = OPS / "l1-06-quiz-drill.py"
    text = path.read_text(encoding="utf-8")
    ast.parse(text)
    for token in (
        "quiz-sessions/start",
        "chapter-quiz-sessions/",
        "quiz-stats",
        "resume-same-session",
        "missing-session-404",
        "timeout-rejected",
    ):
        assert token in text, f"L1-06 演练缺少：{token}"


def test_l1_06_service_missing_404_resume_questions_timeout_persist_and_distribution():
    svc = ROOT / "backend/src/main/java/com/aicourse/extension/application/LearningBacklogService.java"
    text = svc.read_text(encoding="utf-8")
    assert "sessionView(active.get(0), true)" in text
    assert "测验会话不存在" in text and text.count("测验会话不存在") >= 2
    assert "@Transactional(noRollbackFor = BusinessException.class)" in text
    assert 'out.put("distribution", distribution)' in text
    assert 'out.put("enrolledCount", enrolled.size())' in text


def test_l1_14_activity_drill_script_contract():
    path = OPS / "l1-14-activity-drill.py"
    text = path.read_text(encoding="utf-8")
    ast.parse(text)
    for token in (
        "/stats/by-class",
        "/interaction/signin/",
        "/interaction/vote/",
        "/interaction/rush/",
        "change-preserves-class-and-notifies-class",
        "move-class-then-notify-only-new-class",
        "rush-update-without-started-column",
        "cleanup_temp_course",
    ):
        assert token in text, f"L1-14 演练缺少：{token}"


def test_l1_14_service_preserves_class_and_counts_late_present():
    svc = ROOT / "backend/src/main/java/com/aicourse/extension/application/LearningBacklogService.java"
    text = svc.read_text(encoding="utf-8")
    assert 'body.containsKey("teachingClassId")' in text
    assert "act.get(\"teaching_class_id\") == null ? null" in text
    assert "r.status IN ('SIGNED','LATE')" in text


def test_l1_15_class_grade_drill_script_contract():
    path = OPS / "l1-15-class-grade-drill.py"
    text = path.read_text(encoding="utf-8")
    ast.parse(text)
    for token in (
        "/grade/report/course/{cid}/class/",
        "/grade/report/course/{cid}/xlsx",
        "/grade/publish/course/{cid}",
        "class-report-weighted",
        "class-report-recomputes-after-transfer",
        "republish-updates-snapshot-class",
        "cleanup_temp_course",
    ):
        assert token in text, f"L1-15 演练缺少：{token}"


def test_l1_15_service_class_report_is_weighted_and_uses_latest_enrollment():
    svc = ROOT / "backend/src/main/java/com/aicourse/extension/application/GradeBacklogService.java"
    text = svc.read_text(encoding="utf-8")
    assert "List<FinalGradeVO> report = gradeService.courseReport(courseId);" in text
    assert text.count("FROM course_enrollments WHERE course_id=? ORDER BY id DESC") >= 3
    assert "SUM(COALESCE(gi.score,0))" not in text