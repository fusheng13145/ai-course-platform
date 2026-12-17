# -*- coding: utf-8 -*-
"""L1-15 成绩按教学班维度 + 换班重算 真栈专项演练（真实 MySQL + API 8080）。

覆盖：
1. 加权口径按教学班汇总：classReport 返回总评 84 / 64（而非各维度原始分求和 170/130）；
2. xlsx 导出按教学班过滤：A 班仅 student4、B 班仅 student5，分数与加权总评一致；
3. 发布快照写入 teaching_class_id（4→A，5→B），学生仅看到自己的快照；
4. 换班（student4 从 A→B）后：classReport 与 xlsx 立即按新班口径重排；
   重新发布快照后 student4 的 teaching_class_id 更新为 B、总评仍 84，旧快照被替换（不重复）；
5. 学生调用教学班报表 403。
临时课程夹具，结束彻底清理并复核零残留。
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

DEFAULT_REPORT = ROOT / "logs" / "l1-15-class-grade-drill.json"


def _step(steps: list[dict[str, Any]], name: str, ok: bool, detail: Any) -> None:
    steps.append({"name": name, "ok": bool(ok), "detail": detail})


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="L1-15 成绩按教学班维度与换班重算 真栈演练")
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT)
    args = parser.parse_args(argv)
    mysql = mysql_config()
    teacher, admin, student, _student2 = cli()
    steps: list[dict[str, Any]] = []
    course: dict[str, Any] | None = None
    result: dict[str, Any] = {"ok": False, "steps": steps, "cleanup": None}
    try:
        course = create_temp_course(teacher, admin, "L115")
        cid = int(course["courseId"])
        sql_exec(
            f"""
