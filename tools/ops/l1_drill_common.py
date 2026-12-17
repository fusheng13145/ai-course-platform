# -*- coding: utf-8 -*-
"""L1 遗留项真栈演练共用设施：临时课程、MySQL 夹具读写、彻底清理。

原则：
- 所有写操作只落在一次性临时课程（新建代码带 L1x 前缀），不触碰 4178/4343 演示数据；
- 清理按 course_id 动态列清单 + 无 course_id 子表（记录/快照/通知/日志）精确删除；
- 返回 cleanup 字典，调用方断言 `residual == 0` 且临时课程/定义均不可见。
"""
from __future__ import annotations

import json
import sys
from datetime import datetime
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.course import package as kg_pkg  # noqa: E402
from tools.course import pipeline as pipe  # noqa: E402
from tools.ops.batch_ops.common import data_list, data_obj  # noqa: E402

BASE_URL = "http://127.0.0.1:8080/api"


def mysql_config() -> dict[str, Any]:
    import argparse

    args = argparse.Namespace(
        mysql=None,
        host="127.0.0.1",
        port=kg_pkg.DEFAULT_MYSQL_PORT,
        user="root",
        database="ai_course_platform",
        password_env="MYSQL_PWD",
        env_file=ROOT / ".env",
    )
    return kg_pkg.connection_from_args(args)


def cli() -> tuple[Any, Any, Any, Any]:
    """返回 (teacher, admin, student, student2) 四个真实登录客户端。"""
    factory = pipe.default_client_factory
    return (
        factory(BASE_URL, "teacher", "123456"),
        factory(BASE_URL, "admin", "123456"),
        factory(BASE_URL, "student", "123456"),
        factory(BASE_URL, "student2", "123456"),
    )


def sql_exec(statements: str, mysql: dict[str, Any]) -> None:
    kg_pkg._run_mysql(statements, **mysql)


def sql_rows(query: str, mysql: dict[str, Any]) -> list[dict[str, Any]]:
    """执行任意 SELECT，每行结果需由 SQL 自身包成 JSON_OBJECT。"""
    return kg_pkg._query_json_rows(query, **mysql)


_query_json = sql_rows


def raw_get(client: Any, path: str, params: dict[str, Any] | None = None) -> tuple[int, dict[str, str], bytes]:
    """带客户端 Cookie 的二进制 GET（xlsx 等非 JSON 响应）。"""
    import urllib.error
    import urllib.request

    req = urllib.request.Request(client._url(path, params), headers={"Accept": "*/*"}, method="GET")
    xsrf = client._xsrf()
    if xsrf:
        req.add_header("X-XSRF-TOKEN", xsrf)
    try:
        resp = client.opener.open(req, timeout=client.timeout)
        return resp.getcode(), dict(resp.headers.items()), resp.read()
    except urllib.error.HTTPError as exc:
        return exc.code, dict(exc.headers.items()), exc.read()


def scalar(query: str, mysql: dict[str, Any]) -> Any:
    rows = _query_json(f"SELECT JSON_OBJECT('v', ({query})) AS j", mysql)
    return rows[0]["v"] if rows else None


def create_temp_course(teacher: Any, admin: Any, tag: str) -> dict[str, Any]:
    stamp = datetime.now().strftime("%m%d%H%M%S")
    code = f"{tag.upper()}{stamp[-8:]}"
    name = f"{tag} 演练 {code}"
    created = data_obj(
        teacher.post("/courses", {"name": name, "code": code, "credits": 1, "collegeId": 1})
    ) or {}
    course_id = int(created["id"])
    definition_id = int(created.get("definitionId") or 0)
    if admin is not None:
        admin.post(f"/courses/{course_id}/approve")
    return {"courseId": course_id, "definitionId": definition_id, "code": code, "name": name}


