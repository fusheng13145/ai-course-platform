# -*- coding: utf-8 -*-
"""SC-03 运行期跨课程对象级越权专项演练。

使用真实后端（8080）与真实 MySQL 数据，构造三角色对照：
- 学生 student2（仅选修 4178，未选修 4343）访问 4343 的试卷/题目/提交/知识点资源/学习路径 → 403；
- 教师 teacher（4178 负责人，非 4343 成员）访问 4343 的教学班/名单/选课/试卷/提交 → 403；
- ts02（4343 负责人）与 student2 在本课对象上的正向对照 → 200。

所有断言均为只读请求，不写库、不创建临时业务行。
"""
import json
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools" / "e2e"))
import e2e_verify_network_course as e  # noqa: E402

OUT = ROOT / "logs" / "sc03-cross-course-drill.json"
DB_PREFIX = "USE ai_course_platform; "


def query(sql):
    rows = e.db(DB_PREFIX + sql)
    if rows and rows[0].startswith("<SQL_ERROR>"):
        raise RuntimeError(rows[0])
    return [row.split("\t") for row in rows]


def one(sql):
    rows = query(sql)
    if not rows:
        raise RuntimeError("empty query: " + sql)
    return rows[0]


def login(username, password="123456"):
    s = e.Session(username)
    ok, st, obj = s.login(username, password)
    if not ok:
        raise RuntimeError(f"login failed for {username}: {st} {obj}")
    return s


def data_of(obj):
    return obj.get("data") if isinstance(obj, dict) else None


