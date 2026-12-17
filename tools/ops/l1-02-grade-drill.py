# -*- coding: utf-8 -*-
"""L1-02 成绩公示/冻结/xlsx/申诉 真栈专项演练（真实 MySQL + API 8080）。

覆盖真实 SQL 链路（FakeJdbc 单测之外）：
1. 未配置成绩方案 → 400；未公示前学生读快照 → 400「成绩尚未公示」；
2. 发布：按成绩方案权重生成快照（40% 作业 90 + 60% 考试 80 = 84，而非原始分求和 170），
   写入 teaching_class_id、freeze_at；学生读自己的快照 total=84；
3. 冻结/解冻：grade_policies.publish_status FROZEN↔PUBLISHED，操作日志落库；
4. xlsx：按教学班过滤行数与总评口径正确（ZIP 校验 + sheet 行数）；
5. 申诉：学生提交 → 教师列表可见 → 教师 ACCEPTED 处理落库；
6. 学生调用发布接口 403（角色门禁）。

全部写操作落在一次性临时课程；结束彻底清理并复核零残留。
"""
from __future__ import annotations

import argparse
import io
import json
import zipfile
from decimal import Decimal
from pathlib import Path
from typing import Any

from l1_drill_common import (  # noqa: E402
    ROOT,
    cli,
    cleanup_temp_course,
    create_temp_course,
    mysql_config,
    raw_get,
    scalar,
    sql_exec,
    sql_rows,
    write_report,
)
from tools.ops.batch_ops.common import ApiError, data_list, data_obj  # noqa: E402

DEFAULT_REPORT = ROOT / "logs" / "l1-02-grade-drill.json"