INSERT INTO teaching_classes(course_id,name,code,lead_teacher_id,status,created_by,created_at,updated_at)
VALUES({cid},'L1-15 班A','L115A',2,'ACTIVE',2,NOW(),NOW()),
      ({cid},'L1-15 班B','L115B',2,'ACTIVE',2,NOW(),NOW());
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 4,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} AND code='L115A';
INSERT INTO course_enrollments(student_id,course_id,approval_status,is_active,teaching_class_id,enrolled_at,created_at,updated_at)
SELECT 5,{cid},'APPROVED',1,id,NOW(),NOW(),NOW() FROM teaching_classes WHERE course_id={cid} AND code='L115B';
INSERT INTO grade_policies(course_id,name,components,creator_id,is_default,created_at,updated_at,publish_status)
VALUES({cid},'L1-15 总评','[{{"key":"homework","name":"作业","weight":40}},{{"key":"exam","name":"期末考试","weight":60}}]',2,1,NOW(),NOW(),'DRAFT');
INSERT INTO grade_items(policy_id,student_id,component_key,score,created_at,updated_at,teaching_class_id)
SELECT p.id,4,'homework',90,NOW(),NOW(),tc.id FROM grade_policies p JOIN teaching_classes tc ON tc.course_id={cid} AND tc.code='L115A' WHERE p.course_id={cid};
INSERT INTO grade_items(policy_id,student_id,component_key,score,created_at,updated_at,teaching_class_id)
SELECT p.id,4,'exam',80,NOW(),NOW(),tc.id FROM grade_policies p JOIN teaching_classes tc ON tc.course_id={cid} AND tc.code='L115A' WHERE p.course_id={cid};
INSERT INTO grade_items(policy_id,student_id,component_key,score,created_at,updated_at,teaching_class_id)
SELECT p.id,5,'homework',70,NOW(),NOW(),tc.id FROM grade_policies p JOIN teaching_classes tc ON tc.course_id={cid} AND tc.code='L115B' WHERE p.course_id={cid};
INSERT INTO grade_items(policy_id,student_id,component_key,score,created_at,updated_at,teaching_class_id)
SELECT p.id,5,'exam',60,NOW(),NOW(),tc.id FROM grade_policies p JOIN teaching_classes tc ON tc.course_id={cid} AND tc.code='L115B' WHERE p.course_id={cid};
""",
            mysql,
        )
        class_a = int(scalar(f"SELECT id FROM teaching_classes WHERE course_id={cid} AND code='L115A'", mysql))
        class_b = int(scalar(f"SELECT id FROM teaching_classes WHERE course_id={cid} AND code='L115B'", mysql))
        result.update({"courseId": cid, "classA": class_a, "classB": class_b})

        def totals_of(teaching_class_id: int) -> dict[int, float]:
            rep = data_obj(teacher.get(f"/grade/report/course/{cid}/class/{teaching_class_id}")) or {}
            return {int(r["student_id"]): round(float(Decimal(str(r["total"]))), 2) for r in (rep.get("students") or [])}

        def xlsx_rows(teaching_class_id: int | None) -> tuple[int, int, str, bytes]:
            params = {} if teaching_class_id is None else {"teachingClassId": teaching_class_id}
            status, _headers, body = raw_get(teacher, f"/grade/report/course/{cid}/xlsx", params)
            rows = 0
            text = ""
            if status == 200:
                with zipfile.ZipFile(io.BytesIO(body)) as zf:
                    rows = zf.read("xl/worksheets/sheet1.xml").decode("utf-8", "replace").count("<row ")
                    if "xl/sharedStrings.xml" in zf.namelist():
                        text += zf.read("xl/sharedStrings.xml").decode("utf-8", "replace")
                if not text:
                    text = body.decode("utf-8", "replace")
            return status, rows, text, body

        # 1) 加权口径按教学班汇总
        a_totals, b_totals = totals_of(class_a), totals_of(class_b)
        _step(steps, "class-report-weighted", a_totals == {4: 84.0} and b_totals == {5: 64.0},
              {"A": a_totals, "B": b_totals})

        # 2) 学生无权看教学班报表
        try:
            student.get(f"/grade/report/course/{cid}/class/{class_a}")
            _step(steps, "student-class-report-forbidden", False, "学生可看教学班报表")
        except ApiError as exc:
            _step(steps, "student-class-report-forbidden", exc.status == 403, {"status": exc.status})

        # 3) xlsx 按班过滤
        sa, ra, ta, _ba = xlsx_rows(class_a)
        sb, rb, tb, _bb = xlsx_rows(class_b)
        _step(
            steps,
            "xlsx-by-class",
            sa == 200 and sb == 200 and ra == 2 and rb == 2
            and "84" in ta and "64" in tb and "64" not in ta and "84" not in tb,
            {"A": [sa, ra], "B": [sb, rb]},
        )

        # 4) 首次发布快照：班级归属正确
        pub1 = data_obj(teacher.post(f"/grade/publish/course/{cid}", {"freezeDays": 3})) or {}
        snaps1 = {int(r["studentId"]): r for r in sql_rows(
            f"SELECT JSON_OBJECT('studentId',student_id,'total',total,'teachingClassId',teaching_class_id) AS j "
            f"FROM grade_final_snapshots WHERE course_id={cid} ORDER BY student_id",
            mysql,
        )}
        _step(
            steps,
            "publish-snapshot-class",
            int(pub1.get("snapshotCount") or 0) == 2
            and int(snaps1[4]["teachingClassId"]) == class_a and float(Decimal(str(snaps1[4]["total"]))) == 84.0
            and int(snaps1[5]["teachingClassId"]) == class_b and float(Decimal(str(snaps1[5]["total"]))) == 64.0,
            {"publish": pub1, "snapshots": snaps1},
        )

        # 5) 换班：student4 从 A → B
        sql_exec(
            f"UPDATE course_enrollments SET teaching_class_id={class_b} WHERE course_id={cid} AND student_id=4;",
            mysql,
        )
        a2, b2 = totals_of(class_a), totals_of(class_b)
        _step(
            steps,
            "class-report-recomputes-after-transfer",
            a2 == {} and b2 == {4: 84.0, 5: 64.0},
            {"A": a2, "B": b2},
        )
        sa2, ra2, ta2, _ = xlsx_rows(class_a)
        sb2, rb2, tb2, _ = xlsx_rows(class_b)
        _step(
            steps,
            "xlsx-recomputes-after-transfer",
            sa2 == 200 and sb2 == 200 and ra2 == 1 and rb2 == 3
            and "84" in tb2 and "64" in tb2 and "84" not in ta2,
            {"A": [sa2, ra2], "B": [sb2, rb2]},
        )

        # 6) 重新发布：快照班级更新为 B、无重复、学生看到 84
        pub2 = data_obj(teacher.post(f"/grade/publish/course/{cid}", {"freezeDays": 3})) or {}
        snap_count = int(scalar(f"SELECT COUNT(*) FROM grade_final_snapshots WHERE course_id={cid}", mysql))
        snaps2 = {int(r["studentId"]): r for r in sql_rows(
            f"SELECT JSON_OBJECT('studentId',student_id,'total',total,'teachingClassId',teaching_class_id) AS j "
            f"FROM grade_final_snapshots WHERE course_id={cid} ORDER BY student_id",
            mysql,
        )}
        mine = data_obj(student.get(f"/grade/final/me/{cid}/snapshot")) or {}
        _step(
            steps,
            "republish-updates-snapshot-class",
            int(pub2.get("snapshotCount") or 0) == 2 and snap_count == 2
            and int(snaps2[4]["teachingClassId"]) == class_b and float(Decimal(str(snaps2[4]["total"]))) == 84.0
            and int(snaps2[5]["teachingClassId"]) == class_b
            and abs(float(Decimal(str(mine.get("total")))) - 84.0) < 0.001,
            {"publish": pub2, "snapshots": snaps2, "myTotal": mine.get("total")},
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