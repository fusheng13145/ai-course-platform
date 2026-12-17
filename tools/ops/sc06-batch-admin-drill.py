#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""SC-06 管理员批处理真库演练（可复跑、零残留）。

覆盖三条管理端批处理链路，全部走真实 MySQL + 运行中的 API，并使用
`tools/ops/batch-admin-ops.py plan/apply` 作为请求入口：

1. 跨教师批处理：临时课程从 `--from-teacher` 移交给 `--to-teacher`，必须同时改
   `courses.teacher_id`、`teaching_classes.lead_teacher_id`、落 `course_handover_records`；
2. 名单自动退选：临时选课的 `source_admin_class_id` 与学生当前行政班不一致，必须置
   `CANCELLED/is_active=0` 并写操作日志；
3. 课程定义回收：空定义被删除；仍被课程引用的定义必须拒绝并给出原因。

所有临时行在 finally 清理并复核计数归零；不对 4178/4343 业务数据做持久修改。
默认连接本机 `http://localhost:8080/api`，需以 functional 姿态（关闭 CSRF）运行后端。
"""
from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools" / "e2e"))
import e2e_verify_network_course as ev  # noqa: E402


def sql_one(sql: str, default: str = "") -> str:
    rows = ev.db(sql)
    if not rows or rows[0].startswith("<SQL_ERROR>"):
        raise RuntimeError(f"SQL 失败：{sql[:100]} -> {rows[:1]}")
    return rows[0].split("\t")[0] if rows else default


def sql_exec(sql: str) -> None:
    rows = ev.db(sql)
    if rows and rows[0].startswith("<SQL_ERROR>"):
        raise RuntimeError(f"SQL 失败：{sql[:100]} -> {rows[0]}")


def parse_json_output(text: str):
    start = text.find("[")
    if start < 0:
        raise RuntimeError(f"CLI 输出无法解析：{text[:300]}")
    return json.loads(text[start:])


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://localhost:8080/api")
    parser.add_argument("--template-course", type=int, default=4343)
    parser.add_argument("--from-teacher", type=int, default=1002)
    parser.add_argument("--to-teacher", type=int, default=2)
    parser.add_argument("--student", type=int, default=4)
    parser.add_argument("--manifest-out", default="logs/sc06-apply-manifest.json")
    parser.add_argument("--result-out", default="logs/sc06-apply-drill.json")
    args = parser.parse_args()

    ev.BASE = args.base_url.rstrip("/")
    suffix = str(int(__import__("time").time() * 1000))[-10:]
    code_def = f"E2E-SC06-DEF-{suffix}"
    code_course = f"E2E-SC06-C-{suffix}"
    code_empty = f"E2E-SC06-EMPTY-{suffix}"

    course_id = class_id = enroll_id = def_id = empty_def_id = None
    result: dict = {"suffix": suffix, "steps": {}, "cleanup": {}}

    try:
        session = ev.Session("admin")
        ok, st, obj = session.login("admin")
        if not ok:
            raise RuntimeError(f"管理员登录失败：HTTP {st} code={obj.get('code')}")
        token_cookie = next((c.value for c in session.cj if c.name == "ai_course_token"), "")
        if not token_cookie:
            raise RuntimeError("登录响应未携带 ai_course_token Cookie")
        admin_id = int(sql_one("SELECT id FROM " + ev.DB + ".users WHERE username='admin'"))
        template_teacher = int(sql_one(
            f"SELECT teacher_id FROM {ev.DB}.courses WHERE id={args.template_course}"))
        if template_teacher != args.from_teacher:
            raise RuntimeError(
                f"模板课程 {args.template_course} 当前负责人={template_teacher}，"
                f"与 --from-teacher={args.from_teacher} 不一致")

        # ---- 临时夹具：空定义、引用定义、课程（从模板克隆）、教学班、待退选选课 ----
        sql_exec(
            f"INSERT INTO {ev.DB}.course_definitions(code,name,college_id,status,visibility,created_by) "
            f"VALUES('{code_def}', 'SC06 演练课程定义', 1, 'ACTIVE', 'COLLEGE', {admin_id})")
        def_id = int(sql_one(
            f"SELECT id FROM {ev.DB}.course_definitions WHERE code='{code_def}'"))
        sql_exec(
            f"INSERT INTO {ev.DB}.courses(name,code,description,credits,teacher_id,semester,year,status,"
            f"approval_status,enrollment_type,max_students,is_active,category,difficulty,price,semester_id,"
            f"college_id,definition_id,planned_sections,sequential_unlock,prerequisite_mode) "
            f"SELECT CONCAT('SC06 演练课程 ', '{suffix}'), '{code_course}', description, credits, teacher_id, "
            f"semester, year, 'ACTIVE', 'APPROVED', enrollment_type, max_students, 1, category, difficulty, "
            f"price, semester_id, college_id, {def_id}, 1, 0, prerequisite_mode "
            f"FROM {ev.DB}.courses WHERE id={args.template_course}")
        course_id = int(sql_one(
            f"SELECT id FROM {ev.DB}.courses WHERE code='{code_course}'"))
        sql_exec(
            f"INSERT INTO {ev.DB}.teaching_classes(course_id,name,code,lead_teacher_id,capacity,status,created_by) "
            f"VALUES({course_id}, 'SC06 演练教学班', 'E2E-SC06-CLASS-{suffix}', {args.from_teacher}, 50, 'ACTIVE', {admin_id})")
        class_id = int(sql_one(
            f"SELECT id FROM {ev.DB}.teaching_classes WHERE course_id={course_id} AND code='E2E-SC06-CLASS-{suffix}'"))
        admin_class_id = sql_one(
            f"SELECT COALESCE(admin_class_id, 0) FROM {ev.DB}.users WHERE id={args.student}") or "0"
        mismatch_admin_class = int(admin_class_id) + 987654
        sql_exec(
            f"INSERT INTO {ev.DB}.course_enrollments(student_id,course_id,approval_status,is_active,"
            f"teaching_class_id,source,source_admin_class_id) VALUES("
            f"{args.student}, {course_id}, 'APPROVED', 1, {class_id}, 'ADMIN_CLASS', {mismatch_admin_class})")
        enroll_id = int(sql_one(
            f"SELECT id FROM {ev.DB}.course_enrollments WHERE course_id={course_id} AND student_id={args.student}"))
        sql_exec(
            f"INSERT INTO {ev.DB}.course_definitions(code,name,college_id,status,visibility,created_by) "
            f"VALUES('{code_empty}', 'SC06 演练空定义', 1, 'ACTIVE', 'COLLEGE', {admin_id})")
        empty_def_id = int(sql_one(
            f"SELECT id FROM {ev.DB}.course_definitions WHERE code='{code_empty}'"))
        result["steps"]["fixtures"] = {
            "courseId": course_id, "teachingClassId": class_id, "enrollmentId": enroll_id,
            "definitionId": def_id, "emptyDefinitionId": empty_def_id,
            "teacherBefore": args.from_teacher,
        }

        manifest = {
            "version": 1,
            "teacherTransfers": [{"courseId": course_id, "teacherId": args.to_teacher}],
            "autoWithdraw": [{"courseId": course_id}],
            "recycleDefinitions": [empty_def_id, def_id],
        }
        manifest_path = ROOT / args.manifest_out
        manifest_path.parent.mkdir(parents=True, exist_ok=True)
        manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")

        cli = [sys.executable, str(ROOT / "tools" / "ops" / "batch-admin-ops.py")]
        plan = subprocess.run(cli + ["plan", str(manifest_path)], capture_output=True,
                              text=True, encoding="utf-8")
        if plan.returncode != 0:
            raise RuntimeError(f"CLI plan 失败：{plan.stderr[:300]}")
        plan_obj = json.loads(plan.stdout)
        if len(plan_obj["requests"]) != 3:
            raise RuntimeError(f"CLI plan 请求数异常：{len(plan_obj['requests'])}")
        result["steps"]["plan"] = {"requests": len(plan_obj["requests"])}

        applied = subprocess.run(
            cli + ["apply", str(manifest_path), "--base-url", args.base_url, "--token", token_cookie],
            capture_output=True, text=True, encoding="utf-8")
        if applied.returncode != 0:
            raise RuntimeError(f"CLI apply 失败：{applied.stderr[:500]}")
        responses = parse_json_output(applied.stdout)
        result["steps"]["apply"] = [
            {"path": r["path"], "status": r["status"], "code": r["body"].get("code")} for r in responses
        ]
        if len(responses) != 3 or any(r["status"] != 200 or r["body"].get("code") != 200 for r in responses):
            raise RuntimeError(f"批处理响应异常：{responses}")

        transfer = responses[0]["body"]["data"]
        withdraw = responses[1]["body"]["data"]
        recycle = responses[2]["body"]["data"]

        # ---- 断言：跨教师批处理（单源移交的所有不变量）----
        row = ev.db(
            f"SELECT c.teacher_id, tc.lead_teacher_id FROM {ev.DB}.courses c "
            f"JOIN {ev.DB}.teaching_classes tc ON tc.course_id=c.id WHERE c.id={course_id}")[0].split("\t")
        handover = ev.db(
            f"SELECT from_teacher_id,to_teacher_id,operator_id,transferred_classes "
            f"FROM {ev.DB}.course_handover_records WHERE course_id={course_id} ORDER BY id DESC LIMIT 1")
        if row[0] != str(args.to_teacher) or row[1] != str(args.to_teacher):
            raise RuntimeError(f"移交后课程/教学班负责人不一致：{row}")
        if not handover:
            raise RuntimeError("移交未写 course_handover_records")
        h = handover[0].split("\t")
        if h[0] != str(args.from_teacher) or h[1] != str(args.to_teacher) or h[2] != str(admin_id):
            raise RuntimeError(f"移交流水字段不符：{h}")
        if transfer.get("updated") != 1 or int(h[3]) != 1:
            raise RuntimeError(f"移交计数不符：{transfer} / {h}")
        result["steps"]["teacherTransfer"] = {
            "updated": transfer.get("updated"), "recordId": transfer["results"][0].get("recordId"),
            "fromTeacherId": int(h[0]), "toTeacherId": int(h[1]),
            "transferredClasses": int(h[3]), "operatorId": int(h[2]),
        }

        # ---- 断言：自动退选 ----
        en = ev.db(
            f"SELECT approval_status,is_active,approval_comment FROM {ev.DB}.course_enrollments "
            f"WHERE id={enroll_id}")[0].split("\t")
        if withdraw.get("withdrawn") != 1 or en[0] != "CANCELLED" or en[1] != "0":
            raise RuntimeError(f"自动退选未生效：{withdraw} / {en}")
        op_log = sql_one(
            f"SELECT COUNT(*) FROM {ev.DB}.operation_logs WHERE module='ENROLLMENT' "
            f"AND action='AUTO_WITHDRAW_ROSTER' AND target_id={course_id}")
        if int(op_log) < 1:
            raise RuntimeError("自动退选未写 operation_logs")
        result["steps"]["autoWithdraw"] = {
            "withdrawn": withdraw.get("withdrawn"), "status": en[0],
            "isActive": int(en[1]), "operationLogs": int(op_log),
        }

        # ---- 断言：定义回收（空定义删除、被引用定义拒绝）----
        empty_left = int(sql_one(
            f"SELECT COUNT(*) FROM {ev.DB}.course_definitions WHERE id={empty_def_id}"))
        ref_left = int(sql_one(
            f"SELECT COUNT(*) FROM {ev.DB}.course_definitions WHERE id={def_id}"))
        rec_results = {int(r["definitionId"]): r for r in recycle.get("results", [])}
        if recycle.get("recycled") != 1 or empty_left != 0 or ref_left != 1:
            raise RuntimeError(f"定义回收结果异常：{recycle} empty_left={empty_left} ref_left={ref_left}")
        if rec_results.get(def_id, {}).get("recycled") is not False:
            raise RuntimeError(f"被引用定义未拒绝：{rec_results.get(def_id)}")
        result["steps"]["recycleDefinitions"] = {
            "recycled": recycle.get("recycled"), "emptyDeleted": empty_left == 0,
            "referencedKept": ref_left == 1, "rejectReason": rec_results[def_id].get("reason"),
        }
        result["verdict"] = "PASS"
        print("PASS", json.dumps(result["steps"], ensure_ascii=False))
    except Exception as exc:  # noqa: BLE001
        result["verdict"] = "FAIL"
        result["error"] = str(exc)
        print("FAIL", exc, file=sys.stderr)
    finally:
        # 逆序清理临时行；即使中途失败也尽力清场，并复核归零。
        try:
            if course_id:
                sql_exec(
                    f"DELETE FROM {ev.DB}.course_handover_records WHERE course_id={course_id};"
                    f"DELETE FROM {ev.DB}.course_collaborators WHERE course_id={course_id};"
                    f"DELETE FROM {ev.DB}.operation_logs WHERE module='ENROLLMENT' "
                    f"AND action='AUTO_WITHDRAW_ROSTER' AND target_id={course_id};"
                    f"DELETE FROM {ev.DB}.course_enrollments WHERE course_id={course_id};"
                    f"DELETE FROM {ev.DB}.teaching_classes WHERE course_id={course_id};"
                    f"DELETE FROM {ev.DB}.courses WHERE id={course_id};")
            if def_id:
                sql_exec(f"DELETE FROM {ev.DB}.course_definitions WHERE id={def_id}")
            if empty_def_id:
                sql_exec(f"DELETE FROM {ev.DB}.course_definitions WHERE id={empty_def_id}")
            left_courses = int(sql_one(
                f"SELECT COUNT(*) FROM {ev.DB}.courses WHERE code='{code_course}'"))
            left_defs = int(sql_one(
                f"SELECT COUNT(*) FROM {ev.DB}.course_definitions WHERE code IN ('{code_def}','{code_empty}')"))
            result["cleanup"] = {"coursesLeft": left_courses, "definitionsLeft": left_defs}
            if left_courses or left_defs:
                result["verdict"] = "FAIL"
                print(f"FAIL 清理残留 courses={left_courses} definitions={left_defs}", file=sys.stderr)
        except Exception as cleanup_exc:  # noqa: BLE001
            result["cleanup"] = {"error": str(cleanup_exc)}
            result["verdict"] = "FAIL"
            print(f"FAIL 清理异常：{cleanup_exc}", file=sys.stderr)

        out = ROOT / args.result_out
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
    return 0 if result.get("verdict") == "PASS" else 1


if __name__ == "__main__":
    raise SystemExit(main())