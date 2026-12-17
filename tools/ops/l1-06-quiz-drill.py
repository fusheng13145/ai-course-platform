# -*- coding: utf-8 -*-
"""L1-06 章节测验会话化 + 学情 + 确定性乱序 真栈专项演练（真实 MySQL + API 8080）。

覆盖：
1. start 创建 IN_PROGRESS 会话，返回 questions 与确定性 question_order；
2. 刷新/重复 start 续答同一会话，不重置 deadline，且仍返回 questions（不再缺题）；
3. 非本人读取/提交 403；不存在会话 404（不再 500）；不存在测验 404；未发布 400；
4. 提交判分：分数/逐题结果落库并写 chapter_quiz_attempts；重复提交幂等不重复统计；
5. quiz-stats：参与数、均分、分数分布桶、逐题正确率、未提交名单（在读−已提交）；
   学生调用 403；未提交名单与在读名单一致；
6. 截止 +60s 后拒收：返回 400「测验已超时，拒收提交」，且 TIMEOUT 状态持久化（不回滚）。

临时课程夹具，结束彻底清理并复核零残留。
"""
from __future__ import annotations

import argparse
import json
import time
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

DEFAULT_REPORT = ROOT / "logs" / "l1-06-quiz-drill.json"


def _step(steps: list[dict[str, Any]], name: str, ok: bool, detail: Any) -> None:
    steps.append({"name": name, "ok": bool(ok), "detail": detail})


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="L1-06 章节测验会话化真栈演练")
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT)
    args = parser.parse_args(argv)
    mysql = mysql_config()
    teacher, admin, student, student2 = cli()
    steps: list[dict[str, Any]] = []
    course: dict[str, Any] | None = None
    result: dict[str, Any] = {"ok": False, "steps": steps, "cleanup": None}
    try:
        course = create_temp_course(teacher, admin, "L106")
        cid = int(course["courseId"])
        sql_exec(
            f"""
INSERT INTO course_chapters(course_id,parent_id,title,order_index,is_published,created_at,updated_at)
VALUES({cid},NULL,'L1-06 章节',1,1,NOW(),NOW());
INSERT INTO teaching_classes(course_id,name,code,lead_teacher_id,status,created_by,created_at,updated_at)
VALUES({cid},'L1-06 班','L106-C1',2,'ACTIVE',2,NOW(),NOW());
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 4,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1;
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 5,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1;
INSERT INTO questions(type,content,options,correct_answers,difficulty,score,course_id,created_by,is_active,created_at,updated_at)
VALUES('SINGLE','L106 题1','["A","B","C"]','"A"','EASY',2,{cid},2,1,NOW(),NOW()),
      ('SINGLE','L106 题2','["A","B","C"]','"B"','EASY',3,{cid},2,1,NOW(),NOW()),
      ('SINGLE','L106 题3','["A","B","C"]','"C"','EASY',5,{cid},2,1,NOW(),NOW());
INSERT INTO chapter_items(chapter_id,course_id,item_type,title,question_ids,time_limit,is_task_point,order_index,is_published,created_by,created_at,updated_at)
SELECT c.id,{cid},'QUIZ','L1-06 测验',JSON_ARRAY(q1.id,q2.id,q3.id),600,1,1,1,2,NOW(),NOW()
FROM course_chapters c,
     (SELECT id FROM questions WHERE course_id={cid} AND content='L106 题1' LIMIT 1) q1,
     (SELECT id FROM questions WHERE course_id={cid} AND content='L106 题2' LIMIT 1) q2,
     (SELECT id FROM questions WHERE course_id={cid} AND content='L106 题3' LIMIT 1) q3
WHERE c.course_id={cid} LIMIT 1;
INSERT INTO chapter_items(chapter_id,course_id,item_type,title,question_ids,time_limit,is_published,created_by,created_at,updated_at)
SELECT id,{cid},'QUIZ','L1-06 未发布',JSON_ARRAY(1),600,0,2,NOW(),NOW() FROM course_chapters WHERE course_id={cid} LIMIT 1;
""",
            mysql,
        )
        item_id = int(scalar(f"SELECT id FROM chapter_items WHERE course_id={cid} AND title='L1-06 测验'", mysql))
        draft_id = int(scalar(f"SELECT id FROM chapter_items WHERE course_id={cid} AND title='L1-06 未发布'", mysql))
        qids = [int(r["v"]) for r in sql_rows(
            f"SELECT JSON_OBJECT('v',id) AS j FROM questions WHERE course_id={cid} AND content LIKE 'L106 题%' ORDER BY id",
            mysql,
        )]
        result.update({"courseId": cid, "itemId": item_id, "questionIds": qids})

        # 1) 开始会话
        s1 = data_obj(student.post(f"/chapter-items/{item_id}/quiz-sessions/start", {})) or {}
        sid1 = int(s1.get("id") or 0)
        qs1 = s1.get("questions") or []
        ready1 = int(s1.get("remainingSeconds") or 0)
        order1 = s1.get("question_order")
        _step(
            steps,
            "start-session",
            sid1 > 0 and s1.get("status") == "IN_PROGRESS" and len(qs1) == 3
            and sorted(int(q["id"]) for q in qs1) == qds_ok(qids)
            and ready1 > 0 and order1,
            {"id": sid1, "status": s1.get("status"), "questions": len(qs1), "remaining": ready1},
        )

        # 2) 刷新/重复开始 → 续答同一会话，仍带题目
        time.sleep(1.1)
        s2 = data_obj(student.post(f"/chapter-items/{item_id}/quiz-sessions/start", {})) or {}
        order2 = data_obj(student.get(f"/chapter-quiz-sessions/{sid1}")) or {}
        _step(
            steps,
            "resume-same-session",
            int(s2.get("id") or 0) == sid1
            and s2.get("status") == "IN_PROGRESS"
            and len(s2.get("questions") or []) == 3
            and s2.get("question_order") == order1
            and int(s2.get("remainingSeconds") or 0) < ready1
            and int(scalar(f"SELECT COUNT(*) FROM chapter_quiz_sessions WHERE item_id={item_id} AND student_id=4", mysql)) == 1
            and order2.get("id") == sid1 and len(order2.get("questions") or []) == 3,
            {"resumeId": s2.get("id"), "remaining": s2.get("remainingSeconds"), "orderSame": s2.get("question_order") == order1},
        )

        # 3) 权限与不存在资源
        try:
            student2.get(f"/chapter-quiz-sessions/{sid1}")
            _step(steps, "other-student-read-forbidden", False, "他人可读会话")
        except ApiError as exc:
            _step(steps, "other-student-read-forbidden", exc.status == 403, {"status": exc.status})
        try:
            student2.post(f"/chapter-quiz-sessions/{sid1}/submit", {"answers": {}})
            _step(steps, "other-student-submit-forbidden", False, "他人可提交会话")
        except ApiError as exc:
            _step(steps, "other-student-submit-forbidden", exc.status == 403, {"status": exc.status})
        try:
            student.get("/chapter-quiz-sessions/999999999")
            _step(steps, "missing-session-404", False, "不存在会话未 404")
        except ApiError as exc:
            _step(steps, "missing-session-404", exc.status == 404, {"status": exc.status})
        try:
            student.post("/chapter-items/999999999/quiz-sessions/start", {})
            _step(steps, "missing-item-404", False, "不存在测验未 404")
        except ApiError as exc:
            _step(steps, "missing-item-404", exc.status == 404, {"status": exc.status})
        try:
            student.post(f"/chapter-items/{draft_id}/quiz-sessions/start", {})
            _step(steps, "draft-item-400", False, "未发布测验可开始")
        except ApiError as exc:
            _step(steps, "draft-item-400", exc.status == 400, {"status": exc.status})

        # 4) 提交判分（qids 顺序：2 + 3 + 5，答对前两题=5 分）
        answers = {str(qids[0]): "A", str(qids[1]): "B", str(qids[2]): "X"}
        submitted = data_obj(student.post(f"/chapter-quiz-sessions/{sid1}/submit", {"answers": answers})) or {}
        detail = data_obj(student.get(f"/chapter-quiz-sessions/{sid1}")) or {}
        attempts = int(scalar(f"SELECT COUNT(*) FROM chapter_quiz_attempts WHERE item_id={item_id} AND student_id=4", mysql))
        _step(
            steps,
            "submit-score",
            submitted.get("status") == "SUBMITTED"
            and float(submitted.get("total_score")) == 5.0
            and float(submitted.get("full_score")) == 10.0
            and int(submitted.get("correct_count") or 0) == 2
            and attempts == 1
            and detail.get("status") == "SUBMITTED",
            {"submitted": {k: submitted.get(k) for k in ("status", "total_score", "full_score", "correct_count")}, "attempts": attempts},
        )
        again = data_obj(student.post(f"/chapter-quiz-sessions/{sid1}/submit", {"answers": answers})) or {}
        _step(
            steps,
            "submit-idempotent",
            again.get("status") == "SUBMITTED"
            and int(scalar(f"SELECT COUNT(*) FROM chapter_quiz_attempts WHERE item_id={item_id} AND student_id=4", mysql)) == 1,
            {"status": again.get("status")},
        )

        # 5) 学情统计
        stats = data_obj(teacher.get(f"/chapter-items/{item_id}/quiz-stats")) or {}
        dist = {b.get("label"): int(b.get("count") or 0) for b in (stats.get("distribution") or [])}
        qstat = {int(q["questionId"]): q for q in (stats.get("questions") or [])}
        missing_ids = sorted(int(x.get("student_id")) for x in (stats.get("unsubmitted") or []))
        _step(
            steps,
            "quiz-stats",
            int(stats.get("submittedCount") or 0) == 1
            and float(stats.get("averageScore")) == 5.0
            and int(stats.get("enrolledCount") or 0) == 2
            and dist == {"0-59": 1, "60-69": 0, "70-79": 0, "80-89": 0, "90-100": 0}
            and qstat[qids[0]].get("correctRate") == 1.0
            and qstat[qids[1]].get("correctRate") == 1.0
            and qstat[qids[2]].get("correctRate") == 0.0
            and missing_ids == [5],
            {"stats": stats},
        )
        try:
            student.get(f"/chapter-items/{item_id}/quiz-stats")
            _step(steps, "student-stats-forbidden", False, "学生可看学情")
        except ApiError as exc:
            _step(steps, "student-stats-forbidden", exc.status == 403, {"status": exc.status})

        # 6) 截止 +60s 拒收且 TIMEOUT 持久化
        sql_exec(
            f"INSERT INTO chapter_quiz_sessions(item_id,course_id,student_id,attempt_no,started_at,deadline_at,status,question_order,option_orders,question_count) "
            f"VALUES({item_id},{cid},5,1,DATE_SUB(NOW(),INTERVAL 5 MINUTE),DATE_SUB(NOW(),INTERVAL 61 SECOND),'IN_PROGRESS',JSON_ARRAY({qids[0]}),JSON_OBJECT(),1);",
            mysql,
        )
        exp_id = int(scalar(f"SELECT id FROM chapter_quiz_sessions WHERE item_id={item_id} AND student_id=5 ORDER BY id DESC LIMIT 1", mysql))
        try:
            student2.post(f"/chapter-quiz-sessions/{exp_id}/submit", {"answers": {str(qids[0]): "A"}})
            _step(steps, "timeout-rejected", False, "超时仍收卷")
        except ApiError as exc:
            status_db = str(scalar(f"SELECT status FROM chapter_quiz_sessions WHERE id={exp_id}", mysql))
            _step(
                steps,
                "timeout-rejected",
                exc.status == 400 and "超时" in str(exc) and status_db == "TIMEOUT"
                and int(scalar(f"SELECT COUNT(*) FROM chapter_quiz_attempts WHERE item_id={item_id} AND student_id=5", mysql)) == 0,
                {"status": exc.status, "message": str(exc), "dbStatus": status_db},
            )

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


def qds_ok(qids: list[int]) -> list[int]:
    return sorted(qids)


if __name__ == "__main__":
    raise SystemExit(main())