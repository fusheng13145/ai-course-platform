# -*- coding: utf-8 -*-
"""课程知识图谱数据包：导出、校验、导入。

数据包是「课程公共元数据 + 核心图谱记录」的可移植快照：
``course.json`` / ``chapters.json`` / ``knowledge-points.json`` /
``relations.json`` / ``chapter-points.json`` / ``README.md`` / ``manifest.json``。

- 校验只看数据包自身（manifest 声明身份 + SHA-256 + 结构/隐私约束），不绑定某一门课。
- 导入默认 dry-run（只读预检），显式 ``--apply`` 才写库；写入按固定 ID / 唯一键幂等。
- 导出从 MySQL 现状生成数据包；课程编号是参数，不再写死 4178。

本模块依赖 MySQL 命令行客户端（stdlib 之外零依赖）；口令只从环境变量或 ``.env`` 读取，
不打印、不落日志。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterable

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_PACKAGE = ROOT / "tools" / "evaluation" / "source" / "computer-network-4178"
SOURCE_COURSE_ID = 4178
SCHEMA_VERSION = "ai-course-platform.knowledge-graph-package/v1"
PACKAGE_NAME = "computer-network-4178"
MAX_EVIDENCE_CHARS = 500
DEFAULT_MYSQL_PORT = 3306
GENERATOR_EXPORT = "tools/course/package.py"

CONTENT_FILES = (
    "course.json",
    "chapters.json",
    "knowledge-points.json",
    "relations.json",
    "chapter-points.json",
    "README.md",
)

REQUIRED_TABLES = (
    "courses",
    "course_chapters",
    "knowledge_points",
    "knowledge_point_relations",
    "chapter_knowledge_points",
)

RELATION_TYPES = {
    "PREREQUISITE",
    "RELATED",
    "FOLLOW_UP",
    "CONTAINS",
    "CONTAINS_CHAPTER",
    "BELONGS_TO",
}

POINT_TYPES = {
    "CHAPTER",
    "MODULE",
    "CONCEPT",
    "PRINCIPLE",
    "SKILL",
    "SUMMARY",
    "METHOD",
    "FACT",
}

FORBIDDEN_KEYS = {
    "teacherid",
    "teacher_id",
    "userid",
    "user_id",
    "studentid",
    "student_id",
    "password",
    "passwd",
    "token",
    "accesstoken",
    "refreshtoken",
    "grade",
    "score",
    "conversation",
    "chatmessage",
}


class PackageError(ValueError):
    """数据包内容或导入前置条件不合法。"""


def _json_text(value: Any) -> str:
    return json.dumps(value, ensure_ascii=False, indent=2) + "\n"


def _write_json(path: Path, value: Any) -> None:
    path.write_text(_json_text(value), encoding="utf-8", newline="\n")


def _read_json(path: Path) -> Any:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise PackageError(f"无法读取 {path.name}: {exc}") from exc


def _sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _now_utc() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _duplicate_values(rows: Iterable[dict[str, Any]], key: str) -> list[Any]:
    counts = Counter(row.get(key) for row in rows)
    return sorted((value for value, count in counts.items() if count > 1), key=str)


def _duplicate_pairs(rows: Iterable[dict[str, Any]], keys: tuple[str, ...]) -> list[tuple]:
    counts = Counter(tuple(row.get(key) for key in keys) for row in rows)
    return sorted((value for value, count in counts.items() if count > 1), key=str)


def _walk_keys(value: Any) -> Iterable[str]:
    if isinstance(value, dict):
        for key, child in value.items():
            yield str(key)
            yield from _walk_keys(child)
    elif isinstance(value, list):
        for child in value:
            yield from _walk_keys(child)


def _normalise_key(key: str) -> str:
    return re.sub(r"[^a-z0-9_]", "", key.lower())


def _mysql_binary(explicit: str | None = None) -> str:
    candidates = [
        explicit,
        os.environ.get("MYSQL_BIN"),
        r"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe",
    ]
    for candidate in candidates:
        if candidate and Path(candidate).is_file():
            return str(Path(candidate))
    found = shutil.which("mysql")
    if found:
        return found
    raise PackageError("找不到 mysql 客户端，请用 --mysql 指定 mysql.exe")


def _read_password(env_file: Path, password_env: str) -> str | None:
    direct = os.environ.get(password_env)
    if direct:
        return direct
    if not env_file.is_file():
        return None
    for line in env_file.read_text(encoding="utf-8-sig").splitlines():
        if re.match(r"MYSQL_ROOT_PASSWORD\s*=", line):
            value = line.split("=", 1)[1].strip()
            return value.strip('"').strip("'")
    return None


def _mysql_command(
    mysql: str,
    host: str,
    port: int,
    user: str,
    database: str | None,
) -> list[str]:
    command = [
        mysql,
        "--default-character-set=utf8mb4",
        f"--host={host}",
        f"--port={port}",
        f"--user={user}",
        "--connect-timeout=10",
        "--max-allowed-packet=64M",
        "--batch",
        "--raw",
        "--skip-column-names",
    ]
    if database:
        command.append(f"--database={database}")
    return command


def _run_mysql(
    sql: str,
    *,
    mysql: str,
    host: str,
    port: int,
    user: str,
    database: str | None,
    password: str | None,
) -> str:
    env = os.environ.copy()
    if password:
        env["MYSQL_PWD"] = password
    else:
        env.pop("MYSQL_PWD", None)
    result = subprocess.run(
        _mysql_command(mysql, host, port, user, database),
        input=sql,
        text=True,
        encoding="utf-8",
        errors="strict",
        capture_output=True,
        env=env,
        check=False,
    )
    if result.returncode != 0:
        message = result.stderr.strip() or result.stdout.strip()
        raise PackageError(f"MySQL 命令失败（exit={result.returncode}）：{message}")
    return result.stdout


def _query_json_rows(sql: str, **connection: Any) -> list[dict[str, Any]]:
    output = _run_mysql(sql, **connection)
    rows: list[dict[str, Any]] = []
    for line_no, line in enumerate(output.splitlines(), 1):
        if not line.strip():
            continue
        try:
            value = json.loads(line)
        except json.JSONDecodeError as exc:
            raise PackageError(f"MySQL 返回了非法 JSON（第 {line_no} 行）：{exc}") from exc
        if not isinstance(value, dict):
            raise PackageError(f"MySQL 第 {line_no} 行不是 JSON 对象")
        rows.append(value)
    return rows


def _query_one_json(sql: str, **connection: Any) -> dict[str, Any]:
    rows = _query_json_rows(sql, **connection)
    if len(rows) != 1:
        raise PackageError(f"预期 1 行结果，实际为 {len(rows)} 行")
    return rows[0]


def _in_list(values: Iterable[int]) -> str:
    ordered = sorted({int(value) for value in values})
    if not ordered:
        return "(NULL)"
    return "(" + ",".join(str(value) for value in ordered) + ")"


def render_snapshot_readme(
    course: dict[str, Any],
    counts: dict[str, Any],
    duplicate_names: list[dict[str, Any]],
) -> str:
    """导出快照包的 README（从 MySQL 现状导出的口径）。"""
    course_id = course.get("id")
    pkg = f"course-{course_id}"
    duplicate_note = "无"
    if duplicate_names:
        duplicate_note = "；".join(
            f"{item['name']} ({'/'.join(item['pointTypes'])})" for item in duplicate_names
        )
    return f"""# {course.get('name')} {course_id} 知识图谱数据包