def main():
    results = []

    def check(case_id, actor, method, path, expect_status, note="", predicate=None):
        session = sessions[actor]
        st, obj, _ = session.req(method, path)
        code = obj.get("code") if isinstance(obj, dict) else None
        msg = obj.get("message") if isinstance(obj, dict) else ""
        passed = st == expect_status and code == expect_status
        if passed and predicate is not None:
            try:
                passed = bool(predicate(data_of(obj), obj))
            except Exception:
                passed = False
        results.append({
            "caseId": case_id,
            "actor": actor,
            "method": method,
            "path": path,
            "expectStatus": expect_status,
            "actualStatus": st,
            "actualCode": code,
            "message": msg,
            "verdict": "PASS" if passed else "FAIL",
            "note": note,
        })
        print(("PASS " if passed else "FAIL ") + f"{case_id}: {actor} {method} {path} -> {st} (expect {expect_status}) {note}")
        return passed

    # 取真实对象：student2 仅选修 4178；4343 有已发布试卷/提交/知识点/教学班。
    student_id, student_username = one(
        "SELECT ce.student_id, u.username FROM course_enrollments ce "
        "JOIN users u ON u.id = ce.student_id "
        "WHERE ce.course_id = 4178 AND ce.is_active = 1 "
        "AND NOT EXISTS (SELECT 1 FROM course_enrollments x "
        "WHERE x.student_id = ce.student_id AND x.course_id = 4343 AND x.is_active = 1) "
        "ORDER BY ce.student_id LIMIT 1"
    )
    point_4343 = one("SELECT id FROM knowledge_points WHERE course_id = 4343 ORDER BY id LIMIT 1")[0]
    point_4178 = one("SELECT id FROM knowledge_points WHERE course_id = 4178 ORDER BY id LIMIT 1")[0]
    paper_4343 = one("SELECT id FROM exam_papers WHERE course_id = 4343 AND status = 'PUBLISHED' ORDER BY id LIMIT 1")[0]
    paper_4178 = one("SELECT id FROM exam_papers WHERE course_id = 4178 AND status = 'PUBLISHED' ORDER BY id LIMIT 1")[0]
    sub_4343 = one(
        "SELECT s.id FROM submissions s JOIN tasks t ON t.id = s.task_id "
        "WHERE t.course_id = 4343 ORDER BY s.id LIMIT 1"
    )[0]
    sub_4178 = one(
        "SELECT s.id FROM submissions s JOIN tasks t ON t.id = s.task_id "
        "WHERE t.course_id = 4178 ORDER BY s.id LIMIT 1"
    )[0]
    class_4343 = one("SELECT id FROM teaching_classes WHERE course_id = 4343 ORDER BY id LIMIT 1")[0]
    class_4178 = one("SELECT id FROM teaching_classes WHERE course_id = 4178 ORDER BY id LIMIT 1")[0]

    sessions = {
        student_username: login(student_username),
        "teacher": login("teacher"),
        "ts02": login("ts02"),
    }

    # 正向对照组：学生在本课可读同一批接口；教师/ts02 在本课有管理权。
    check("S03-POS-01", student_username, "GET", f"/exam-papers/{paper_4178}", 200, "本课已发布试卷可读")
    check("S03-POS-02", student_username, "GET", f"/knowledge/points/{point_4178}/resources", 200, "本课知识点资源可读")
    check("S03-POS-03", student_username, "GET", "/learning-paths/active/4178", 200, "本课活跃学习路径可读")
    check("S03-POS-04", "teacher", "GET", "/teaching-classes/course/4178", 200, "本课教学班列表可读")
    check("S03-POS-05", "teacher", "GET", f"/teaching-classes/{class_4178}/members", 200, "本课教学班名单可读")
    check("S03-POS-06", "teacher", "GET", f"/exam-papers/{paper_4178}", 200, "本课试卷可读")
    check("S03-POS-07", "teacher", "GET", f"/submissions/{sub_4178}", 200, "本课提交可读")
    check("S03-POS-08", "ts02", "GET", "/teaching-classes/course/4343", 200, "4343 负责人教学班可读")
    check("S03-POS-09", "ts02", "GET", f"/teaching-classes/{class_4343}/members", 200, "4343 负责人名单可读")
    check("S03-POS-10", "ts02", "GET", f"/teaching-classes/{class_4343}/members/detail", 200, "4343 负责人名单来源可读")
    check("S03-POS-11", "ts02", "GET", f"/exam-papers/{paper_4343}", 200, "4343 负责人试卷可读")
    check("S03-POS-12", "ts02", "GET", f"/submissions/{sub_4343}", 200, "4343 负责人提交可读")

    # 学生跨课程对象越权：全部 403，不泄露他课资源。
    check("S03-STU-01", student_username, "GET", f"/exam-papers/{paper_4343}", 403, "他课试卷详情")
    check("S03-STU-02", student_username, "GET", f"/exam-papers/{paper_4343}/questions", 403, "他课试卷题目")
    check("S03-STU-03", student_username, "GET", f"/submissions/{sub_4343}", 403, "他课他人提交")
    check("S03-STU-04", student_username, "GET", f"/knowledge/points/{point_4343}/resources", 403, "他课知识点资源")
    check("S03-STU-05", student_username, "GET", "/learning-paths/active/4343", 403, "他课活跃学习路径")
    check("S03-STU-06", student_username, "GET", f"/learning-paths/generate?courseId=4343&pointId={point_4343}", 403, "他课学习路径生成")
    check("S03-STU-07", student_username, "GET", f"/exam-papers/{paper_4343}/knowledge-analysis", 403, "他课试卷学情分析")
    check("S03-STU-08", student_username, "GET", f"/exam-papers/{paper_4343}/targets", 403, "他课试卷目标班级")
    check(
        "S03-STU-09", student_username, "GET", "/exam-papers/course/4343", 200,
        "他课试卷列表按查询范围收窄为空",
        lambda d, _o: isinstance(d, dict) and d.get("total") == 0 and d.get("list") == [],
    )
    check("S03-STU-10", student_username, "GET", "/knowledge/overview?courseId=4343", 403, "他课知识点总览")
    check("S03-STU-11", student_username, "GET", "/knowledge/search?courseId=4343&keyword=a", 403, "他课知识点搜索")

    # 教师跨课程名单/考试/提交越权：全部 403。
    check("S03-TEA-01", "teacher", "GET", "/teaching-classes/course/4343", 403, "他课教学班列表")
    check("S03-TEA-02", "teacher", "GET", f"/teaching-classes/{class_4343}", 403, "他课教学班详情")
    check("S03-TEA-03", "teacher", "GET", f"/teaching-classes/{class_4343}/members", 403, "他课教学班名单")
    check("S03-TEA-04", "teacher", "GET", f"/teaching-classes/{class_4343}/members/detail", 403, "他课名单来源明细")
    check("S03-TEA-05", "teacher", "GET", "/enrollments?courseId=4343", 403, "全量选课名单接口仅管理员（角色门禁）")
    check("S03-TEA-06", "teacher", "GET", f"/exam-papers/{paper_4343}", 403, "他课试卷详情")
    check("S03-TEA-07", "teacher", "GET", f"/submissions/{sub_4343}", 403, "他课提交详情")

    # 未登录阴性对照：证明接口本身受认证保护，而非对所有人放行。
    anon = e.Session("anonymous")
    st, obj, _ = anon.req("GET", f"/exam-papers/{paper_4343}")
    results.append({
        "caseId": "S03-ANON-01", "actor": "anonymous", "method": "GET",
        "path": f"/exam-papers/{paper_4343}", "expectStatus": 401,
        "actualStatus": st, "actualCode": obj.get("code") if isinstance(obj, dict) else None,
        "message": obj.get("message") if isinstance(obj, dict) else "",
        "verdict": "PASS" if st == 401 else "FAIL", "note": "未登录阴性对照",
    })
    print(("PASS " if st == 401 else "FAIL ") + f"S03-ANON-01: anonymous -> {st} (expect 401)")

    failed = [r for r in results if r["verdict"] != "PASS"]
    summary = {
        "verdict": "PASS" if not failed else "FAIL",
        "actors": {"student": student_username, "studentId": int(student_id), "teacherOwner4178": "teacher", "teacherOwner4343": "ts02"},
        "objects": {
            "point4178": int(point_4178), "point4343": int(point_4343),
            "paper4178": int(paper_4178), "paper4343": int(paper_4343),
            "submission4178": int(sub_4178), "submission4343": int(sub_4343),
            "class4178": int(class_4178), "class4343": int(class_4343),
        },
        "total": len(results),
        "passed": len(results) - len(failed),
        "failed": len(failed),
        "results": results,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"[sc03] {summary['verdict']} {summary['passed']}/{summary['total']} -> {OUT}")
    return 0 if not failed else 1


if __name__ == "__main__":
    sys.exit(main())