def cleanup_temp_course(
    *,
    admin: Any,
    teacher: Any,
    course: dict[str, Any],
    mysql: dict[str, Any],
) -> dict[str, Any]:
    cid = int(course["courseId"])
    definition_id = int(course.get("definitionId") or 0)
    # 1) 收集无 course_id 子表的父行 ID
    paper_ids = [int(r["v"]) for r in _query_json(
        f"SELECT JSON_OBJECT('v', id) AS j FROM exam_papers WHERE course_id={cid}", mysql)]
    policy_ids = [int(r["v"]) for r in _query_json(
        f"SELECT JSON_OBJECT('v', id) AS j FROM grade_policies WHERE course_id={cid}", mysql)]
    signin_ids = [int(r["v"]) for r in _query_json(
        f"SELECT JSON_OBJECT('v', id) AS j FROM sign_ins WHERE course_id={cid}", mysql)]
    vote_ids = [int(r["v"]) for r in _query_json(
        f"SELECT JSON_OBJECT('v', id) AS j FROM votes WHERE course_id={cid}", mysql)]
    rush_ids = [int(r["v"]) for r in _query_json(
        f"SELECT JSON_OBJECT('v', id) AS j FROM classroom_rush_activities WHERE course_id={cid}", mysql)]
    quiz_act_ids = [int(r["v"]) for r in _query_json(
        f"SELECT JSON_OBJECT('v', id) AS j FROM classroom_quiz_activities WHERE course_id={cid}", mysql)]
    session_ids = []
    if paper_ids:
        session_ids = [int(r["v"]) for r in _query_json(
            f"SELECT JSON_OBJECT('v', id) AS j FROM exam_sessions WHERE exam_paper_id IN ({','.join(map(str, paper_ids))})", mysql)]
    # 2) 找出所有带 course_id 的表
    tables = [r["t"] for r in _query_json(
        "SELECT JSON_OBJECT('t', table_name) AS j FROM information_schema.columns "
        "WHERE table_schema = DATABASE() AND column_name = 'course_id' AND table_name <> 'courses' "
        "ORDER BY table_name", mysql)]
    stmts = ["SET FOREIGN_KEY_CHECKS=0;"]
    if policy_ids:
        stmts.append(f"DELETE FROM grade_items WHERE policy_id IN ({','.join(map(str, policy_ids))});")
        stmts.append(f"DELETE FROM operation_logs WHERE module='GRADE' AND target_id IN ({','.join(map(str, policy_ids))});")
    if session_ids:
        stmts.append(f"DELETE FROM exam_attendance WHERE session_id IN ({','.join(map(str, session_ids))});")
        stmts.append(f"DELETE FROM exam_sessions WHERE id IN ({','.join(map(str, session_ids))});")
    if signin_ids:
        stmts.append(f"DELETE FROM sign_in_records WHERE sign_in_id IN ({','.join(map(str, signin_ids))});")
    if vote_ids:
        stmts.append(f"DELETE FROM vote_records WHERE vote_id IN ({','.join(map(str, vote_ids))});")
    if rush_ids:
        stmts.append(f"DELETE FROM classroom_rush_participants WHERE activity_id IN ({','.join(map(str, rush_ids))});")
    # 章节测验尝试/会话、章节等均由 course_id 表清理；通知按 related_id 清理
    stmts.append(
        f"DELETE FROM notifications WHERE related_id={cid} AND "
        f"(related_type='CLASSROOM_ACTIVITY_CHANGED' OR action_url LIKE '%/courses/{cid}/%');"
    )
    for table in tables:
        stmts.append(f"DELETE FROM `{table}` WHERE course_id={cid};")
    stmts.append(f"DELETE FROM courses WHERE id={cid};")
    stmts.append("SET FOREIGN_KEY_CHECKS=1;")
    sql_exec("\n".join(stmts), mysql)

    if admin is not None:
        try:
            admin.delete(f"/courses/{cid}")
        except Exception:  # noqa: BLE001
            pass
        if definition_id:
            try:
                admin.post("/admin/batch/course-definitions/recycle", {"definitionIds": [definition_id]})
            except Exception:  # noqa: BLE001
                pass
    residual: dict[str, int] = {}
    parts = [
        f"SELECT JSON_OBJECT('t','{t}','c',COUNT(*)) AS j FROM `{t}` WHERE course_id={cid}"
        for t in tables
    ]
    if parts:
        for row in _query_json(" UNION ALL ".join(parts), mysql):
            if int(row.get("c") or 0):
                residual[row["t"]] = int(row["c"])
    extra_checks: dict[str, str] = {}
    if policy_ids:
        extra_checks["gradeItems"] = (
            f"SELECT COUNT(*) FROM grade_items WHERE policy_id IN ({','.join(map(str, policy_ids))})"
        )
    if session_ids:
        extra_checks["examAttendance"] = (
            f"SELECT COUNT(*) FROM exam_attendance WHERE session_id IN ({','.join(map(str, session_ids))})"
        )
        extra_checks["examSessions"] = (
            f"SELECT COUNT(*) FROM exam_sessions WHERE id IN ({','.join(map(str, session_ids))})"
        )
    for key, query in extra_checks.items():
        val = scalar(query, mysql)
        if int(val or 0):
            residual[key] = int(val)
    teacher_visible = _find_course_by_code(teacher, course.get("code") or "")
    definition_present = False
    if admin is not None and definition_id:
        try:
            defs = data_list(admin.get("/course-definitions"))
            definition_present = any(int(d.get("id") or 0) == definition_id for d in defs)
        except Exception:  # noqa: BLE001
            definition_present = True
    return {
        "serverResidual": residual,
        "teacherVisible": teacher_visible,
        "definitionPresent": definition_present,
        "clean": not residual and not teacher_visible and not definition_present,
    }


def _find_course_by_code(teacher: Any, code: str) -> bool:
    if not code:
        return False
    try:
        rows = data_list(teacher.get("/teacher/courses"))
    except Exception:  # noqa: BLE001
        return False
    return any(str(r.get("code") or "") == code for r in rows)


def write_report(path: Path, data: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2, default=str), encoding="utf-8")