这是 AI 助教平台《{course.get('name')}》（课程编号 {course_id}，课程代码 {course.get('code')}）的
可移植知识图谱核心快照，用同一份数据复现课程章节、知识点、语义关系及平台章挂接。

## 数据规模

| 数据 | 条数 |
| --- | ---: |
| 课程 | {counts['course']} |
| 平台章节 | {counts['chapters']} |
| 知识点节点 | {counts['knowledgePoints']} |
| 语义关系 | {counts['relations']} |
| 平台章节挂接 | {counts['chapterPoints']} |

知识点类型：`{json.dumps(counts['pointTypes'], ensure_ascii=False, sort_keys=True)}`

关系类型：`{json.dumps(counts['relationTypes'], ensure_ascii=False, sort_keys=True)}`

重复显示名：{duplicate_note}。如果显示名相同但 `pointType` 或层级不同，导入器会保留，
不按名称错误合并。

## 导入

前置条件：

1. 目标数据库已执行项目当前 Flyway 迁移，并存在 `course_id={course_id}` 的课程。
2. 目标课程的知识点 ID 与章节 ID 未被其他课程占用。
3. 使用数据库账号运行命令；默认从仓库 `.env` 的 `MYSQL_ROOT_PASSWORD` 取值，也可
   通过环境变量 `MYSQL_PWD` 提供，工具不会打印口令。

先校验数据包并执行 dry-run：

```powershell
python tools/course/cli.py validate --package {pkg}
python tools/course/cli.py import --package {pkg} --port 3306
```

确认无冲突后再写入：

```powershell
python tools/course/cli.py import --package {pkg} --port 3306 --apply
```

导入只新增或更新本数据包中的图谱记录，不删除课程中的其他记录。重复导入使用固定 ID、
关系唯一键和章节挂接唯一键执行幂等更新。

如需导入到另一门已存在的课程，可显式指定目标课程（例如 `--target-course-id 9001`）。
目标课程中的教师归属不会被写入或修改。

## 重新导出

```powershell
python tools/course/cli.py export --course-id {course_id} --output tools/course/fixtures/knowledge-graph/{pkg} --port 3306
```

## 文件

- `course.json`：公开课程元数据。
- `chapters.json`：{counts['chapters']} 个平台章节。
- `knowledge-points.json`：图谱节点、层级、类型、描述和学习参数。
- `relations.json`：先修、相关、包含、章节归属等有向关系及证据说明。
- `chapter-points.json`：平台章节与图谱节点的挂接。
- `manifest.json`：数量、文件 SHA-256、隐私边界和已知问题。

## 隐私与版权边界

数据包不包含教师或学生身份、账号、选课、成绩、AI 对话、教学资源或教材全文。
知识点描述最大允许 {MAX_EVIDENCE_CHARS} 字符，只用于节点释义和短证据。

