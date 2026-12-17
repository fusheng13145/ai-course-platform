# -*- coding: utf-8 -*-
"""D-04 真栈演练：用真实 pipeline plan/apply/verify 在真库新建第三门课并清理。

目的：验证 `tools/course/pipeline.py` 的「新课程」分支不只经假客户端单测，而是在
真实 MySQL + Neo4j + EngineHub + API 8080 上完整跑通：
  plan（不落盘不建课）→ apply（建课/审批/激活班/导入/图谱同步/语料重建/verify）
  → verify 独立复跑 → 清理全部痕迹（课程、定义、MySQL 行、Neo4j 节点、RAG 文档/索引）。

演练课程源由 DS202 课程源深拷贝派生，使用全新课程代码/数据包名/ID 区间，避免冲突。
默认执行后清理并复核零残留；任何一步失败退出码非 0，且清理在 finally 中执行。
"""
from __future__ import annotations

import argparse
import copy
import json
import os
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.course import package as kg_pkg  # noqa: E402
from tools.course import pipeline as pipe  # noqa: E402
from tools.course import template as tpl  # noqa: E402
from tools.ops.batch_ops.common import data_list, data_obj  # noqa: E402

BASE_SOURCE = ROOT / "tools" / "course" / "fixtures" / "course-sources" / "data-structures-DS202.json"
DEFAULT_REPORT = ROOT / "logs" / "d04-pipeline-new-course-drill.json"
ENGINE_URL = os.environ.get("ENGINE_HUB_URL", "http://127.0.0.1:8600")
BASE_URL = os.environ.get("AI_COURSE_API_BASE", "http://127.0.0.1:8080/api")
NEO4J_HTTP = os.environ.get("NEO4J_HTTP_URL", "http://127.0.0.1:7474")


def _load_mysql() -> dict[str, Any]:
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


