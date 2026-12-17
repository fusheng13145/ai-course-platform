# -*- coding: utf-8 -*-
"""L1-03 缺考/缓考/补考登记 + 入场截止 真栈专项演练（真实 MySQL + API 8080）。

覆盖：
1. 考试考勤列表按在读选课生成（默认 PRESENT）；教师登记 ABSENT/DEFERRED 落库；
   非法状态 400；学生调用 403；
2. 补考会话创建：复制源会话试卷/学生/教学班，attempt_number=max+1，is_makeup=1，
   start_time 非空（修复缺 start_time 导致后续交卷/收卷 NPE），question_order 快照沿用源会话；
3. 聚合 BEST/LAST：两场 90/70 → BEST=90、LAST=70；无成绩会话 → score=null；
4. 入场截止：开考后 30 分钟截止的试卷 → 403「已超过入场截止时间」；
   截止 180 分钟的同卷（已开考 60 分钟）→ 200 正常开考（不误伤）。
临时课程夹具，结束彻底清理并复核零残留。
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

from l1_drill_common import (  # noqa: E402
    ROOT,
    cli,
    cleanup_temp_course,
    create_temp_course,
    mysql_config,
    scalar,
    sql_exec,
    sql_rows,
    write_report,
)
from tools.ops.batch_ops.common import ApiError, data_list, data_obj  # noqa: E402

DEFAULT_REPORT = ROOT / "logs" / "l1-03-exam-drill.json"


def _step(steps: list[dict[str, Any]], name: str, ok: bool, detail: Any) -> None:
    steps.append({"name": name, "ok": bool(ok), "detail": detail})


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="L1-03 缺考/缓考/补考与入场截止 真栈演练")
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT)
    args = parser.parse_args(argv)
    mysql = mysql_config()
    teacher, admin, student, student2 = cli()
    steps: list[dict[str, Any]] = []
    course: dict[str, Any] | None = None
    result: dict[str, Any] = {"ok": False, "steps": steps, "cleanup": None}
    try:
        course = create_temp_course(teacher, admin, "L103")
        cid = int(course["courseId"])
        sql_exec(
            f"""
INSERT INTO teaching_classes(course_id,name,code,lead_teacher_id,status,created_by,created_at,updated_at)
VALUES({cid},'L1-03 班A','L103A',2,'ACTIVE',2,NOW(),NOW());
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 4,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1;
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 5,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1;
INSERT INTO exam_papers(title,course_id,creator_id,status,total_score,duration,question_count,max_attempts,visibility,entry_deadline_minutes,makeup_aggregate,is_active,start_time,end_time,created_at,updated_at)
VALUES('L1-03 考试卷',{cid},2,'PUBLISHED',100,60,3,3,'COURSE',0,'BEST',1,DATE_SUB(NOW(), INTERVAL 1 HOUR),DATE_ADD(NOW(), INTERVAL 3 HOUR),NOW(),NOW());
""",
            mysql,
        )
        paper_id = int(scalar(f"SELECT id FROM exam_papers WHERE course_id={cid} AND title='L1-03 考试卷' LIMIT 1", mysql))
        sql_exec(
            f"""