## 已知边界

- 本包是当前 MySQL 图谱快照，不等于“知识图谱构建流程已完成”或“语义关系全部正确”。
- 数据包不包含教材 DOCX、RAG 文档切片、练习题库、作业、考试或媒体资源。
- 语义关系的证据说明来自现有平台快照，仍需教师按课程口径抽检。
"""


def export_package(
    output: Path,
    *,
    course_id: int = SOURCE_COURSE_ID,
    mysql: str,
    host: str,
    port: int,
    user: str,
    database: str,
    password: str | None,
    package_name: str | None = None,
    generated_at: str | None = None,
) -> dict[str, Any]:
    """从 MySQL 导出指定课程的知识图谱快照数据包。"""
    output = Path(output)
    course_id = int(course_id)
    package_name = package_name or output.name
    connection = {
        "mysql": mysql,
        "host": host,
        "port": port,
        "user": user,
        "database": database,
        "password": password,
    }
    course_sql = f"""
SELECT JSON_OBJECT(
  'id', id,
  'name', name,
  'code', code,
  'description', description,
  'credits', CAST(credits AS DOUBLE),
  'semester', semester,
  'year', year,
  'status', status,
  'approvalStatus', approval_status,
  'category', category,
  'difficulty', difficulty,
  'questionPracticeEnabled', question_practice_enabled
)
FROM courses
WHERE id = {course_id};
"""
    chapter_sql = f"""
SELECT JSON_OBJECT(
  'id', id,
  'courseId', course_id,
  'parentId', parent_id,
  'title', title,
  'content', content,
  'orderIndex', order_index,
  'duration', duration,
  'isPublished', is_published
)
FROM course_chapters
WHERE course_id = {course_id}
ORDER BY COALESCE(parent_id, id), order_index, id;
"""
    point_sql = f"""
SELECT JSON_OBJECT(
  'id', id,
  'courseId', course_id,
  'name', name,
  'description', description,
  'parentId', parent_id,
  'difficultyLevel', difficulty_level,
  'importance', importance,
  'estimatedTime', estimated_time,
  'pointType', point_type,
  'orderIndex', order_index
)
FROM knowledge_points
WHERE course_id = {course_id}
ORDER BY COALESCE(parent_id, id), order_index, id;
"""
    relation_sql = f"""
SELECT JSON_OBJECT(
  'id', r.id,
  'sourceId', r.source_id,
  'targetId', r.target_id,
  'relationType', r.relation_type,
  'rawRelationType', r.raw_relation_type,
  'isQuarantined', r.is_quarantined,
  'strength', CAST(r.strength AS DOUBLE),
  'description', r.description
)
FROM knowledge_point_relations r
JOIN knowledge_points source_point ON source_point.id = r.source_id
JOIN knowledge_points target_point ON target_point.id = r.target_id
WHERE source_point.course_id = {course_id}
  AND target_point.course_id = {course_id}
ORDER BY r.id;
"""
    chapter_point_sql = f"""
SELECT JSON_OBJECT(
  'chapterId', ckp.chapter_id,
  'knowledgePointId', ckp.knowledge_point_id
)
FROM chapter_knowledge_points ckp
JOIN course_chapters chapter_row ON chapter_row.id = ckp.chapter_id
JOIN knowledge_points point_row ON point_row.id = ckp.knowledge_point_id
WHERE chapter_row.course_id = {course_id}
  AND point_row.course_id = {course_id}