def _json_object(url: str, *, method: str = "GET", payload: dict | None = None, timeout: int = 30) -> Any:
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8") if payload is not None else None
    req = urllib.request.Request(
        url,
        data=data,
        method=method,
        headers={"Content-Type": "application/json", "Accept": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        raw = resp.read().decode("utf-8", "replace")
    return json.loads(raw) if raw.strip() else None


def _neo4j_statements(statements: list[dict[str, Any]], timeout: int = 15) -> list[Any]:
    """无认证 Neo4j HTTP 事务端点（本机社区版配置 auth_enabled=false）。"""
    payload = {"statements": statements}
    result = _json_object(f"{NEO4J_HTTP.rstrip('/')}/db/neo4j/tx/commit", method="POST", payload=payload, timeout=timeout)
    errors = (result or {}).get("errors") or []
    if errors:
        raise RuntimeError(f"Neo4j 事务失败：{errors}")
    rows = []
    for item in (result or {}).get("results") or []:
        rows.append([entry.get("row") for entry in item.get("data") or []])
    return rows


def _neo4j_course_counts(course_id: int) -> dict[str, int]:
    rows = _neo4j_statements(
        [
            {
                "statement": "MATCH (n:Kp {course_id: $cid}) RETURN count(n) AS c",
                "parameters": {"cid": course_id},
            },
            {
                "statement": "MATCH (:Kp {course_id: $cid})-[r:RELATES]->() RETURN count(r) AS c",
                "parameters": {"cid": course_id},
            },
        ]
    )
    return {
        "nodes": int(rows[0][0][0] or 0) if rows and rows[0] else 0,
        "relations": int(rows[1][0][0] or 0) if len(rows) > 1 and rows[1] else 0,
    }


def _neo4j_cleanup(course_id: int) -> int:
    rows = _neo4j_statements(
        [
            {
                "statement": "MATCH (n:Kp {course_id: $cid}) DETACH DELETE n RETURN count(*) AS c",
                "parameters": {"cid": course_id},
            }
        ]
    )
    return int(rows[0][0][0] or 0) if rows and rows[0] else 0


def _engine_documents(course_id: int) -> list[dict[str, Any]]:
    result = _json_object(f"{ENGINE_URL.rstrip('/')}/api/v1/rag/documents?course_id={int(course_id)}")
    return result if isinstance(result, list) else []


def _engine_cleanup(course_id: int) -> dict[str, int]:
    removed = 0
    for doc in _engine_documents(course_id):
        doc_id = doc.get("id")
        if doc_id is None:
            continue
        try:
            _json_object(
                f"{ENGINE_URL.rstrip('/')}/api/v1/rag/documents/{int(doc_id)}",
                method="DELETE",
            )
            removed += 1
        except urllib.error.HTTPError as exc:
            if exc.code != 404:
                raise
    try:
        _json_object(
            f"{ENGINE_URL.rstrip('/')}/api/v1/rag/index/{int(course_id)}",
            method="DELETE",
        )
    except urllib.error.HTTPError as exc:
        if exc.code != 404:
            raise
    return {"documents": removed, "remaining": len(_engine_documents(course_id))}


def _course_id_by_code(client: Any, code: str) -> int | None:
    try:
        rows = data_list(client.get("/teacher/courses"))
    except Exception:  # noqa: BLE001
        return None
    target = code.strip().upper()
    for row in rows:
        if str(row.get("code") or "").strip().upper() == target:
            return int(row["id"]) if row.get("id") is not None else None
    return None


def _mysql_course_residuals(course_id: int, mysql: dict[str, Any]) -> dict[str, int]:
    tables = kg_pkg._query_json_rows(
        "SELECT JSON_OBJECT('t', table_name) AS j FROM information_schema.columns "
        "WHERE table_schema = DATABASE() AND column_name = 'course_id' "
        "AND table_name <> 'courses' ORDER BY table_name",
        **mysql,
    )
    table_names = [str(row["t"]) for row in tables]
    residual: dict[str, int] = {}
    if not table_names:
        return residual
    parts = [
        "SELECT JSON_OBJECT('t', '{name}', 'c', COUNT(*)) AS j "
        "FROM `{name}` WHERE course_id = {cid}".format(name=name, cid=int(course_id))
        for name in table_names
    ]
    rows = kg_pkg._query_json_rows(" UNION ALL ".join(parts), **mysql)
    for row in rows:
        count = int(row.get("c") or 0)
        if count:
            residual[str(row["t"])] = count
    return residual


def _mysql_cleanup(course_id: int, mysql: dict[str, Any]) -> dict[str, Any]:
    tables = kg_pkg._query_json_rows(
        "SELECT JSON_OBJECT('t', table_name) AS j FROM information_schema.columns "
        "WHERE table_schema = DATABASE() AND column_name = 'course_id' "
        "AND table_name <> 'courses' ORDER BY table_name",
        **mysql,
    )
    names = [str(row["t"]) for row in tables]
    point_rows = kg_pkg._query_json_rows(
        f"SELECT JSON_OBJECT('id', id) AS j FROM knowledge_points WHERE course_id = {int(course_id)}",
        **mysql,
    )
    chapter_rows = kg_pkg._query_json_rows(
        f"SELECT JSON_OBJECT('id', id) AS j FROM course_chapters WHERE course_id = {int(course_id)}",
        **mysql,
    )
    point_ids = [int(row["id"]) for row in point_rows]
    chapter_ids = [int(row["id"]) for row in chapter_rows]
    statements = ["SET FOREIGN_KEY_CHECKS=0;"]
    if point_ids:
        plist = ",".join(str(x) for x in point_ids)
        statements.append(
            f"DELETE FROM knowledge_point_relations WHERE source_id IN ({plist}) OR target_id IN ({plist});"
        )
    if chapter_ids or point_ids:
        conditions = []
        if chapter_ids:
            conditions.append("chapter_id IN (" + ",".join(str(x) for x in chapter_ids) + ")")
        if point_ids:
            conditions.append("knowledge_point_id IN (" + ",".join(str(x) for x in point_ids) + ")")
        statements.append(
            "DELETE FROM chapter_knowledge_points WHERE " + " OR ".join(conditions) + ";"
        )
    for name in names:
        statements.append(f"DELETE FROM `{name}` WHERE course_id = {int(course_id)};")
    statements.append(f"DELETE FROM `courses` WHERE id = {int(course_id)};")
    statements.append("SET FOREIGN_KEY_CHECKS=1;")
    kg_pkg._run_mysql("\n".join(statements), **mysql)
    residuals = _mysql_course_residuals(course_id, mysql)
    if point_ids:
        plist = ",".join(str(x) for x in point_ids)
        orphan_rel = kg_pkg._query_one_json(
            f"SELECT JSON_OBJECT('c', COUNT(*)) AS j FROM knowledge_point_relations "
            f"WHERE source_id IN ({plist}) OR target_id IN ({plist})",
            **mysql,
        )
        if int(orphan_rel.get("c") or 0):
            residuals["relations"] = int(orphan_rel["c"])
    if point_ids or chapter_ids:
        conditions = []
        if chapter_ids:
            conditions.append("chapter_id IN (" + ",".join(str(x) for x in chapter_ids) + ")")
        if point_ids:
            conditions.append("knowledge_point_id IN (" + ",".join(str(x) for x in point_ids) + ")")
        orphan_ckp = kg_pkg._query_one_json(
            "SELECT JSON_OBJECT('c', COUNT(*)) AS j FROM chapter_knowledge_points WHERE "
            + " OR ".join(conditions),
            **mysql,
        )
        if int(orphan_ckp.get("c") or 0):
            residuals["chapterPoints"] = int(orphan_ckp["c"])
    return {"tablesTouched": len(names), "residuals": residuals}


def _definition_present(admin: Any, definition_id: int) -> bool:
    try:
        definitions = data_list(admin.get("/course-definitions"))
    except Exception:  # noqa: BLE001
        return True
    return any(int(item.get("id") or 0) == int(definition_id) for item in definitions)


def _cleanup(
    *,
    admin: Any,
    teacher: Any,
    course_id: int | None,
    definition_id: int | None,
    code: str,
    mysql: dict[str, Any],
) -> dict[str, Any]:
    out: dict[str, Any] = {}
    if course_id is None and teacher is not None:
        course_id = _course_id_by_code(teacher, code)
    if course_id is None:
        out["courseId"] = None
        return out
    out["courseId"] = course_id
    try:
        out["engine"] = _engine_cleanup(course_id)
    except Exception as exc:  # noqa: BLE001
        out["engineError"] = str(exc)
    try:
        out["neo4jDeleted"] = _neo4j_cleanup(course_id)
    except Exception as exc:  # noqa: BLE001
        out["neo4jError"] = str(exc)

    if admin is not None and definition_id is None:
        try:
            detail = data_obj(admin.get(f"/courses/{course_id}")) or {}
            if detail.get("definitionId") is not None:
                definition_id = int(detail["definitionId"])
        except Exception:  # noqa: BLE001
            pass
    # 先按 course_id + 关联表精确清理 MySQL（含关系/挂接与课程行），再调用 API 删除；
    # API 删除在行已不存在时返回 404 属预期，不视为清理失败。
    out["mysql"] = _mysql_cleanup(course_id, mysql)
    if admin is not None:
        try:
            admin.delete(f"/courses/{course_id}")
            out["courseDelete"] = "OK"
        except Exception as exc:  # noqa: BLE001
            out["courseDelete"] = f"SQL已清理（API删除忽略：{exc}）"
        if definition_id:
            try:
                admin.post(
                    "/admin/batch/course-definitions/recycle",
                    {"definitionIds": [int(definition_id)]},
                )
                out["definitionId"] = int(definition_id)
                out["definitionRecycled"] = "OK"
            except Exception as exc:  # noqa: BLE001
                out["definitionRecycled"] = f"API失败：{exc}"
    if admin is not None and definition_id:
        # 回收接口幂等；若 API 回收未清掉定义，再走一次确保无残留
        if _definition_present(admin, int(definition_id)):
            try:
                admin.post(
                    "/admin/batch/course-definitions/recycle",
                    {"definitionIds": [int(definition_id)]},
                )
            except Exception:  # noqa: BLE001
                pass
        out["definitionPresent"] = _definition_present(admin, int(definition_id))
    out["neo4j"] = _neo4j_course_counts(course_id)
    out["engineDocs"] = len(_engine_documents(course_id))
    out["mysqlResiduals"] = _mysql_course_residuals(course_id, mysql)
    return out


def _report(resolved: dict[str, Any], *, ok: bool) -> bool:
    path = Path(resolved["report"])
    path.parent.mkdir(parents=True, exist_ok=True)
    pipe.write_report(resolved, path)
    print(json.dumps(resolved, ensure_ascii=False, indent=2))
    return ok


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="D-04 真栈新建第三门课演练（执行后清理）")
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT)
    parser.add_argument("--keep", action="store_true", help="保留临时课程（仅排障；默认清理）")
    args = parser.parse_args(argv)
    mysql = _load_mysql()
    result: dict[str, Any] = {"ok": False, "steps": [], "cleanup": None, "report": str(args.report)}
    teacher = None
    admin = None
    course_id: int | None = None
    definition_id: int | None = None

    stamp = datetime.now().strftime("%m%d%H%M%S")
    code = f"D04{stamp[-8:]}"
    source = copy.deepcopy(tpl.load_source(BASE_SOURCE))
    source["key"] = f"d04-drill-{code.lower()}"
    source["packageName"] = f"d04-drill-{code.lower()}"
    source["course"]["code"] = code
    source["course"]["name"] = f"D04 建图演练 {code}"
    source["course"]["description"] = (
        "D-04 建图流水线真库演练临时课程：验证新课程 plan/apply/verify 全链路后自动清理。"
    )
    max_ids = kg_pkg._query_one_json(
        "SELECT JSON_OBJECT("
        " 'chapter', COALESCE((SELECT MAX(id) FROM course_chapters), 0),"
        " 'point', COALESCE((SELECT MAX(id) FROM knowledge_points), 0),"
        " 'relation', COALESCE((SELECT MAX(id) FROM knowledge_point_relations), 0)"
        ") AS j",
        **mysql,
    )
    max_seen = max(int(max_ids.get(k) or 0) for k in ("chapter", "point", "relation"))
    base = max_seen + 200000
    source["course"]["id"] = base
    source["ids"] = {
        "chapterRoot": base,
        "sectionChapter": base + 9,
        "chapterPoint": base + 10000,
        "sectionPoint": base + 10009,
        "leafPoint": base + 11000,
        "relation": base + 110000,
    }
    result["sourceCode"] = code
    result["packageName"] = source["packageName"]
    result["idBase"] = base
    errors = tpl.validate_source(source)
    if errors:
        result["steps"].append({"id": "source", "status": "FAIL", "errors": errors})
        return 1 if _report(result, ok=False) else 1

    try:
        teacher = pipe.default_client_factory(BASE_URL, "teacher", "123456")
        admin = pipe.default_client_factory(BASE_URL, "admin", "123456")
        with tempfile.TemporaryDirectory(prefix="d04-pipeline-") as tmp:
            root = Path(tmp)
            source_path = root / f"{source['key']}-{code}.json"
            source_path.write_text(json.dumps(source, ensure_ascii=False, indent=2), encoding="utf-8")

            plan = pipe.run_plan(
                source_path,
                teacher_client=teacher,
                engine_url=ENGINE_URL,
                mysql=mysql,
                root=root,
            )
            result["steps"].append({"id": "plan", "verdict": plan["verdict"], "detail": plan["steps"]})
            if plan["verdict"] != "PLAN_READY":
                result["error"] = "plan 未达到 PLAN_READY"
                return 0 if _finish(result, teacher, admin, None, None, code, mysql, args, result["report"]) else 1

            apply_report = pipe.run_apply(
                source_path,
                teacher_client=teacher,
                admin_credentials=("admin", "123456"),
                engine_url=ENGINE_URL,
                mysql=mysql,
                root=root,
                base_url=BASE_URL,
            )
            course_id = int(apply_report["courseId"]) if apply_report.get("courseId") is not None else None
            result["steps"].append({"id": "apply", "verdict": apply_report["verdict"], "detail": apply_report["steps"]})
            if apply_report["verdict"] != "APPLY_OK":
                result["error"] = "apply 未达到 APPLY_OK"
                return 0 if _finish(result, teacher, admin, course_id, None, code, mysql, args, result["report"]) else 1

            if course_id is None:
                result["error"] = "apply 报告缺少 courseId"
                return 0 if _finish(result, teacher, admin, None, None, code, mysql, args, result["report"]) else 1

            detail = data_obj(teacher.get(f"/teacher/courses/{course_id}")) or {}
            if detail.get("definitionId") is not None:
                definition_id = int(detail["definitionId"])
            classes = data_list(teacher.get(f"/teaching-classes/course/{course_id}"))
            graph = pipe._engine_graph(ENGINE_URL, course_id)
            result["evidence"] = {
                "courseId": course_id,
                "definitionId": definition_id,
                "approvalStatus": detail.get("approvalStatus"),
                "status": detail.get("status"),
                "teachingClasses": len(classes),
                "mysql": kg_pkg.database_counts(course_id, **mysql),
                "engineGraph": {
                    "nodes": len(graph.get("nodes") or []),
                    "edges": len(graph.get("edges") or []),
                },
                "neo4j": _neo4j_course_counts(course_id),
                "engineDocs": len(_engine_documents(course_id)),
            }

            verify_report = pipe.run_verify(
                source_path,
                teacher_client=teacher,
                engine_url=ENGINE_URL,
                mysql=mysql,
                root=root,
            )
            result["steps"].append(
                {"id": "verify", "verdict": verify_report["verdict"], "detail": verify_report["steps"]}
            )
            if verify_report["verdict"] != "VERIFY_OK":
                result["error"] = "verify 未达到 VERIFY_OK"
                return 0 if _finish(result, teacher, admin, course_id, definition_id, code, mysql, args, result["report"]) else 1

            result["ok"] = True
    except Exception as exc:  # noqa: BLE001
        result["error"] = f"{type(exc).__name__}: {exc}"
        result["ok"] = False

    return 0 if _finish(result, teacher, admin, course_id, definition_id, code, mysql, args, result["report"]) else 1