INSERT INTO exam_sessions(exam_paper_id,student_id,status,attempt_number,start_time,submit_time,total_score,question_order,option_orders,teaching_class_id,created_at,updated_at)
SELECT {paper_id},4,'SUBMITTED',1, DATE_SUB(NOW(), INTERVAL 1 HOUR), DATE_SUB(NOW(), INTERVAL 40 MINUTE), 90, '["101","102"]', '{{}}', tc.id, NOW(), NOW()
FROM teaching_classes tc WHERE tc.course_id={cid} ORDER BY tc.id LIMIT 1;
INSERT INTO exam_sessions(exam_paper_id,student_id,status,attempt_number,start_time,submit_time,total_score,is_makeup,question_order,option_orders,teaching_class_id,created_at,updated_at)
SELECT {paper_id},4,'SUBMITTED',2, DATE_SUB(NOW(), INTERVAL 20 MINUTE), DATE_SUB(NOW(), INTERVAL 10 MINUTE), 70, 1, '["101","102"]', '{{}}', tc.id, NOW(), NOW()
FROM teaching_classes tc WHERE tc.course_id={cid} ORDER BY tc.id LIMIT 1;
""",
            mysql,
        )
        session1 = int(scalar(
            f"SELECT id FROM exam_sessions WHERE exam_paper_id={paper_id} AND student_id=4 AND attempt_number=1",
            mysql,
        ))
        result.update({"courseId": cid, "paperId": paper_id, "sessionId": session1})

        # 1) 考勤列表（两名在读学生，默认 PRESENT）
        att = data_list(teacher.get(f"/exam-sessions/{session1}/attendance")) or []
        by_sid = {int(r["student_id"]): r for r in att}
        _step(
            steps,
            "attendance-list",
            len(att) == 2 and by_sid[4]["status"] == "PRESENT" and by_sid[5]["status"] == "PRESENT",
            att,
        )

        # 2) 学生无权查看/登记考勤
        try:
            student.get(f"/exam-sessions/{session1}/attendance")
            _step(steps, "student-attendance-forbidden", False, "学生未受限")
        except ApiError as exc:
            _step(steps, "student-attendance-forbidden", exc.status == 403, {"status": exc.status})

        # 3) 非法状态 400，合法登记落库
        try:
            teacher.patch(f"/exam-sessions/{session1}/attendance", {"records": [{"studentId": 4, "status": "BAD"}]})
            _step(steps, "attendance-invalid-status", False, "非法状态未被拒绝")
        except ApiError as exc:
            _step(steps, "attendance-invalid-status", exc.status == 400, {"status": exc.status, "message": str(exc)})
        marked = data_obj(teacher.patch(
            f"/exam-sessions/{session1}/attendance",
            {"records": [
                {"studentId": 4, "status": "ABSENT", "reason": "病假缺考"},
                {"studentId": 5, "status": "DEFERRED", "reason": "申请缓考"},
            ]},
        )) or {}
        att2 = {int(r["student_id"]): r for r in data_list(teacher.get(f"/exam-sessions/{session1}/attendance")) or []}
        _step(
            steps,
            "attendance-mark",
            int(marked.get("updated") or 0) == 2
            and att2[4]["status"] == "ABSENT" and att2[4].get("reason") == "病假缺考"
            and att2[5]["status"] == "DEFERRED" and att2[5].get("reason") == "申请缓考",
            {"marked": marked, "after": att2},
        )

        # 4) 补考会话
        makeup = data_obj(teacher.post(f"/exam-sessions/{session1}/makeup", {"studentId": 4, "reason": "缺考补考"})) or {}
        makeup_id = int(makeup.get("id") or 0)
        db_makeup = sql_rows(
            f"SELECT JSON_OBJECT('startTime',start_time,'attempt',attempt_number,'isMakeup',is_makeup,'of',makeup_of_session_id,'order',question_order,'classId',teaching_class_id) AS j "
            f"FROM exam_sessions WHERE id={makeup_id}",
            mysql,
        )
        db_row = db_makeup[0] if db_makeup else {}
        _step(
            steps,
            "create-makeup",
            makeup_id > 0
            and makeup.get("start_time") is not None
            and db_row.get("startTime") is not None
            and int(makeup.get("attempt_number") or 0) == 3
            and bool(makeup.get("is_makeup"))
            and int(makeup.get("makeup_of_session_id") or 0) == session1
            and db_row.get("order") == ["101", "102"]
            and makeup.get("teaching_class_id") is not None,
            {"api": makeup, "db": db_row},
        )

        # 5) 聚合 BEST/LAST
        best = data_obj(teacher.get(f"/exam-papers/{paper_id}/aggregate/student/4")) or {}
        sql_exec(f"UPDATE exam_papers SET makeup_aggregate='LAST' WHERE id={paper_id};", mysql)
        last = data_obj(teacher.get(f"/exam-papers/{paper_id}/aggregate/student/4")) or {}
        empty = data_obj(teacher.get(f"/exam-papers/{paper_id}/aggregate/student/5")) or {}
        _step(
            steps,
            "aggregate-best-last",
            best.get("rule") == "BEST" and float(best.get("score")) == 90.0 and int(best.get("sessionCount") or 0) == 2
            and last.get("rule") == "LAST" and float(last.get("score")) == 70.0
            and empty.get("score") is None and int(empty.get("sessionCount") or 0) == 0,
            {"best": best, "last": last, "empty": empty},
        )

        # 6) 入场截止：超时 403 / 未超时 200（阳性对照）
        sql_exec(
            f"""