ORDER BY ckp.chapter_id, ckp.knowledge_point_id;
"""

    course_rows = _query_json_rows(course_sql, **connection)
    if len(course_rows) != 1:
        raise PackageError(f"课程 {course_id} 不存在，无法导出")
    chapters = _query_json_rows(chapter_sql, **connection)
    points = _query_json_rows(point_sql, **connection)
    relations = _query_json_rows(relation_sql, **connection)
    chapter_points = _query_json_rows(chapter_point_sql, **connection)

    for row in chapters:
        row["isPublished"] = bool(row.get("isPublished"))
    for row in relations:
        row["isQuarantined"] = bool(row.get("isQuarantined"))

    output.mkdir(parents=True, exist_ok=True)
    _write_json(output / "course.json", course_rows[0])
    _write_json(output / "chapters.json", chapters)
    _write_json(output / "knowledge-points.json", points)
    _write_json(output / "relations.json", relations)
    _write_json(output / "chapter-points.json", chapter_points)

    counts = {
        "course": 1,
        "chapters": len(chapters),
        "knowledgePoints": len(points),
        "relations": len(relations),
        "chapterPoints": len(chapter_points),
        "pointTypes": dict(sorted(Counter(row["pointType"] for row in points).items())),
        "relationTypes": dict(
            sorted(Counter(row["relationType"] for row in relations).items())
        ),
        "quarantinedRelations": sum(bool(row["isQuarantined"]) for row in relations),
    }
    duplicate_names = [
        {
            "name": name,
            "ids": [row["id"] for row in points if row["name"] == name],
            "pointTypes": [row["pointType"] for row in points if row["name"] == name],
        }
        for name in sorted(
            point_name
            for point_name, count in Counter(row["name"] for row in points).items()
            if count > 1
        )
    ]
    readme = render_snapshot_readme(course_rows[0], counts, duplicate_names)
    (output / "README.md").write_text(readme, encoding="utf-8", newline="\n")

    manifest = {
        "schema": SCHEMA_VERSION,
        "package": package_name,
        "source": {
            "system": "AI Course Platform",
            "databaseTableSource": "MySQL",
            "courseId": course_id,
            "courseName": course_rows[0]["name"],
            "courseCode": course_rows[0]["code"],
        },
        "generatedAt": generated_at or _now_utc(),
        "generator": GENERATOR_EXPORT,
        "privacy": {
            "containsTeacherOrStudentIdentity": False,
            "containsAccountsOrSessions": False,
            "containsEnrollmentsOrGrades": False,
            "containsAiConversations": False,
            "containsFullTextbookOrTeachingResources": False,
            "maximumEvidenceCharacters": MAX_EVIDENCE_CHARS,
        },
        "counts": counts,
        "files": {
            name: {
                "records": (
                    1
                    if name in ("course.json", "README.md")
                    else counts[
                        {
                            "chapters.json": "chapters",
                            "knowledge-points.json": "knowledgePoints",
                            "relations.json": "relations",
                            "chapter-points.json": "chapterPoints",
                        }[name]
                    ]
                ),
                "sha256": _sha256(output / name),
            }
            for name in CONTENT_FILES
        },
        "knownIssues": (
            [
                {
                    "type": "duplicate-display-name",
                    "details": duplicate_names,
                    "note": "同名节点保留，因为 pointType 与层级语义不同。",
                }
            ]
            if duplicate_names
            else []
        ),
    }
    _write_json(output / "manifest.json", manifest)

    report = validate_package(output)
    if not report["ok"]:
        raise PackageError("导出后校验失败：" + "；".join(report["errors"]))
    return report


def validate_package(package: Path = DEFAULT_PACKAGE) -> dict[str, Any]:
    package = Path(package)
    errors: list[str] = []
    manifest_path = package / "manifest.json"
    if not manifest_path.is_file():
        raise PackageError(f"缺少 {manifest_path}")
    manifest = _read_json(manifest_path)
    payloads: dict[str, Any] = {}
    for name in CONTENT_FILES:
        path = package / name
        if not path.is_file():
            errors.append(f"缺少文件 {name}")
            continue
        expected = manifest.get("files", {}).get(name, {}).get("sha256")
        if expected and _sha256(path) != expected:
            errors.append(f"{name} 的 SHA-256 与 manifest 不一致")

    if errors:
        return {"ok": False, "errors": errors, "counts": {}}

    payloads["course"] = _read_json(package / "course.json")
    payloads["chapters"] = _read_json(package / "chapters.json")
    payloads["points"] = _read_json(package / "knowledge-points.json")
    payloads["relations"] = _read_json(package / "relations.json")
    payloads["chapterPoints"] = _read_json(package / "chapter-points.json")

    course = payloads["course"]
    chapters = payloads["chapters"]
    points = payloads["points"]
    relations = payloads["relations"]
    chapter_points = payloads["chapterPoints"]
    for label, rows in (
        ("chapters", chapters),
        ("knowledge points", points),
        ("relations", relations),
        ("chapter points", chapter_points),
    ):
        if not isinstance(rows, list):
            errors.append(f"{label} 顶层必须是数组")

    if errors:
        return {"ok": False, "errors": errors, "counts": {}}
    if manifest.get("schema") != SCHEMA_VERSION:
        errors.append(f"不支持的数据包 schema：{manifest.get('schema')}")
    # 身份取 manifest（名称=目录名，课程 ID=source.courseId），不写死某一门课
    pkg_name = str(manifest.get("package") or "").strip()
    if pkg_name != package.name:
        errors.append(f"数据包名称与目录名不一致：{pkg_name or '(空)'} != {package.name}")
    src = manifest.get("source") if isinstance(manifest.get("source"), dict) else {}
    pkg_course = src.get("courseId")
    if not isinstance(pkg_course, int) or isinstance(pkg_course, bool):
        errors.append("manifest.source.courseId 缺失或不是整数")
        pkg_course = None
    if pkg_course is not None:
        if course.get("id") != pkg_course:
            errors.append(f"course.json 的课程 ID 与 manifest.source.courseId 不一致：{course.get('id')} != {pkg_course}")
        if any(row.get("courseId") != pkg_course for row in chapters):
            errors.append(f"存在不属于课程 {pkg_course} 的平台章节")
        if any(row.get("courseId") != pkg_course for row in points):
            errors.append(f"存在不属于课程 {pkg_course} 的知识点")

    duplicate_ids = {
        "chapters": _duplicate_values(chapters, "id"),
        "knowledgePoints": _duplicate_values(points, "id"),
        "relations": _duplicate_values(relations, "id"),
    }
    for label, values in duplicate_ids.items():
        if values:
            errors.append(f"{label} 存在重复 ID：{values[:10]}")
    duplicate_relation_keys = _duplicate_pairs(
        relations, ("sourceId", "targetId", "relationType")
    )
    if duplicate_relation_keys:
        errors.append(f"关系三元组重复：{duplicate_relation_keys[:10]}")
    duplicate_links = _duplicate_pairs(chapter_points, ("chapterId", "knowledgePointId"))
    if duplicate_links:
        errors.append(f"章节挂接重复：{duplicate_links[:10]}")

    chapter_ids = {row.get("id") for row in chapters}
    point_ids = {row.get("id") for row in points}
    relation_ids = {row.get("id") for row in relations}
    for chapter in chapters:
        parent_id = chapter.get("parentId")
        if parent_id is not None and parent_id not in chapter_ids:
            errors.append(f"章节 {chapter.get('id')} 的父章节 {parent_id} 不存在")
    for point in points:
        parent_id = point.get("parentId")
        if parent_id is not None and parent_id not in point_ids:
            errors.append(f"知识点 {point.get('id')} 的父节点 {parent_id} 不存在")
        if point.get("pointType") not in POINT_TYPES:
            errors.append(f"知识点 {point.get('id')} 的类型未知：{point.get('pointType')}")
        if not str(point.get("name") or "").strip():
            errors.append(f"知识点 {point.get('id')} 名称为空")
        if not str(point.get("description") or "").strip():
            errors.append(f"知识点 {point.get('id')} 描述为空")
        if len(str(point.get("description") or "")) > MAX_EVIDENCE_CHARS:
            errors.append(f"知识点 {point.get('id')} 描述超过证据长度上限")
    for relation in relations:
        if relation.get("sourceId") not in point_ids:
            errors.append(f"关系 {relation.get('id')} 的源节点不存在")
        if relation.get("targetId") not in point_ids:
            errors.append(f"关系 {relation.get('id')} 的目标节点不存在")
        if relation.get("relationType") not in RELATION_TYPES:
            errors.append(f"关系 {relation.get('id')} 的类型未知")
        if not str(relation.get("description") or "").strip():
            errors.append(f"关系 {relation.get('id')} 证据说明为空")
        if len(str(relation.get("description") or "")) > MAX_EVIDENCE_CHARS:
            errors.append(f"关系 {relation.get('id')} 证据说明超过长度上限")
    for link in chapter_points:
        if link.get("chapterId") not in chapter_ids:
            errors.append(f"章节挂接的章节 {link.get('chapterId')} 不存在")
        if link.get("knowledgePointId") not in point_ids:
            errors.append(f"章节挂接的知识点 {link.get('knowledgePointId')} 不存在")

    chapters_with_links = {row.get("chapterId") for row in chapter_points}
    for chapter_id in sorted(chapter_ids - chapters_with_links, key=str):
        errors.append(f"平台章节 {chapter_id} 没有任何知识点挂接")
    relation_endpoints = {
        endpoint
        for row in relations
        for endpoint in (row.get("sourceId"), row.get("targetId"))
    }
    isolated_points = sorted(point_ids - relation_endpoints, key=str)
    if isolated_points:
        errors.append(f"存在孤立知识点：{isolated_points[:10]}")

    forbidden_found = sorted(
        {
            key
            for payload in payloads.values()
            for key in _walk_keys(payload)
            if _normalise_key(key) in FORBIDDEN_KEYS
        }
    )
    if forbidden_found:
        errors.append(f"数据包包含禁止字段：{forbidden_found}")

    actual_counts = {
        "course": 1,
        "chapters": len(chapters),
        "knowledgePoints": len(points),
        "relations": len(relations),
        "chapterPoints": len(chapter_points),
        "pointTypes": dict(sorted(Counter(row.get("pointType") for row in points).items())),
        "relationTypes": dict(
            sorted(Counter(row.get("relationType") for row in relations).items())
        ),
        "quarantinedRelations": sum(bool(row.get("isQuarantined")) for row in relations),
    }
    manifest_counts = manifest.get("counts", {})
    for key, actual in actual_counts.items():
        if manifest_counts.get(key) != actual:
            errors.append(
                f"manifest 的 {key} 计数不一致：{manifest_counts.get(key)!r} != {actual!r}"
            )
    for name in CONTENT_FILES:
        expected_records = manifest.get("files", {}).get(name, {}).get("records")
        actual_records = {
            "course.json": 1,
            "chapters.json": len(chapters),
            "knowledge-points.json": len(points),
            "relations.json": len(relations),
            "chapter-points.json": len(chapter_points),
            "README.md": 1,
        }[name]
        if expected_records != actual_records:
            errors.append(
                f"manifest 的 {name} 记录数不一致：{expected_records!r} != {actual_records}"
            )

    return {
        "ok": not errors,
        "errors": errors,
        "package": str(package),
        "schema": manifest.get("schema"),
        "sourceCourseId": pkg_course,
        "counts": actual_counts,
        "relationIdCount": len(relation_ids),
    }


def _topological_rows(rows: list[dict[str, Any]]) -> list[dict[str, Any]]:
    by_id = {row["id"]: row for row in rows}
    ordered: list[dict[str, Any]] = []
    visiting: set[int] = set()
    visited: set[int] = set()

    def visit(row: dict[str, Any]) -> None:
        row_id = row["id"]
        if row_id in visited:
            return
        if row_id in visiting:
            raise PackageError(f"父子层级存在环：{row_id}")
        visiting.add(row_id)
        parent_id = row.get("parentId")
        if parent_id is not None:
            parent = by_id.get(parent_id)
            if parent is None:
                raise PackageError(f"节点 {row_id} 的父节点 {parent_id} 不存在")
            visit(parent)
        visiting.remove(row_id)
        visited.add(row_id)
        ordered.append(row)

    for row in sorted(rows, key=lambda item: (item.get("orderIndex", 0), item["id"])):
        visit(row)
    return ordered


def _sql_value(value: Any) -> str:
    if value is None:
        return "NULL"
    if isinstance(value, bool):
        return "1" if value else "0"
    if isinstance(value, (int, float)):
        return str(value)
    text = str(value)
    escaped = (
        text.replace("\\", "\\\\")
        .replace("\0", "\\0")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
        .replace("\x1a", "\\Z")
        .replace("'", "\\'")
    )
    return f"'{escaped}'"


def _insert_rows(
    table: str,
    columns: list[str],
    rows: list[dict[str, Any]],
    update_columns: list[str],
) -> str:
    if not rows:
        return ""
    values = ",\n".join(
        "(" + ", ".join(_sql_value(row.get(column)) for column in columns) + ")"
        for row in rows
    )
    updates = ", ".join(
        f"{column} = VALUES({column})" for column in update_columns
    )
    return (
        f"INSERT INTO {table} ({', '.join(columns)}) VALUES\n{values}\n"
        f"ON DUPLICATE KEY UPDATE {updates};\n"
    )


def build_import_sql(package: Path, target_course_id: int) -> str:
    report = validate_package(package)
    if not report["ok"]:
        raise PackageError("；".join(report["errors"]))
    chapters = _topological_rows(_read_json(Path(package) / "chapters.json"))
    points = _topological_rows(_read_json(Path(package) / "knowledge-points.json"))
    relations = _read_json(Path(package) / "relations.json")
    chapter_points = _read_json(Path(package) / "chapter-points.json")

    for row in chapters:
        row["courseId"] = target_course_id
    for row in points:
        row["courseId"] = target_course_id

    sql = [
        "SET NAMES utf8mb4;",
        "START TRANSACTION;",
        _insert_rows(
            "course_chapters",
            [
                "id",
                "course_id",
                "parent_id",
                "title",
                "content",
                "order_index",
                "duration",
                "is_published",
            ],
            [
                {
                    "id": row["id"],
                    "course_id": row["courseId"],
                    "parent_id": row.get("parentId"),
                    "title": row["title"],
                    "content": row.get("content"),
                    "order_index": row.get("orderIndex"),
                    "duration": row.get("duration"),
                    "is_published": row.get("isPublished"),
                }
                for row in chapters
            ],
            [
                "course_id",
                "parent_id",
                "title",
                "content",
                "order_index",
                "duration",
                "is_published",
            ],
        ),
        _insert_rows(
            "knowledge_points",
            [
                "id",
                "name",
                "description",
                "course_id",
                "parent_id",
                "difficulty_level",
                "importance",
                "estimated_time",
                "point_type",
                "order_index",
            ],
            [
                {
                    "id": row["id"],
                    "name": row["name"],
                    "description": row.get("description"),
                    "course_id": row["courseId"],
                    "parent_id": row.get("parentId"),
                    "difficulty_level": row.get("difficultyLevel"),
                    "importance": row.get("importance"),
                    "estimated_time": row.get("estimatedTime"),
                    "point_type": row.get("pointType"),
                    "order_index": row.get("orderIndex"),
                }
                for row in points
            ],
            [
                "name",
                "description",
                "course_id",
                "parent_id",
                "difficulty_level",
                "importance",
                "estimated_time",
                "point_type",
                "order_index",
            ],
        ),
        _insert_rows(
            "knowledge_point_relations",
            [
                "id",
                "source_id",
                "target_id",
                "relation_type",
                "raw_relation_type",
                "is_quarantined",
                "strength",
                "description",
            ],
            [
                {
                    "id": row["id"],
                    "source_id": row["sourceId"],
                    "target_id": row["targetId"],
                    "relation_type": row["relationType"],
                    "raw_relation_type": row.get("rawRelationType"),
                    "is_quarantined": row.get("isQuarantined"),
                    "strength": row.get("strength"),
                    "description": row.get("description"),
                }
                for row in relations
            ],
            [
                "source_id",
                "target_id",
                "relation_type",
                "raw_relation_type",
                "is_quarantined",
                "strength",
                "description",
            ],
        ),
        _insert_rows(
            "chapter_knowledge_points",
            ["chapter_id", "knowledge_point_id"],
            [
                {
                    "chapter_id": row["chapterId"],
                    "knowledge_point_id": row["knowledgePointId"],
                }
                for row in chapter_points
            ],
            ["chapter_id"],
        ),
        "COMMIT;",
    ]
    return "\n".join(statement for statement in sql if statement)


def _database_counts(target_course_id: int, **connection: Any) -> dict[str, int]:
    sql = f"""