def _step(steps: list[dict[str, Any]], name: str, ok: bool, detail: Any) -> bool:
    steps.append({"name": name, "ok": bool(ok), "detail": detail})
    return bool(ok)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="L1-02 成绩公示/冻结/xlsx/申诉 真栈演练")
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT)
    args = parser.parse_args(argv)
    mysql = mysql_config()
    teacher, admin, student, _student2 = cli()
    steps: list[dict[str, Any]] = []
    course: dict[str, Any] | None = None
    result: dict[str, Any] = {"ok": False, "steps": steps, "cleanup": None}
    try:
        course = create_temp_course(teacher, admin, "L102")
        cid = int(course["courseId"])
        # 夹具：1 教学班 + 2 名学生（4=student / 5=student2）+ 默认权重方案 + 维度分
        sql_exec(
            f"""
INSERT INTO teaching_classes(course_id,name,code,lead_teacher_id,status,created_by,created_at,updated_at)
VALUES({cid},'L1-02 班A','L102A',2,'ACTIVE',2,NOW(),NOW());
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 4,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1;
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 5,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1;
INSERT INTO grade_policies(course_id,name,components,creator_id,is_default,created_at,updated_at,publish_status)
VALUES({cid},'L1-02 总评','[{{"key":"homework","name":"作业","weight":40}},{{"key":"exam","name":"期末考试","weight":60}}]',2,1,NOW(),NOW(),'DRAFT');
INSERT INTO grade_items(policy_id,student_id,component_key,score,created_at,updated_at,teaching_class_id)
SELECT id,4,'homework',90,NOW(),NOW(),(SELECT id FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1) FROM grade_policies WHERE course_id={cid};
INSERT INTO grade_items(policy_id,student_id,component_key,score,created_at,updated_at,teaching_class_id)
SELECT id,4,'exam',80,NOW(),NOW(),(SELECT id FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1) FROM grade_policies WHERE course_id={cid};
INSERT INTO grade_items(policy_id,student_id,component_key,score,created_at,updated_at,teaching_class_id)
SELECT id,5,'homework',70,NOW(),NOW(),(SELECT id FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1) FROM grade_policies WHERE course_id={cid};
INSERT INTO grade_items(policy_id,student_id,component_key,score,created_at,updated_at,teaching_class_id)
SELECT id,5,'exam',60,NOW(),NOW(),(SELECT id FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1) FROM grade_policies WHERE course_id={cid};
""",
            mysql,
        )
        tc_id = int(scalar(f"SELECT id FROM teaching_classes WHERE course_id={cid} ORDER BY id LIMIT 1", mysql))
        policy_id = int(scalar(f"SELECT id FROM grade_policies WHERE course_id={cid} ORDER BY id LIMIT 1", mysql))
        result["courseId"] = cid
        result["teachingClassId"] = tc_id
        result["policyId"] = policy_id

        # 1) 未公示前学生读快照应拒绝
        try:
            student.get(f"/grade/final/me/{cid}/snapshot")
            _step(steps, "my-snapshot-before-publish", False, "未公示却返回成功")
        except ApiError as exc:
            _step(steps, "my-snapshot-before-publish", exc.status in (400, 404), {"status": exc.status, "message": str(exc)})

        # 2) 学生不能发布成绩
        try:
            student.post(f"/grade/publish/course/{cid}", {"freezeDays": 3})
            _step(steps, "student-publish-forbidden", False, "学生发布未被拒绝")
        except ApiError as exc:
            _step(steps, "student-publish-forbidden", exc.status == 403, {"status": exc.status})

        # 3) 发布成绩（freezeDays=3）
        publish = data_obj(teacher.post(f"/grade/publish/course/{cid}", {"freezeDays": 3})) or {}
        snap_ok = (
            publish.get("status") == "PUBLISHED"
            and int(publish.get("snapshotCount") or 0) == 2
            and publish.get("freezeAt") is not None
        )
        _step(steps, "publish", snap_ok, publish)
        db_snaps = sql_rows(
            f"SELECT JSON_OBJECT('studentId',student_id,'total',total,'teachingClassId',teaching_class_id,'components',components) AS j "
            f"FROM grade_final_snapshots WHERE course_id={cid} ORDER BY student_id",
            mysql,
        )
        totals = {int(r["studentId"]): float(Decimal(str(r["total"]))) for r in db_snaps}
        classes = {int(r["studentId"]): int(r["teachingClassId"]) for r in db_snaps}
        comps_ok = True
        for r in db_snaps:
            raw = r["components"]
            comps = raw if isinstance(raw, list) else json.loads(raw)
            keys = {c.get("key") for c in comps}
            if keys != {"homework", "exam"} or not any(c.get("name") == "作业" for c in comps):
                comps_ok = False
        _step(
            steps,
            "snapshot-weighted-total",
            totals == {4: 84.0, 5: 64.0} and classes == {4: tc_id, 5: tc_id} and comps_ok,
            db_snaps,
        )

        # 4) 学生读快照：total=84 + frozen 字段
        mine = data_obj(student.get(f"/grade/final/me/{cid}/snapshot")) or {}
        _step(
            steps,
            "my-snapshot-after-publish",
            abs(float(Decimal(str(mine.get("total")))) - 84.0) < 0.001 and mine.get("frozen") == "PUBLISHED",
            mine,
        )

        # 5) 教师查快照列表
        snaps = data_list(teacher.get(f"/grade/snapshots/course/{cid}/student/4")) or []
        _step(steps, "teacher-snapshots", len(snaps) == 1 and abs(float(Decimal(str(snaps[0]["total"]))) - 84.0) < 0.001, snaps)

        # 6) 冻结 / 解冻
        frozen = data_obj(teacher.post(f"/grade/freeze/course/{cid}", {"freeze": True})) or {}
        frozen_state = data_obj(student.get(f"/grade/final/me/{cid}/snapshot")) or {}
        logs_freeze = int(scalar(
            f"SELECT COUNT(*) FROM operation_logs WHERE module='GRADE' AND action='GRADE_FREEZE' AND target_id={policy_id}",
            mysql,
        ) or 0)
        _step(
            steps,
            "freeze",
            frozen.get("status") == "FROZEN" and frozen_state.get("frozen") == "FROZEN" and logs_freeze >= 1,
            {"freeze": frozen, "mySnapshotFrozen": frozen_state.get("frozen"), "logs": logs_freeze},
        )
        unfrozen = data_obj(teacher.post(f"/grade/freeze/course/{cid}", {"freeze": False})) or {}
        logs_unfreeze = int(scalar(
            f"SELECT COUNT(*) FROM operation_logs WHERE module='GRADE' AND action='GRADE_UNFREEZE' AND target_id={policy_id}",
            mysql,
        ) or 0)
        _step(steps, "unfreeze", unfrozen.get("status") == "PUBLISHED" and logs_unfreeze >= 1, {"unfreeze": unfrozen, "logs": logs_unfreeze})

        # 7) xlsx 导出：全量 3 行（表头 + 2 学生），按班过滤仍为 2 行（1 班包含 2 人）；再建第二个空班验证过滤为 1 行（仅表头）
        sql_exec(
            f"INSERT INTO teaching_classes(course_id,name,code,lead_teacher_id,status,created_by,created_at,updated_at) "
            f"VALUES({cid},'L1-02 空班','L102B',2,'ACTIVE',2,NOW(),NOW());",
            mysql,
        )
        empty_tc = int(scalar(f"SELECT id FROM teaching_classes WHERE course_id={cid} AND name='L1-02 空班' LIMIT 1", mysql))

        def sheet_rows(client: Any, params: dict[str, Any]) -> tuple[int, int, str, bytes]:
            status, headers, body = raw_get(client, f"/grade/report/course/{cid}/xlsx", params)
            rows = 0
            shared = ""
            if status == 200:
                with zipfile.ZipFile(io.BytesIO(body)) as zf:
                    sheet = zf.read("xl/worksheets/sheet1.xml").decode("utf-8", "replace")
                    rows = sheet.count("<row ")
                    if "xl/sharedStrings.xml" in zf.namelist():
                        shared = zf.read("xl/sharedStrings.xml").decode("utf-8", "replace")
            return status, rows, shared, body

        status_all, rows_all, shared_all, body_all = sheet_rows(teacher, {})
        status_cls, rows_cls, shared_cls, body_cls = sheet_rows(teacher, {"teachingClassId": tc_id})
        status_empty, rows_empty, _shared_empty, _body_empty = sheet_rows(teacher, {"teachingClassId": empty_tc})
        xlsx_ok = (
            status_all == 200
            and status_cls == 200
            and status_empty == 200
            and body_all[:2] == b"PK"
            and body_cls[:2] == b"PK"
            and rows_all == 3
            and rows_cls == 3
            and rows_empty == 1
            and ("84" in shared_cls or "84" in body_cls.decode("utf-8", "replace"))
        )
        _step(
            steps,
            "xlsx-export",
            xlsx_ok,
            {"all": [status_all, rows_all], "class": [status_cls, rows_cls], "emptyClass": [status_empty, rows_empty]},
        )

        # 8) 申诉：学生提交 → 教师可见 → 教师处理 ACCEPTED
        appeal_body = {"reason": "作业分数有误", "component": "homework"}
        created_appeal = data_obj(student.post(f"/grade/appeals/course/{cid}", appeal_body)) or {}
        appeal_id = int(created_appeal.get("id") or 0)
        teacher_appeals = data_list(teacher.get(f"/grade/appeals/course/{cid}")) or []
        handled = data_obj(
            teacher.patch(f"/grade/appeals/{appeal_id}", {"status": "ACCEPTED", "result": "复核通过"})
        ) or {}
        _step(
            steps,
            "appeal-flow",
            appeal_id > 0
            and any(int(a.get("id") or 0) == appeal_id for a in teacher_appeals)
            and handled.get("status") == "ACCEPTED"
            and handled.get("handled_at") is not None
            and handled.get("result") == "复核通过",
            {"appealId": appeal_id, "listed": len(teacher_appeals), "handled": handled},
        )

        # 9) 空方案课程发布 → 400
        empty_course = create_temp_course(teacher, admin, "L102N")
        try:
            try:
                teacher.post(f"/grade/publish/course/{empty_course['courseId']}", {})
                _step(steps, "publish-without-policy", False, "无方案却成功")
            except ApiError as exc:
                _step(steps, "publish-without-policy", exc.status == 400, {"status": exc.status, "message": str(exc)})
        finally:
            empty_clean = cleanup_temp_course(admin=admin, teacher=teacher, course=empty_course, mysql=mysql)
            _step(steps, "cleanup-no-policy-course", empty_clean["clean"], empty_clean)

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