def _finish(
    result: dict[str, Any],
    teacher: Any,
    admin: Any,
    course_id: int | None,
    definition_id: int | None,
    code: str,
    mysql: dict[str, Any],
    args: argparse.Namespace,
    report_path: str,
) -> bool:
    result["report"] = report_path
    if args.keep:
        result["cleanup"] = {"skipped": True, "courseId": course_id, "definitionId": definition_id}
    else:
        if not result.get("ok") and course_id is None and teacher is not None:
            course_id = _course_id_by_code(teacher, code)
        cleanup = _cleanup(
            admin=admin,
            teacher=teacher,
            course_id=course_id,
            definition_id=definition_id,
            code=code,
            mysql=mysql,
        )
        cleanup["teacherCourseVisible"] = bool(teacher and _course_id_by_code(teacher, code))
        result["cleanup"] = cleanup
        if not result.get("ok"):
            result["cleanupClean"] = (
                not cleanup.get("mysqlResiduals")
                and not cleanup.get("neo4j", {}).get("nodes")
                and not cleanup.get("engineDocs")
                and not cleanup.get("teacherCourseVisible")
                and cleanup.get("definitionPresent") is False
            )
        else:
            clean = (
                not cleanup.get("mysqlResiduals")
                and not cleanup.get("neo4j", {}).get("nodes")
                and cleanup.get("neo4j", {}).get("relations", 0) == 0
                and not cleanup.get("engineDocs")
                and not cleanup.get("teacherCourseVisible")
                and cleanup.get("definitionPresent") is False
            )
            result["cleanupClean"] = clean
            if not clean:
                result["ok"] = False
                if not result.get("error"):
                    result["error"] = "清理后仍有残留"
    _report(result, ok=bool(result.get("ok")))
    return bool(result.get("ok"))


if __name__ == "__main__":
    raise SystemExit(main())