SELECT JSON_OBJECT('chapters', (
  SELECT COUNT(*) FROM course_chapters WHERE course_id = {target_course_id}
), 'knowledgePoints', (
  SELECT COUNT(*) FROM knowledge_points WHERE course_id = {target_course_id}
), 'relations', (
  SELECT COUNT(*)
  FROM knowledge_point_relations r
  JOIN knowledge_points source_point ON source_point.id = r.source_id
  JOIN knowledge_points target_point ON target_point.id = r.target_id
  WHERE source_point.course_id = {target_course_id}
    AND target_point.course_id = {target_course_id}
), 'chapterPoints', (
  SELECT COUNT(*)
  FROM chapter_knowledge_points ckp
  JOIN course_chapters chapter_row ON chapter_row.id = ckp.chapter_id
  JOIN knowledge_points point_row ON point_row.id = ckp.knowledge_point_id
  WHERE chapter_row.course_id = {target_course_id}
    AND point_row.course_id = {target_course_id}
));
"""
    value = _query_one_json(sql, **connection)
    return {key: int(item) for key, item in value.items()}


def database_counts(target_course_id: int, **connection: Any) -> dict[str, int]:
    """返回目标课程在 MySQL 中的图谱记录计数（只读）。"""
    return _database_counts(target_course_id, **connection)


def preflight_import(
    package: Path,
    target_course_id: int,
    **connection: Any,
) -> dict[str, Any]:
    report = validate_package(package)
    if not report["ok"]:
        raise PackageError("；".join(report["errors"]))
    table_rows = _query_json_rows(
        """
