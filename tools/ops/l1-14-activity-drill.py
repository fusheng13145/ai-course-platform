# -*- coding: utf-8 -*-
"""L1-14 课堂活动按班统计 + 变更通知 真栈专项演练（真实 MySQL + API 8080）。

覆盖：
1. 签到/投票/抢答/测验按 teaching_class_id 归属；/interaction/course/{id}/stats/by-class
   返回每班 enrolled / signIns / signInPresent（SIGNED+LATE）/ votes / rushes / quizzes；
2. 修改教学班：写库生效，且校验教学班必须属于本课程（跨课程/不存在 400）；
3. 仅改时间或状态、不传 teachingClassId 时保留原教学班（不清空），通知只发给该班在读学生
   （不误发其他班），通知落 notifications（related_type=CLASSROOM_ACTIVITY_CHANGED）；
4. 抢答无 started_at 列，改 startedAt/closedAt/status 不报 SQL 错；
5. 学生调用统计 403；活动不存在 400。
临时课程夹具，结束彻底清理并复核零残留。
"""
from __future__ import annotations

import argparse
import json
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
from tools.ops.batch_ops.common import ApiError, data_obj  # noqa: E402

DEFAULT_REPORT = ROOT / "logs" / "l1-14-activity-drill.json"


def _step(steps: list[dict[str, Any]], name: str, ok: bool, detail: Any) -> None:
    steps.append({"name": name, "ok": bool(ok), "detail": detail})


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="L1-14 课堂活动按班统计与变更通知 真栈演练")
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT)
    args = parser.parse_args(argv)
    mysql = mysql_config()
    teacher, admin, student, _student2 = cli()
    steps: list[dict[str, Any]] = []
    course: dict[str, Any] | None = None
    result: dict[str, Any] = {"ok": False, "steps": steps, "cleanup": None}
    try:
        course = create_temp_course(teacher, admin, "L114")
        cid = int(course["courseId"])
        sql_exec(
            f"""
INSERT INTO teaching_classes(course_id,name,code,lead_teacher_id,status,created_by,created_at,updated_at)
VALUES({cid},'L1-14 班A','L114A',2,'ACTIVE',2,NOW(),NOW()),
      ({cid},'L1-14 班B','L114B',2,'ACTIVE',2,NOW(),NOW());
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 4,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} AND code='L114A';
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 5,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} AND code='L114B';
INSERT INTO sign_ins(course_id,title,type,status,creator_id,started_at,closed_at,created_at,updated_at,teaching_class_id)
SELECT {cid},'L1-14 签到','GESTURE','OPEN',2,NOW(),NULL,NOW(),NOW(),id FROM teaching_classes WHERE course_id={cid} AND code='L114A';
INSERT INTO sign_in_records(sign_in_id,student_id,status,sign_time,created_at,updated_at)
SELECT s.id,4,'SIGNED',NOW(),NOW(),NOW() FROM sign_ins s JOIN teaching_classes c ON c.id=s.teaching_class_id WHERE s.course_id={cid} AND c.code='L114A';
INSERT INTO sign_in_records(sign_in_id,student_id,status,sign_time,created_at,updated_at)
SELECT s.id,5,'LATE',NOW(),NOW(),NOW() FROM sign_ins s JOIN teaching_classes c ON c.id=s.teaching_class_id WHERE s.course_id={cid} AND c.code='L114A';
INSERT INTO votes(course_id,title,vote_mode,options,status,creator_id,started_at,created_at,updated_at,teaching_class_id)
SELECT {cid},'L1-14 投票','SINGLE','["A","B"]','OPEN',2,NOW(),NOW(),NOW(),id FROM teaching_classes WHERE course_id={cid} AND code='L114A';
INSERT INTO vote_records(vote_id,student_id,choice,created_at,updated_at)
SELECT v.id,4,'A',NOW(),NOW() FROM votes v WHERE v.course_id={cid} AND v.title='L1-14 投票';
INSERT INTO classroom_rush_activities(course_id,creator_id,question,status,created_at,closed_at,teaching_class_id)
SELECT {cid},2,'L1-14 抢答','OPEN',NOW(),NULL,id FROM teaching_classes WHERE course_id={cid} AND code='L114A';
INSERT INTO classroom_quiz_activities(course_id,teacher_id,title,question_ids,time_limit_seconds,status,started_at,created_at,teaching_class_id)
SELECT {cid},2,'L1-14 随堂测','[1]',300,'OPEN',NOW(),NOW(),id FROM teaching_classes WHERE course_id={cid} AND code='L114B';
""",
            mysql,
        )
        class_a = int(scalar(f"SELECT id FROM teaching_classes WHERE course_id={cid} AND code='L114A'", mysql))
        class_b = int(scalar(f"SELECT id FROM teaching_classes WHERE course_id={cid} AND code='L114B'", mysql))
        signin_id = int(scalar(f"SELECT id FROM sign_ins WHERE course_id={cid} AND title='L1-14 签到'", mysql))
        vote_id = int(scalar(f"SELECT id FROM votes WHERE course_id={cid} AND title='L1-14 投票'", mysql))
        rush_id = int(scalar(f"SELECT id FROM classroom_rush_activities WHERE course_id={cid} AND question='L1-14 抢答'", mysql))
        result.update({"courseId": cid, "classA": class_a, "classB": class_b, "signinId": signin_id})

        # 1) 按班统计
        stats = data_obj(teacher.get(f"/interaction/course/{cid}/stats/by-class")) or {}
        classes = {int(c["teachingClassId"]): c for c in (stats.get("classes") or [])}
        a, b = classes.get(class_a) or {}, classes.get(class_b) or {}
        _step(
            steps,
            "stats-by-class",
            a.get("enrolled") == 1 and a.get("signIns") == 2 and a.get("signInPresent") == 2
            and a.get("votes") == 1 and a.get("rushes") == 1 and a.get("quizzes") == 0
            and b.get("enrolled") == 1 and b.get("signIns") == 0 and b.get("votes") == 0
            and b.get("rushes") == 0 and b.get("quizzes") == 1,
            {"A": a, "B": b},
        )

        # 2) 学生无权看统计；校验跨课程教学班
        try:
            student.get(f"/interaction/course/{cid}/stats/by-class")
            _step(steps, "student-stats-forbidden", False, "学生可看按班统计")
        except ApiError as exc:
            _step(steps, "student-stats-forbidden", exc.status == 403, {"status": exc.status})
        try:
            teacher.patch(f"/interaction/signin/{signin_id}/class", {"teachingClassId": 999999999})
            _step(steps, "class-must-belong-course", False, "跨课程教学班未被拒绝")
        except ApiError as exc:
            _step(steps, "class-must-belong-course", exc.status == 400, {"status": exc.status})
        try:
            teacher.patch(f"/interaction/signin/999999999/class", {"teachingClassId": class_a})
            _step(steps, "activity-missing-400", False, "不存在活动未被拒绝")
        except ApiError as exc:
            _step(steps, "activity-missing-400", exc.status == 400, {"status": exc.status})

        # 3) 仅改状态不传 teachingClassId：保留原班（A）并只通知 A 班学生（student 4）
        sql_exec(f"DELETE FROM notifications WHERE related_id={cid};", mysql)
        upd = data_obj(teacher.patch(
            f"/interaction/vote/{vote_id}/class",
            {"status": "CLOSED", "closedAt": "2026-12-20T10:00:00"},
        )) or {}
        notif_vote = sql_rows(
            f"SELECT JSON_OBJECT('userId',user_id,'type',related_type,'url',action_url) AS j FROM notifications WHERE related_id={cid}",
            mysql,
        )
        _step(
            steps,
            "change-preserves-class-and-notifies-class",
            str(upd.get("status")) == "CLOSED"
            and int(upd.get("teaching_class_id") or 0) == class_a
            and len(notif_vote) == 1 and int(notif_vote[0].get("userId") or 0) == 4
            and notif_vote[0].get("type") == "CLASSROOM_ACTIVITY_CHANGED"
            and f"/student/courses/{cid}/classroom" == notif_vote[0].get("url"),
            {"updated": {"status": upd.get("status"), "classId": upd.get("teaching_class_id")}, "notifications": notif_vote},
        )

        # 4) 改教学班到 B：生效且不误发通知；再仅改状态应通知 B 班（student 5）
        sql_exec(f"DELETE FROM notifications WHERE related_id={cid};", mysql)
        moved = data_obj(teacher.patch(f"/interaction/signin/{signin_id}/class", {"teachingClassId": class_b})) or {}
        n0 = int(scalar(f"SELECT COUNT(*) FROM notifications WHERE related_id={cid}", mysql))
        closed = data_obj(teacher.patch(
            f"/interaction/signin/{signin_id}/class",
            {"status": "CLOSED", "closedAt": "2026-12-20T11:00:00"},
        )) or {}
        notif_b = sql_rows(
            f"SELECT JSON_OBJECT('userId',user_id,'type',related_type) AS j FROM notifications WHERE related_id={cid}",
            mysql,
        )
        _step(
            steps,
            "move-class-then-notify-only-new-class",
            int(moved.get("teaching_class_id") or 0) == class_b and n0 == 0
            and int(closed.get("teaching_class_id") or 0) == class_b
            and len(notif_b) == 1 and int(notif_b[0].get("userId") or 0) == 5,
            {"movedClass": moved.get("teaching_class_id"), "afterClose": closed.get("teaching_class_id"),
             "notifsAfterMove": n0, "notifsAfterClose": notif_b},
        )

        # 5) 抢答更新（无 started_at 列）不报错且保留原班
        rush_upd = data_obj(teacher.patch(
            f"/interaction/rush/{rush_id}/class",
            {"status": "CLOSED", "startedAt": "2026-12-20T09:00:00", "closedAt": "2026-12-20T09:05:00"},
        )) or {}
        _step(
            steps,
            "rush-update-without-started-column",
            str(rush_upd.get("status")) == "CLOSED" and int(rush_upd.get("teaching_class_id") or 0) == class_a,
            {"status": rush_upd.get("status"), "classId": rush_upd.get("teaching_class_id")},
        )

        # 6) 签到移班后按班统计随之变化
        stats2 = data_obj(teacher.get(f"/interaction/course/{cid}/stats/by-class")) or {}
        classes2 = {int(c["teachingClassId"]): c for c in (stats2.get("classes") or [])}
        a2, b2 = classes2.get(class_a) or {}, classes2.get(class_b) or {}
        _step(
            steps,
            "stats-follow-class-move",
            a2.get("signIns") == 0 and a2.get("signInPresent") == 0
            and b2.get("signIns") == 2 and b2.get("signInPresent") == 2,
            {"A": a2, "B": b2},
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


if __name__ == "__main__":
    raise SystemExit(main())