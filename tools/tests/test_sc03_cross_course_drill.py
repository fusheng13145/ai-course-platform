# -*- coding: utf-8 -*-
"""SC-03 跨课程越权专项演练脚本的静态契约守卫。"""
import py_compile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "ops" / "sc03-cross-course-access-drill.py"


def test_sc03_drill_compiles_and_covers_required_cross_course_cases():
    py_compile.compile(str(SCRIPT), doraise=True)
    text = SCRIPT.read_text(encoding="utf-8")

    for required in [
        "S03-STU-01", "S03-STU-02", "S03-STU-03", "S03-STU-04",
        "S03-STU-05", "S03-STU-06", "S03-TEA-01", "S03-TEA-02",
        "S03-TEA-03", "S03-TEA-04", "S03-ANON-01",
        "/exam-papers/{paper_4343}",
        "/submissions/{sub_4343}",
        "/knowledge/points/{point_4343}/resources",
        "/learning-paths/active/4343",
        "/teaching-classes/{class_4343}/members",
        "/teaching-classes/{class_4343}/members/detail",
        "student2",
    ]:
        assert required in text, f"missing {required}"

    # 演练必须只读：禁止任何写请求方法出现在 check() 的调用参数里。
    assert '"POST"' not in text and '"PUT"' not in text and '"DELETE"' not in text
    assert "USE ai_course_platform; " in text