SELECT JSON_OBJECT('tableName', table_name)
FROM information_schema.tables
WHERE table_schema = DATABASE()
  AND table_name IN (
    'courses', 'course_chapters', 'knowledge_points',
    'knowledge_point_relations', 'chapter_knowledge_points'
  );
""",
        **connection,
    )
    found_tables = {row["tableName"] for row in table_rows}
    missing_tables = sorted(set(REQUIRED_TABLES) - found_tables)
    if missing_tables:
        raise PackageError(f"目标库缺少表：{missing_tables}")

    course = _query_one_json(
        f"""
SELECT JSON_OBJECT(
  'id', id,
  'name', name,
  'code', code,
  'knowledgePointCount', (
    SELECT COUNT(*) FROM knowledge_points WHERE course_id = courses.id
  )
)
FROM courses
WHERE id = {target_course_id};
""",
        **connection,
    )

    chapters = _read_json(Path(package) / "chapters.json")
    points = _read_json(Path(package) / "knowledge-points.json")
    relations = _read_json(Path(package) / "relations.json")
    chapter_ids = _in_list(row["id"] for row in chapters)
    point_ids = _in_list(row["id"] for row in points)

    existing_chapters = _query_json_rows(
        f"""
SELECT JSON_OBJECT('id', id, 'courseId', course_id)
FROM course_chapters
WHERE id IN {chapter_ids};
""",
        **connection,
    )
    existing_points = _query_json_rows(
        f"""