INSERT INTO exam_papers(title,course_id,creator_id,status,total_score,duration,question_count,max_attempts,visibility,entry_deadline_minutes,makeup_aggregate,is_active,start_time,end_time,created_at,updated_at)
VALUES('L1-03 入场截止超时卷',{cid},2,'PUBLISHED',100,60,0,2,'COURSE',30,'BEST',1,DATE_SUB(NOW(), INTERVAL 2 HOUR),DATE_ADD(NOW(), INTERVAL 2 HOUR),NOW(),NOW()),
      ('L1-03 入场截止正常卷',{cid},2,'PUBLISHED',100,60,0,2,'COURSE',180,'BEST',1,DATE_SUB(NOW(), INTERVAL 1 HOUR),DATE_ADD(NOW(), INTERVAL 2 HOUR),NOW(),NOW());
""",
            mysql,
        )
        expired_paper = int(scalar(f"SELECT id FROM exam_papers WHERE course_id={cid} AND title='L1-03 入场截止超时卷'", mysql))
        open_paper = int(scalar(f"SELECT id FROM exam_papers WHERE course_id={cid} AND title='L1-03 入场截止正常卷'", mysql))
        try:
            student.post("/exam-sessions/start", {"examPaperId": expired_paper})
            _step(steps, "entry-deadline-rejected", False, "超过入场截止时间仍开考成功")
        except ApiError as exc:
            _step(
                steps,
                "entry-deadline-rejected",
                exc.status == 403 and "入场截止" in str(exc),
                {"status": exc.status, "message": str(exc)},
            )
        started = data_obj(student.post("/exam-sessions/start", {"examPaperId": open_paper})) or {}
        started_time = started.get("startTime") or started.get("start_time")
        _step(
            steps,
            "entry-deadline-allows-open",
            started.get("id") is not None and started.get("status") == "STARTED" and started_time is not None,
            {"id": started.get("id"), "status": started.get("status"), "startTime": started_time, "keys": sorted(started.keys())},
        )
        # student2 同上但用未超时卷开考，保证不同学生不撞唯一键；并复核超时卷对学生5也拒绝
        try:
            student2.post("/exam-sessions/start", {"examPaperId": expired_paper})
            _step(steps, "entry-deadline-student2-rejected", False, "学生2超过入场截止仍成功")
        except ApiError as exc:
            _step(steps, "entry-deadline-student2-rejected", exc.status == 403, {"status": exc.status})

        result["ok"] = all(s["ok"] for s in steps)
    except Exception as exc:  # noqa: BLE001
        result["error"] = f"{type(exc).__name__}: {exc}"
    finally:
        if course is not None:
            cleanup = cleanup_temp_course(admin=admin, teacher=teacher, course=course, mysql=mysql)
            result["cleanup"] = cleanup
            if not cleanup["clean"]:
                result["ok"] = False
                result["error"] = (result.get("error") or "") + " 清理后仍有残留"
    write_report(args.report, result)
    print(json.dumps(result, ensure_ascii=False, indent=2, default=str))
    return 0 if result["ok"] else 1


if __name__ == "__main__":
    raise SystemExit(main())