SELECT JSON_OBJECT('id', id, 'courseId', course_id)
FROM knowledge_points
WHERE id IN {point_ids};
""",
        **connection,
    )
    existing_relations = _query_json_rows(
        f"""
SELECT JSON_OBJECT(
  'id', id,
  'sourceId', source_id,
  'targetId', target_id,
  'relationType', relation_type
)
FROM knowledge_point_relations
WHERE source_id IN {point_ids}
   OR target_id IN {point_ids};
""",
        **connection,
    )

    conflicts: list[str] = []
    for row in existing_chapters:
        if int(row["courseId"]) != target_course_id:
            conflicts.append(
                f"章节 ID {row['id']} 已被课程 {row['courseId']} 使用"
            )
    for row in existing_points:
        if int(row["courseId"]) != target_course_id:
            conflicts.append(
                f"知识点 ID {row['id']} 已被课程 {row['courseId']} 使用"
            )

    expected_by_id = {
        row["id"]: (row["sourceId"], row["targetId"], row["relationType"])
        for row in relations
    }
    expected_by_tuple = {
        (row["sourceId"], row["targetId"], row["relationType"]): row["id"]
        for row in relations
    }
    for row in existing_relations:
        relation_id = row["id"]
        relation_tuple = (
            row["sourceId"],
            row["targetId"],
            row["relationType"],
        )
        if relation_id in expected_by_id and expected_by_id[relation_id] != relation_tuple:
            conflicts.append(f"关系 ID {relation_id} 已存在但端点或类型不同")
        occupied_id = expected_by_tuple.get(relation_tuple)
        if occupied_id is not None and relation_id != occupied_id:
            conflicts.append(
                f"关系三元组 {relation_tuple} 已被关系 ID {relation_id} 占用"
            )

    return {
        "targetCourse": course,
        "existingCounts": _database_counts(target_course_id, **connection),
        "packageCounts": report["counts"],
        "conflicts": conflicts,
        "canApply": not conflicts,
    }


def import_package(
    package: Path,
    target_course_id: int,
    apply: bool,
    **connection: Any,
) -> dict[str, Any]:
    before = preflight_import(package, target_course_id, **connection)
    result = {
        "mode": "apply" if apply else "dry-run",
        "package": str(package),
        "targetCourseId": target_course_id,
        **before,
    }
    if not apply:
        return result
    if not before["canApply"]:
        raise PackageError("导入预检存在冲突：" + "；".join(before["conflicts"]))
    sql = build_import_sql(package, target_course_id)
    _run_mysql(sql, **connection)
    after = _database_counts(target_course_id, **connection)
    result["afterCounts"] = after
    expected = {
        "chapters": int(before["packageCounts"]["chapters"]),
        "knowledgePoints": int(before["packageCounts"]["knowledgePoints"]),
        "relations": int(before["packageCounts"]["relations"]),
        "chapterPoints": int(before["packageCounts"]["chapterPoints"]),
    }
    result["countsMatch"] = after == expected
    if not result["countsMatch"]:
        raise PackageError(
            f"导入后的目标课程计数与数据包不一致：actual={after}, expected={expected}"
        )
    return result


def package_course_id(package: Path) -> int | None:
    """读取数据包声明的课程 ID（manifest.source.courseId）。"""
    manifest_path = Path(package) / "manifest.json"
    if not manifest_path.is_file():
        return None
    manifest = _read_json(manifest_path)
    src = manifest.get("source") if isinstance(manifest.get("source"), dict) else {}
    value = src.get("courseId")
    if isinstance(value, int) and not isinstance(value, bool):
        return value
    return None


def _add_mysql_arguments(parser: argparse.ArgumentParser) -> None:
    parser.add_argument(
        "--mysql",
        default=None,
        help="mysql 客户端路径；默认依次查找 MYSQL_BIN、MySQL 8.0 安装目录和 PATH",
    )
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=DEFAULT_MYSQL_PORT,
                        help=f"MySQL 端口（默认 {DEFAULT_MYSQL_PORT}，本机原生实例）")
    parser.add_argument("--user", default="root")
    parser.add_argument("--database", default="ai_course_platform")
    parser.add_argument("--password-env", default="MYSQL_PWD")
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env")


def connection_from_args(args: argparse.Namespace) -> dict[str, Any]:
    mysql = _mysql_binary(args.mysql)
    password = _read_password(args.env_file, args.password_env)
    return {
        "mysql": mysql,
        "host": args.host,
        "port": args.port,
        "user": args.user,
        "database": args.database,
        "password": password,
    }


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="导出、校验或导入课程知识图谱数据包（默认数据包为 4178《计算机网络》）"
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    export_parser = subparsers.add_parser("export", help="从 MySQL 导出指定课程的数据包")
    export_parser.add_argument("--course-id", type=int, default=SOURCE_COURSE_ID,
                               help=f"要导出的课程 ID（默认 {SOURCE_COURSE_ID}）")
    export_parser.add_argument("--output", type=Path, default=None,
                               help="输出目录；默认课程目录名即数据包名")
    export_parser.add_argument("--package-name", default=None,
                               help="manifest.package；默认取输出目录名")
    _add_mysql_arguments(export_parser)

    validate_parser = subparsers.add_parser("validate", help="离线校验数据包")
    validate_parser.add_argument("--package", type=Path, default=DEFAULT_PACKAGE)

    import_parser = subparsers.add_parser(
        "import", help="预检并导入数据包；默认只执行 dry-run"
    )
    import_parser.add_argument("--package", type=Path, default=DEFAULT_PACKAGE)
    import_parser.add_argument("--target-course-id", type=int, default=None,
                               help="目标课程 ID；默认取数据包 manifest.source.courseId")
    import_parser.add_argument(
        "--apply",
        action="store_true",
        help="显式写入数据库；省略时只做 dry-run",
    )
    _add_mysql_arguments(import_parser)
    return parser


def main(argv: list[str] | None = None) -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if hasattr(sys.stderr, "reconfigure"):
        sys.stderr.reconfigure(encoding="utf-8")
    args = build_parser().parse_args(argv)
    try:
        if args.command == "validate":
            result = validate_package(args.package)
            print(json.dumps(result, ensure_ascii=False, indent=2))
            return 0 if result["ok"] else 1
        if args.command == "export":
            output = args.output
            if output is None:
                if args.course_id != SOURCE_COURSE_ID:
                    print(
                        f"ERROR: 导出课程 {args.course_id} 必须显式指定 --output（避免覆盖已有数据包）",
                        file=sys.stderr,
                    )
                    return 2
                output = DEFAULT_PACKAGE
            connection = connection_from_args(args)
            result = export_package(
                output,
                course_id=args.course_id,
                package_name=args.package_name,
                **connection,
            )
            print(json.dumps(result, ensure_ascii=False, indent=2))
            return 0
        if args.command == "import":
            target = args.target_course_id
            if target is None:
                target = package_course_id(args.package)
            if target is None:
                print("ERROR: 数据包未声明课程 ID，请用 --target-course-id 指定", file=sys.stderr)
                return 2
            connection = connection_from_args(args)
            result = import_package(
                args.package,
                target,
                args.apply,
                **connection,
            )
            print(json.dumps(result, ensure_ascii=False, indent=2))
            return 0 if result.get("canApply", True) else 2
    except PackageError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1
    return 1


if __name__ == "__main__":
    raise SystemExit(main())