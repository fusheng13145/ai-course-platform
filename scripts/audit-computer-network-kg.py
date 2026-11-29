#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""《计算机网络》课程知识图谱数据资产盘点（严格只读）。

本脚本用于教师验收前的三类资产对账：

1. 权威 DOCX：核对 9 章、节标题和正文证据；
2. 平台 MySQL：核对课程 4178 的章节、知识点、关系、隔离边和映射；
3. 独立图谱 ZIP：核对章节目录、层次树和现有章节子图覆盖。

安全边界：
  * 数据库目标固定为回环地址、端口 3307、库 ai_course_platform、课程 4178；
  * MySQL 只允许执行单条 SELECT，任何写语句在启动子进程前即被拒绝；
  * 口令只经 MYSQL_PWD 子进程环境传递，不写命令行参数和报告；
  * 默认没有数据库就失败；``--offline`` 才允许只盘点教材和独立图谱资产；
  * 本脚本不调用导入接口，不写 MySQL/Neo4j，不修改前端。

典型用法::

    $env:MYSQL_PWD = '<从安全位置注入>'
    python scripts/audit-computer-network-kg.py \
      --textbook-zip "D:/资料/DeepSeek-RAG-Chatbot-main.zip" \
      --textbook-member "DeepSeek-RAG-Chatbot-main/temp/计算机网络第八版.docx" \
      --output-dir data/kg-audit/computer-network/course-4178

只核对本地资产::

    python scripts/audit-computer-network-kg.py --offline \
      --textbook-zip "D:/资料/DeepSeek-RAG-Chatbot-main.zip" \
      --output-dir data/kg-audit/computer-network/local
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import importlib.util
import ipaddress
import json
import os
import re
import subprocess
import sys
import unicodedata
import zipfile
from collections import Counter, defaultdict
from difflib import SequenceMatcher
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Tuple


ROOT = Path(__file__).resolve().parents[1]
SCHEMA_VERSION = 1
DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 3307
DEFAULT_DATABASE = "ai_course_platform"
DEFAULT_COURSE_ID = 4178
DEFAULT_COURSE_NAME = "计算机网络"
DEFAULT_EXPECTED_CHAPTERS = 9
DEFAULT_MYSQL = Path(r"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe")

ALLOWED_HOSTS = {"127.0.0.1", "::1", "localhost"}
ALLOWED_RELATION_TYPES = {
    "PREREQUISITE",
    "RELATED",
    "FOLLOW_UP",
    "CONTAINS",
    "CONTAINS_CHAPTER",
    "BELONGS_TO",
}
DIRECTION_SENSITIVE_TYPES = {"PREREQUISITE", "FOLLOW_UP", "CONTAINS", "BELONGS_TO"}
PROMOTED_PREDICATES = {"依赖", "需要"}
CHAPTER_ROOT_RE = re.compile(r"^\s*第\s*([一二三四五六七八九十百零〇两\d]{1,4})\s*章")
LEADING_NUMBER_RE = re.compile(r"^\s*(?:第\s*)?(\d{1,2})(?:\s*章|\.|\s|$)")
RAW_NUMBER_RE = re.compile(r"^\s*第\s*([一二三四五六七八九十百零〇两\d]{1,4})\s*章")
NUMERIC_SECTION_RE = re.compile(
    r"^[\t \u3000]*(?P<chapter>\d{1,2})\.(?P<section>\d{1,2})"
    r"(?!\.\d)[\t \u3000]+(?P<title>[^\r\n]{1,80}?)[\t \u3000]*$",
    re.MULTILINE,
)
CHINESE_SECTION_RE = re.compile(
    r"^[\t \u3000]*第[\t \u3000]*"
    r"(?P<section>[一二三四五六七八九十百零〇两\d]{1,4})"
    r"[\t \u3000]*节[\t \u3000]*(?P<title>[^\r\n]{0,80}?)[\t \u3000]*$",
    re.MULTILINE,
)
MEASUREMENT_TITLE_RE = re.compile(
    r"^(?:\d+(?:\.\d+)?)?(?:bit/s|gbit/s|mbit/s|kbit/s|ghz|mhz|khz|hz|dbm|db"
    r"|km|cm|mm|ms|us|ns|s)$",
    re.IGNORECASE,
)

REQUIRED_COLUMNS = {
    "courses": {"id", "name"},
    "course_chapters": {
        "id",
        "course_id",
        "parent_id",
        "title",
        "order_index",
        "is_published",
    },
    "knowledge_points": {
        "id",
        "name",
        "description",
        "course_id",
        "parent_id",
        "point_type",
        "order_index",
    },
    "knowledge_point_relations": {
        "id",
        "source_id",
        "target_id",
        "relation_type",
        "raw_relation_type",
        "is_quarantined",
        "strength",
        "description",
    },
    "chapter_knowledge_points": {"id", "chapter_id", "knowledge_point_id"},
}


class AuditError(RuntimeError):
    """可读的审计失败，不承载口令或 SQL 参数。"""


def now_utc() -> str:
    from datetime import datetime, timezone

    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def as_int(value: Any, default: int = 0) -> int:
    try:
        return int(value)
    except (TypeError, ValueError):
        return default


def as_bool(value: Any) -> bool:
    if isinstance(value, bool):
        return value
    if value is None:
        return False
    return str(value).strip().lower() in {"1", "true", "yes"}


def clean_text(value: Any) -> str:
    return "" if value is None else str(value).strip()


def compact_text(value: Any) -> str:
    text = unicodedata.normalize("NFKC", clean_text(value)).casefold()
    return re.sub(r"\s+", "", text)


def cn_number_to_int(value: str) -> Optional[int]:
    raw = clean_text(value)
    if not raw:
        return None
    if raw.isdigit():
        return int(raw)
    digits = {
        "零": 0,
        "〇": 0,
        "一": 1,
        "二": 2,
        "两": 2,
        "三": 3,
        "四": 4,
        "五": 5,
        "六": 6,
        "七": 7,
        "八": 8,
        "九": 9,
    }
    if raw == "十":
        return 10
    if "十" in raw:
        left, _, right = raw.partition("十")
        tens = digits.get(left, 1) if left else 1
        ones = digits.get(right, 0) if right else 0
        return tens * 10 + ones
    if len(raw) == 1 and raw in digits:
        return digits[raw]
    return None


def chapter_number(value: Any) -> Optional[int]:
    text = clean_text(value)
    match = RAW_NUMBER_RE.match(text)
    if match:
        return cn_number_to_int(match.group(1))
    match = LEADING_NUMBER_RE.match(text)
    if match:
        return int(match.group(1))
    return None


def normalize_title(value: Any) -> str:
    text = unicodedata.normalize("NFKC", clean_text(value))
    text = re.sub(r"^\s*第\s*[一二三四五六七八九十百零〇两\d]{1,4}\s*章\s*", "", text)
    text = re.sub(r"^\s*(?:Chapter\s*)?\d{1,2}\s*[\.\-、:]?\s*", "", text, flags=re.I)
    text = re.sub(r"\s+", "", text)
    text = re.sub(r"[\t \u3000·•…_.—\-—–/\\|（）()【】\[\]《》<>]+", "", text)
    text = re.sub(r"\d{1,4}\s*页?$", "", text)
    return text.casefold()


def title_similarity(left: Any, right: Any) -> float:
    a = normalize_title(left)
    b = normalize_title(right)
    if not a or not b:
        return 0.0
    if a == b:
        return 1.0
    if min(len(a), len(b)) >= 2 and (a in b or b in a):
        return 0.92
    return SequenceMatcher(None, a, b).ratio()


def clean_section_title(value: Any) -> str:
    text = re.sub(r"[\t \u3000]+", " ", clean_text(value))
    text = re.sub(r"\s*扫一扫\s*$", "", text)
    text = re.sub(r"(?<=[\u3400-\u9fff])\s+(?=[\u3400-\u9fff])", "", text)
    return clean_text(text)


def is_measurement_title(value: str) -> bool:
    return bool(MEASUREMENT_TITLE_RE.fullmatch(re.sub(r"[\t \u3000]+", "", value)))


def find_section_headings(body: str, expected_chapter: Optional[int]) -> List[Dict[str, Any]]:
    """识别章正文中的节标题，优先采用教材实际使用的 ``X.Y`` 编号。"""

    numeric: List[Dict[str, Any]] = []
    for match in NUMERIC_SECTION_RE.finditer(body):
        chapter = int(match.group("chapter"))
        if expected_chapter is not None and chapter != expected_chapter:
            continue
        title = clean_section_title(match.group("title"))
        cjk_chars = len(re.findall(r"[\u3400-\u9fff]", title))
        ascii_letters = len(re.findall(r"[A-Za-z]", title))
        if is_measurement_title(title) or (cjk_chars < 2 and ascii_letters < 3):
            continue
        numeric.append(
            {
                "section_label": f"{chapter}.{int(match.group('section'))}",
                "section_title": title,
                "relative_start": match.start(),
            }
        )
    if numeric:
        return numeric

    return [
        {
            "section_label": f"第{match.group('section')}节",
            "section_title": clean_section_title(match.group("title")),
            "relative_start": match.start(),
        }
        for match in CHINESE_SECTION_RE.finditer(body)
    ]


def is_loopback_host(host: str) -> bool:
    candidate = cleaner_host = (host or "").strip().strip("[]").lower()
    del cleaner_host
    if candidate == "localhost":
        return True
    try:
        return ipaddress.ip_address(candidate).is_loopback
    except ValueError:
        return False


def validate_database_target(
    host: str,
    port: int,
    database: str,
    course_id: int,
) -> None:
    """固定本次审计的安全边界，避免误连 3306 或其他库。"""

    if not is_loopback_host(host) or host.strip().lower() not in ALLOWED_HOSTS:
        raise AuditError(f"拒绝连接非回环目标：{host}")
    if int(port) != DEFAULT_PORT:
        raise AuditError(f"拒绝连接端口 {port}；本次审计只允许 {DEFAULT_PORT}")
    if database != DEFAULT_DATABASE:
        raise AuditError(f"拒绝连接数据库 {database!r}；本次审计只允许 {DEFAULT_DATABASE!r}")
    if int(course_id) != DEFAULT_COURSE_ID:
        raise AuditError(f"拒绝盘点课程 {course_id}；本次审计只允许 {DEFAULT_COURSE_ID}")


class ReadOnlyMySql:
    """通过 mysql CLI 执行单条 SELECT；口令只进入子进程环境。"""

    def __init__(
        self,
        mysql: str,
        host: str,
        port: int,
        user: str,
        database: str,
        password: str,
        timeout: int = 30,
    ) -> None:
        validate_database_target(host, port, database, DEFAULT_COURSE_ID)
        self.mysql = mysql
        self.host = host
        self.port = str(port)
        self.user = user
        self.database = database
        self._password = password
        self.timeout = timeout

    @staticmethod
    def _validate_sql(sql: str) -> str:
        statement = sql.strip()
        while statement.endswith(";"):
            statement = statement[:-1].rstrip()
        if not re.match(r"(?is)^SELECT\b", statement):
            head = statement.split(None, 1)[0].upper() if statement else "<empty>"
            raise AuditError(f"拒绝执行非只读语句：{head}")
        if ";" in statement:
            raise AuditError("拒绝执行多语句 SQL")
        return statement

    def query(self, sql: str) -> List[List[str]]:
        statement = self._validate_sql(sql)
        cmd = [
            self.mysql,
            f"--host={self.host}",
            f"--port={self.port}",
            f"--user={self.user}",
            f"--database={self.database}",
            "--batch",
            "--raw",
            "--skip-column-names",
            "--default-character-set=utf8mb4",
            "--execute",
            statement,
        ]
        env = os.environ.copy()
        if self._password:
            env["MYSQL_PWD"] = self._password
        try:
            proc = subprocess.run(
                cmd,
                capture_output=True,
                text=True,
                encoding="utf-8",
                errors="replace",
                env=env,
                timeout=self.timeout,
            )
        except FileNotFoundError as exc:
            raise AuditError(f"找不到 mysql 客户端：{self.mysql}") from exc
        except subprocess.TimeoutExpired as exc:
            raise AuditError(f"MySQL 只读查询超时（{self.timeout}s）") from exc

        if proc.returncode != 0:
            error = (proc.stderr or "").strip()
            if self._password:
                error = error.replace(self._password, "[REDACTED]")
            raise AuditError(f"MySQL 只读查询失败（退出码 {proc.returncode}）：{error[:500]}")
        return [line.split("\t") for line in proc.stdout.splitlines() if line != ""]

    def json_objects(self, sql: str) -> List[Dict[str, Any]]:
        rows: List[Dict[str, Any]] = []
        for line in self.query(sql):
            raw = line[0] if len(line) == 1 else "\t".join(line)
            try:
                value = json.loads(raw)
            except json.JSONDecodeError as exc:
                raise AuditError("MySQL JSON_OBJECT 返回无法解析") from exc
            if value is None:
                continue
            if not isinstance(value, dict):
                raise AuditError("MySQL 查询未返回 JSON 对象")
            rows.append(value)
        return rows


def load_ingest_module():
    path = ROOT / "scripts" / "ingest-textbook-deepgraph.py"
    spec = importlib.util.spec_from_file_location("_kg_ingest_textbook", path)
    if spec is None or spec.loader is None:
        raise AuditError(f"无法加载教材解析器：{path}")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


def select_textbook_member(archive: zipfile.ZipFile, requested: str = "") -> str:
    names = [item.filename for item in archive.infolist() if item.filename.lower().endswith(".docx")]
    if requested:
        if requested not in names:
            raise AuditError(f"ZIP 中不存在指定 DOCX：{requested}")
        return requested
    candidates = [
        name
        for name in names
        if "计算机网络" in name and ("谢希仁" in name or "第八版" in name)
    ]
    if len(candidates) != 1:
        raise AuditError(
            f"无法唯一选择权威 DOCX，候选数={len(candidates)}；请使用 --textbook-member 指定"
        )
    return candidates[0]


def build_textbook_inventory(
    zip_path: Path,
    member: str = "",
    expected_chapters: int = DEFAULT_EXPECTED_CHAPTERS,
) -> Tuple[Dict[str, Any], List[Dict[str, Any]]]:
    if not zip_path.is_file():
        raise AuditError(f"教材 ZIP 不存在：{zip_path}")
    ingest = load_ingest_module()
    archive_hash = sha256_bytes(zip_path.read_bytes())
    with zipfile.ZipFile(zip_path) as archive:
        selected = select_textbook_member(archive, member)
        info = archive.getinfo(selected)
        raw = archive.read(selected)
    inventory = ingest.inspect_textbook_bytes(raw, Path(selected).name)
    ingest.validate_inventory(inventory, expected_chapters=expected_chapters)
    paragraphs, extracted = ingest.extract_ooxml_paragraphs_bytes(raw)
    text = ingest.normalize_text(extracted)
    selected_chapters = sorted(inventory["chapters"], key=lambda item: item["selected_start"])
    occurrences = inventory["chapter_occurrences"]
    chapters: List[Dict[str, Any]] = []
    for index, item in enumerate(selected_chapters):
        start = as_int(item["selected_start"])
        selected_occurrence = next(
            (
                occurrence
                for occurrence in occurrences
                if occurrence.get("label") == item["label"]
                and as_int(occurrence.get("start")) == start
            ),
            None,
        )
        end = (
            as_int(selected_occurrence.get("end"))
            if selected_occurrence
            else (
                as_int(selected_chapters[index + 1]["selected_start"])
                if index + 1 < len(selected_chapters)
                else len(text)
            )
        )
        body = text[start:end]
        section_headings = find_section_headings(body, chapter_number(item["label"]))
        sections: List[Dict[str, Any]] = []
        for section_index, heading in enumerate(section_headings):
            section_start = start + as_int(heading["relative_start"])
            section_end = (
                start + as_int(section_headings[section_index + 1]["relative_start"])
                if section_index + 1 < len(section_headings)
                else end
            )
            sections.append(
                {
                    "section_label": heading["section_label"],
                    "section_title": heading["section_title"],
                    "absolute_start": section_start,
                    "absolute_end": section_end,
                    "body_chars": section_end - section_start,
                }
            )
        chapters.append(
            {
                "chapter_label": item["label"],
                "chapter_number": chapter_number(item["label"]),
                "chapter_title": item["selected_title"],
                "occurrence_count": item["occurrence_count"],
                "selected_occurrence": item["selected_occurrence"],
                "absolute_start": start,
                "absolute_end": end,
                "body_chars": len(body),
                "section_count": len(sections),
                "sections": sections,
                "_body": body,
            }
        )

    inventory = dict(inventory)
    inventory.update(
        {
            "path": f"{zip_path}!{selected}",
            "source_zip": str(zip_path),
            "source_zip_sha256": archive_hash,
            "source_member": selected,
            "source_member_uncompressed_size": info.file_size,
            "paragraphs_reextracted": len(paragraphs),
            "normalized_text_chars": len(text),
            "chapters_with_sections": [
                {key: value for key, value in chapter.items() if key != "_body"}
                for chapter in chapters
            ],
        }
    )
    return inventory, chapters


def inspect_standalone_assets(zip_path: Path) -> Dict[str, Any]:
    """盘点 ZIP 中与本教材相关的章节目录、层次树和章节子图。"""

    with zipfile.ZipFile(zip_path) as archive:
        names = [
            item.filename
            for item in archive.infolist()
            if "/graph_data/" in item.filename
            and "计算机网络" in item.filename
            and item.filename.lower().endswith(".json")
        ]
        files: List[Dict[str, Any]] = []
        hierarchy: Dict[str, Any] = {}
        chapter_catalog: Dict[str, Any] = {}
        seen_chapters: set[int] = set()

        def walk_tree(node: Dict[str, Any], depth: int = 0) -> Tuple[int, int]:
            count = 1
            max_depth = depth
            for child in node.get("children") or []:
                if isinstance(child, dict):
                    child_count, child_depth = walk_tree(child, depth + 1)
                    count += child_count
                    max_depth = max(max_depth, child_depth)
            return count, max_depth

        for name in names:
            raw = archive.read(name)
            record: Dict[str, Any] = {
                "member": name,
                "file_name": Path(name).name,
                "size_bytes": len(raw),
                "sha256": sha256_bytes(raw),
            }
            try:
                payload = json.loads(raw.decode("utf-8-sig"))
            except (UnicodeDecodeError, json.JSONDecodeError) as exc:
                record.update({"kind": "invalid_json", "error": str(exc)[:200]})
                files.append(record)
                continue

            if name.endswith("_hierarchical.json") and isinstance(payload, dict):
                node_count, max_depth = walk_tree(payload)
                roots = [
                    clean_text(child.get("name"))
                    for child in payload.get("children") or []
                    if isinstance(child, dict)
                ]
                chapter_roots = [value for value in roots if CHAPTER_ROOT_RE.match(value)]
                hierarchy = {
                    "member": name,
                    "node_count": node_count,
                    "root_count": len(roots),
                    "chapter_root_count": len(chapter_roots),
                    "chapter_roots": chapter_roots,
                    "max_depth": max_depth,
                    "top_level_names": roots,
                }
                record.update({"kind": "hierarchical", "node_count": node_count})
            elif name.endswith("_chapters.json") and isinstance(payload, dict):
                keys = list(payload.keys())
                chapter_keys = [value for value in keys if CHAPTER_ROOT_RE.match(str(value))]
                chapter_catalog = {
                    "member": name,
                    "entry_count": len(payload),
                    "chapter_entry_count": len(chapter_keys),
                    "entry_names": [str(value) for value in keys],
                }
                record.update({"kind": "chapter_catalog", "entry_count": len(payload)})
            elif "_kg_" in name and isinstance(payload, dict):
                nodes = payload.get("nodes") or []
                links = payload.get("links") or []
                label = name.rsplit("_kg_", 1)[-1].removesuffix(".json")
                number = chapter_number(label)
                if number is None:
                    match = re.match(r"^\s*(\d{1,2})\.", label)
                    if match:
                        number = int(match.group(1))
                if number is not None:
                    seen_chapters.add(number)
                record.update(
                    {
                        "kind": "section_graph",
                        "label": label,
                        "chapter_number": number,
                        "node_count": len(nodes),
                        "link_count": len(links),
                    }
                )
            elif name.endswith(".docx.json") and isinstance(payload, dict):
                node_count, max_depth = walk_tree(payload)
                record.update(
                    {
                        "kind": "base_tree",
                        "node_count": node_count,
                        "max_depth": max_depth,
                    }
                )
            else:
                record.update({"kind": "other_json"})
            files.append(record)

    expected = set(range(1, DEFAULT_EXPECTED_CHAPTERS + 1))
    section_graphs = [item for item in files if item.get("kind") == "section_graph"]
    return {
        "zip_path": str(zip_path),
        "file_count": len(files),
        "hierarchy": hierarchy,
        "chapter_catalog": chapter_catalog,
        "section_graph_file_count": len(section_graphs),
        "section_graph_declared_nodes_total": sum(as_int(item.get("node_count")) for item in section_graphs),
        "section_graph_declared_links_total": sum(as_int(item.get("link_count")) for item in section_graphs),
        "section_graph_chapters": sorted(seen_chapters),
        "missing_section_graph_chapters": sorted(expected - seen_chapters),
        "files": files,
        "note": "声明节点/边按文件求和，各子图可能重叠，不能当作去重后的唯一图谱规模。",
    }


def inspect_database(conn: ReadOnlyMySql, course_id: int) -> Dict[str, Any]:
    meta_rows = conn.json_objects(
        "SELECT JSON_OBJECT("
        "'port', @@port, 'database', DATABASE(), 'mysql_version', VERSION(), "
        "'server_uuid', @@server_uuid) AS row_json"
    )
    if not meta_rows:
        raise AuditError("数据库门禁未返回元数据")
    metadata = meta_rows[0]
    if as_int(metadata.get("port")) != DEFAULT_PORT:
        raise AuditError(f"数据库实际端口为 {metadata.get('port')}，不是 {DEFAULT_PORT}")
    if clean_text(metadata.get("database")) != DEFAULT_DATABASE:
        raise AuditError(f"数据库实际为 {metadata.get('database')!r}，不是 {DEFAULT_DATABASE!r}")

    course_rows = conn.json_objects(
        "SELECT JSON_OBJECT('id', id, 'name', name) AS row_json "
        f"FROM courses WHERE id = {int(course_id)}"
    )
    if len(course_rows) != 1:
        raise AuditError(f"课程 {course_id} 不存在或返回 {len(course_rows)} 行")
    course = course_rows[0]
    if clean_text(course.get("name")) != DEFAULT_COURSE_NAME:
        raise AuditError(
            f"课程 {course_id} 名称为 {course.get('name')!r}，不是 {DEFAULT_COURSE_NAME!r}"
        )

    column_rows = conn.json_objects(
        "SELECT JSON_OBJECT('table_name', TABLE_NAME, 'column_name', COLUMN_NAME) AS row_json "
        "FROM information_schema.COLUMNS "
        "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN "
        "('courses','course_chapters','knowledge_points',"
        "'knowledge_point_relations','chapter_knowledge_points')"
    )
    actual: Dict[str, set[str]] = defaultdict(set)
    for row in column_rows:
        actual[clean_text(row.get("table_name"))].add(clean_text(row.get("column_name")))
    missing = {
        table: sorted(columns - actual[table])
        for table, columns in REQUIRED_COLUMNS.items()
        if columns - actual[table]
    }
    if missing:
        detail = "; ".join(f"{table}: {', '.join(columns)}" for table, columns in missing.items())
        raise AuditError(f"数据库缺必需表/列：{detail}")

    chapters = conn.json_objects(
        "SELECT JSON_OBJECT("
        "'id', c.id, 'course_id', c.course_id, 'parent_id', c.parent_id, "
        "'title', c.title, 'order_index', c.order_index, 'duration', c.duration, "
        "'is_published', c.is_published) AS row_json "
        "FROM course_chapters c "
        f"WHERE c.course_id = {int(course_id)} ORDER BY c.order_index, c.id"
    )
    points = conn.json_objects(
        "SELECT JSON_OBJECT("
        "'id', k.id, 'name', k.name, 'description', k.description, "
        "'course_id', k.course_id, 'parent_id', k.parent_id, "
        "'difficulty_level', k.difficulty_level, 'importance', k.importance, "
        "'estimated_time', k.estimated_time, 'point_type', k.point_type, "
        "'order_index', k.order_index) AS row_json "
        "FROM knowledge_points k "
        f"WHERE k.course_id = {int(course_id)} ORDER BY k.order_index, k.id"
    )
    relations = conn.json_objects(
        "SELECT JSON_OBJECT("
        "'id', r.id, 'source_id', r.source_id, 'target_id', r.target_id, "
        "'source_name', s.name, 'source_course_id', s.course_id, "
        "'target_name', t.name, 'target_course_id', t.course_id, "
        "'relation_type', r.relation_type, 'raw_relation_type', r.raw_relation_type, "
        "'is_quarantined', r.is_quarantined, 'strength', r.strength, "
        "'description', r.description, 'created_at', r.created_at) AS row_json "
        "FROM knowledge_point_relations r "
        "LEFT JOIN knowledge_points s ON s.id = r.source_id "
        "LEFT JOIN knowledge_points t ON t.id = r.target_id "
        f"WHERE s.course_id = {int(course_id)} OR t.course_id = {int(course_id)} "
        "ORDER BY r.id"
    )
    links = conn.json_objects(
        "SELECT JSON_OBJECT("
        "'id', ckp.id, 'chapter_id', ckp.chapter_id, 'chapter_title', c.title, "
        "'chapter_course_id', c.course_id, 'knowledge_point_id', ckp.knowledge_point_id, "
        "'knowledge_point_name', k.name, 'knowledge_point_course_id', k.course_id) AS row_json "
        "FROM chapter_knowledge_points ckp "
        "JOIN course_chapters c ON c.id = ckp.chapter_id "
        "JOIN knowledge_points k ON k.id = ckp.knowledge_point_id "
        f"WHERE c.course_id = {int(course_id)} OR k.course_id = {int(course_id)} "
        "ORDER BY c.order_index, ckp.id"
    )
    return {
        "status": "audited",
        "metadata": metadata,
        "course": course,
        "chapters": chapters,
        "points": points,
        "relations": relations,
        "chapter_point_links": links,
    }


def add_hierarchy(
    rows: Sequence[Dict[str, Any]],
    id_key: str,
    parent_key: str,
) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    """返回补全 depth/层级状态的副本，以及父链异常。"""

    by_id = {as_int(row.get(id_key)): dict(row) for row in rows}
    issues: List[Dict[str, Any]] = []
    for row in by_id.values():
        point_id = as_int(row.get(id_key))
        parent_id = as_int(row.get(parent_key))
        chain: List[int] = []
        seen = {point_id}
        status = "ROOT" if parent_id in {0, point_id} else "OK"
        cursor = parent_id
        while cursor not in {0, None}:
            if cursor == point_id:
                status = "CYCLE"
                issues.append(
                    {"code": "CYCLE", "id": point_id, "parent_id": parent_id, "chain": chain + [cursor]}
                )
                break
            if cursor in seen:
                status = "CYCLE"
                issues.append(
                    {"code": "CYCLE", "id": point_id, "parent_id": parent_id, "chain": chain + [cursor]}
                )
                break
            if cursor not in by_id:
                status = "MISSING_PARENT"
                issues.append(
                    {"code": "MISSING_PARENT", "id": point_id, "parent_id": parent_id, "chain": chain + [cursor]}
                )
                break
            seen.add(cursor)
            chain.append(cursor)
            cursor = as_int(by_id[cursor].get(parent_key))

        row["depth"] = len(chain) if status in {"OK", "ROOT"} else -1
        row["hierarchy_status"] = status
        row["ancestor_ids"] = chain
        row["ancestor_names"] = [
            clean_text(by_id[item].get("name") or by_id[item].get("title"))
            for item in chain
            if item in by_id
        ]
    return list(by_id.values()), issues


def build_chapter_mapping(
    textbook_chapters: Sequence[Dict[str, Any]],
    platform_chapters: Sequence[Dict[str, Any]],
) -> Tuple[List[Dict[str, Any]], Dict[int, Optional[Dict[str, Any]]]]:
    """给出教材章到平台章的可复核建议，不把低置信度猜测当事实。"""

    candidates = [
        row
        for row in platform_chapters
        if as_int(row.get("depth")) == 0 and as_int(row.get("course_id")) == DEFAULT_COURSE_ID
    ]
    mappings: List[Dict[str, Any]] = []
    selected: Dict[int, Optional[Dict[str, Any]]] = {}
    for textbook in textbook_chapters:
        t_number = as_int(textbook.get("chapter_number"))
        t_title = clean_text(textbook.get("chapter_title"))
        scored: List[Tuple[float, Dict[str, Any]]] = []
        for platform in candidates:
            p_number = chapter_number(platform.get("title"))
            similarity = title_similarity(t_title, platform.get("title"))
            score = similarity * 0.6
            reasons: List[str] = []
            if t_number is not None and t_number == p_number:
                score += 0.40
                reasons.append("章号一致")
            a = normalize_title(t_title)
            b = normalize_title(platform.get("title"))
            if a and b and (a in b or b in a):
                score += 0.10
                reasons.append("标题包含")
            scored.append((round(score, 3), dict(platform, _score=score, _reasons=reasons)))
        scored.sort(key=lambda item: (-item[0], as_int(item[1].get("order_index")), as_int(item[1].get("id"))))
        best_score, best = (scored[0] if scored else (0.0, {}))
        second_score = scored[1][0] if len(scored) > 1 else 0.0
        if not best or best_score < 0.55:
            status = "UNMAPPED"
            best = {}
        elif best_score - second_score < 0.08:
            status = "AMBIGUOUS"
        else:
            exact = normalize_title(t_title) == normalize_title(best.get("title"))
            same_number = t_number == chapter_number(best.get("title"))
            status = "EXACT_TITLE" if exact else ("NUMBER_AND_TITLE" if same_number else "FUZZY")
        if status in {"EXACT_TITLE", "NUMBER_AND_TITLE", "FUZZY"}:
            selected[t_number or -1] = best
        else:
            selected[t_number or -1] = None
        mappings.append(
            {
                "textbook_chapter_number": t_number,
                "textbook_chapter_label": textbook.get("chapter_label"),
                "textbook_chapter_title": t_title,
                "textbook_body_chars": textbook.get("body_chars"),
                "textbook_section_count": textbook.get("section_count"),
                "platform_chapter_id": best.get("id"),
                "platform_chapter_title": clean_text(best.get("title")),
                "mapping_status": status,
                "mapping_score": best_score,
                "runner_up_score": second_score,
                "reasons": "、".join(best.get("_reasons", [])),
                "requires_teacher_confirmation": status in {"FUZZY", "AMBIGUOUS", "UNMAPPED"},
            }
        )
    return mappings, selected


def locate_in_section(
    absolute_offset: int,
    sections: Sequence[Dict[str, Any]],
) -> Optional[Dict[str, Any]]:
    for section in sections:
        if as_int(section["absolute_start"]) <= absolute_offset < as_int(section["absolute_end"]):
            return section
    return None


def point_evidence(
    point_name: str,
    textbook_chapters: Sequence[Dict[str, Any]],
) -> Dict[str, Any]:
    term = re.sub(r"\s+", "", unicodedata.normalize("NFKC", clean_text(point_name))).casefold()
    if not term:
        return {"evidence_status": "EMPTY_POINT_NAME", "match_count": 0}
    matches: List[Dict[str, Any]] = []
    for chapter in textbook_chapters:
        body = chapter["_body"]
        normalized_chars: List[str] = []
        offsets: List[int] = []
        for index, char in enumerate(body):
            if not char.isspace():
                normalized_chars.append(unicodedata.normalize("NFKC", char).casefold())
                offsets.append(index)
        searchable = "".join(normalized_chars)
        start = 0
        while True:
            found = searchable.find(term, start)
            if found < 0:
                break
            original_offset = offsets[found]
            absolute = as_int(chapter["absolute_start"]) + original_offset
            section = locate_in_section(absolute, chapter["sections"])
            snippet_start = max(0, original_offset - 60)
            snippet_end = min(len(body), original_offset + len(point_name) + 90)
            matches.append(
                {
                    "textbook_chapter_number": chapter["chapter_number"],
                    "textbook_chapter_title": chapter["chapter_title"],
                    "textbook_section_label": section.get("section_label") if section else "",
                    "textbook_section_title": section.get("section_title") if section else "",
                    "absolute_offset": absolute,
                    "snippet": re.sub(r"\s+", " ", body[snippet_start:snippet_end]).strip(),
                }
            )
            start = found + max(1, len(term))
    if not matches:
        return {"evidence_status": "NOT_FOUND", "match_count": 0}
    first = matches[0]
    return {
        "evidence_status": "DIRECT_NAME_MATCH",
        "match_count": len(matches),
        **first,
    }


def relation_evidence_present(relation: Dict[str, Any]) -> bool:
    return bool(clean_text(relation.get("description")))


def build_analysis(
    textbook: Dict[str, Any],
    textbook_chapters: Sequence[Dict[str, Any]],
    standalone: Dict[str, Any],
    database: Dict[str, Any],
) -> Dict[str, Any]:
    points_with_depth, point_hierarchy_issues = add_hierarchy(
        database["points"], "id", "parent_id"
    )
    chapters_with_depth, chapter_hierarchy_issues = add_hierarchy(
        database["chapters"], "id", "parent_id"
    )
    point_by_id = {as_int(row["id"]): row for row in points_with_depth}
    chapter_by_id = {as_int(row["id"]): row for row in chapters_with_depth}

    platform_duplicate_names = {
        name: rows
        for name, rows in _group_by(points_with_depth, lambda row: clean_text(row.get("name"))).items()
        if name and len(rows) > 1
    }
    chapter_mappings, chapter_selection = build_chapter_mapping(
        textbook_chapters, chapters_with_depth
    )
    textbook_by_number = {
        as_int(chapter.get("chapter_number")): chapter for chapter in textbook_chapters
    }

    evidence_by_point: Dict[int, Dict[str, Any]] = {}
    for point in points_with_depth:
        evidence = point_evidence(clean_text(point.get("name")), textbook_chapters)
        evidence_by_point[as_int(point["id"])] = evidence

    relations: List[Dict[str, Any]] = []
    for relation in database["relations"]:
        row = dict(relation)
        row["is_quarantined"] = as_bool(row.get("is_quarantined"))
        row["evidence_status"] = "HAS_DESCRIPTION" if relation_evidence_present(row) else "MISSING"
        row["is_self_loop"] = as_int(row.get("source_id")) == as_int(row.get("target_id"))
        row["is_cross_course"] = (
            as_int(row.get("source_course_id")) != DEFAULT_COURSE_ID
            or as_int(row.get("target_course_id")) != DEFAULT_COURSE_ID
        )
        row["is_dangling"] = row.get("source_course_id") is None or row.get("target_course_id") is None
        row["is_invalid_type"] = clean_text(row.get("relation_type")) not in ALLOWED_RELATION_TYPES
        relations.append(row)

    active_relations = [row for row in relations if not row["is_quarantined"]]
    quarantined_relations = [row for row in relations if row["is_quarantined"]]
    active_course_relations = [
        row
        for row in active_relations
        if as_int(row.get("source_course_id")) == DEFAULT_COURSE_ID
        and as_int(row.get("target_course_id")) == DEFAULT_COURSE_ID
    ]

    linked_chapter_ids_by_point: Dict[int, List[int]] = defaultdict(list)
    chapter_links_by_point: Dict[int, List[Dict[str, Any]]] = defaultdict(list)
    for link in database["chapter_point_links"]:
        point_id = as_int(link.get("knowledge_point_id"))
        chapter_id = as_int(link.get("chapter_id"))
        linked_chapter_ids_by_point[point_id].append(chapter_id)
        chapter_links_by_point[point_id].append(link)

    relation_degree: Counter[int] = Counter()
    for relation in active_course_relations:
        relation_degree[as_int(relation.get("source_id"))] += 1
        relation_degree[as_int(relation.get("target_id"))] += 1

    orphan_points = [
        point
        for point in points_with_depth
        if as_int(point.get("parent_id")) in {0, None}
        and as_int(point.get("id")) not in linked_chapter_ids_by_point
        and relation_degree[as_int(point.get("id"))] == 0
    ]

    duplicate_edge_groups: Dict[Tuple[int, int], List[Dict[str, Any]]] = defaultdict(list)
    for relation in active_course_relations:
        pair = tuple(sorted((as_int(relation.get("source_id")), as_int(relation.get("target_id")))))
        duplicate_edge_groups[pair].append(relation)
    reciprocal_groups = [
        rows for rows in duplicate_edge_groups.values() if len(rows) > 1
    ]

    relation_type_counts = Counter(clean_text(row.get("relation_type")) for row in active_relations)
    quarantine_type_counts = Counter(
        clean_text(row.get("raw_relation_type") or row.get("relation_type"))
        for row in quarantined_relations
    )
    promoted_relations = [
        row
        for row in relations
        if clean_text(row.get("raw_relation_type")) in PROMOTED_PREDICATES
    ]

    master_rows: List[Dict[str, Any]] = []
    for point in points_with_depth:
        point_id = as_int(point["id"])
        linked_links = chapter_links_by_point.get(point_id, [])
        if not linked_links:
            linked_links = [{}]
        for link in linked_links:
            platform_chapter = chapter_by_id.get(as_int(link.get("chapter_id")), {})
            platform_chapter_number = chapter_number(platform_chapter.get("title"))
            mapped_textbook = chapter_selection.get(platform_chapter_number or -1)
            evidence = evidence_by_point[point_id]
            evidence_chapter_number = evidence.get("textbook_chapter_number")
            evidence_chapter = textbook_by_number.get(as_int(evidence_chapter_number))
            master_rows.append(
                {
                    "course_id": DEFAULT_COURSE_ID,
                    "textbook_chapter_label": (
                        mapped_textbook.get("chapter_label")
                        if mapped_textbook
                        else (evidence_chapter.get("chapter_label") if evidence_chapter else "")
                    ),
                    "textbook_chapter_title": (
                        mapped_textbook.get("chapter_title")
                        if mapped_textbook
                        else (evidence_chapter.get("chapter_title") if evidence_chapter else "")
                    ),
                    "textbook_section_label": evidence.get("textbook_section_label", ""),
                    "textbook_section_title": evidence.get("textbook_section_title", ""),
                    "platform_chapter_id": link.get("chapter_id", ""),
                    "platform_chapter_title": link.get("chapter_title", ""),
                    "platform_chapter_mapping_status": (
                        next(
                            (
                                item["mapping_status"]
                                for item in chapter_mappings
                                if item["textbook_chapter_number"] == platform_chapter_number
                            ),
                            "NO_TEXTBOOK_MAPPING",
                        )
                        if platform_chapter
                        else "NO_PLATFORM_CHAPTER_LINK"
                    ),
                    "knowledge_point_id": point_id,
                    "knowledge_point_name": point.get("name"),
                    "point_type": point.get("point_type"),
                    "parent_id": point.get("parent_id"),
                    "hierarchy_depth": point.get("depth"),
                    "hierarchy_path": " / ".join(
                        list(reversed(point.get("ancestor_names") or [])) + [clean_text(point.get("name"))]
                    ),
                    "chapter_link_status": "LINKED" if link else "UNLINKED",
                    "evidence_status": evidence.get("evidence_status"),
                    "evidence_match_count": evidence.get("match_count", 0),
                    "evidence_chapter": (
                        f"第{evidence_chapter_number}章 {evidence_chapter.get('chapter_title')}"
                        if evidence_chapter and evidence_chapter_number is not None
                        else ""
                    ),
                    "evidence_snippet": evidence.get("snippet", ""),
                }
            )

    review_rows = build_teacher_review_rows(
        points_with_depth,
        evidence_by_point,
        relations,
        chapter_mappings,
    )

    issue_rows: List[Dict[str, Any]] = []

    def issue(code: str, severity: str, scope: str, count: int, description: str, samples: Any = "") -> None:
        issue_rows.append(
            {
                "code": code,
                "severity": severity,
                "scope": scope,
                "count": count,
                "description": description,
                "samples": json.dumps(samples, ensure_ascii=False) if not isinstance(samples, str) else samples,
            }
        )

    chapter_unmapped = [row for row in chapter_mappings if row["mapping_status"] != "EXACT_TITLE" and row["mapping_status"] != "NUMBER_AND_TITLE" and row["mapping_status"] != "FUZZY"]
    issue(
        "CHAPTER_MAPPING_REVIEW",
        "REVIEW" if chapter_unmapped else "INFO",
        "textbook-platform",
        len(chapter_unmapped),
        "存在未映射或歧义的教材章，正式入库前必须由教师确认。",
        [row["textbook_chapter_label"] for row in chapter_unmapped],
    )
    issue(
        "MISSING_SECTION_GRAPH_CHAPTERS",
        "REVIEW",
        "standalone-assets",
        len(standalone["missing_section_graph_chapters"]),
        "独立项目现有章节子图未覆盖的章号。",
        standalone["missing_section_graph_chapters"],
    )
    issue(
        "DUPLICATE_POINT_NAMES",
        "REVIEW",
        "knowledge-points",
        len(platform_duplicate_names),
        "同课程内存在重名知识点，需确认是否为不同语义节点。",
        list(platform_duplicate_names)[:50],
    )
    issue(
        "POINT_HIERARCHY_ANOMALY",
        "BLOCKER",
        "knowledge-points",
        len(point_hierarchy_issues),
        "知识点父链存在循环或缺失父节点。",
        point_hierarchy_issues[:50],
    )
    issue(
        "CHAPTER_HIERARCHY_ANOMALY",
        "BLOCKER",
        "course-chapters",
        len(chapter_hierarchy_issues),
        "章节父链存在循环或缺失父节点。",
        chapter_hierarchy_issues[:50],
    )
    issue(
        "ORPHAN_POINTS",
        "REVIEW",
        "knowledge-points",
        len(orphan_points),
        "无父节点、无章节关联、且无有效关系的孤立知识点。",
        [row["id"] for row in orphan_points[:100]],
    )
    issue(
        "CROSS_COURSE_RELATIONS",
        "BLOCKER",
        "relations",
        sum(1 for row in relations if row["is_cross_course"]),
        "关系两端并非都属于课程 4178。",
        [row["id"] for row in relations if row["is_cross_course"]][:100],
    )
    issue(
        "DANGLING_RELATIONS",
        "BLOCKER",
        "relations",
        sum(1 for row in relations if row["is_dangling"]),
        "关系源或目标知识点不存在。",
        [row["id"] for row in relations if row["is_dangling"]][:100],
    )
    issue(
        "SELF_LOOP_RELATIONS",
        "REVIEW",
        "relations",
        sum(1 for row in relations if row["is_self_loop"]),
        "关系源与目标相同。",
        [row["id"] for row in relations if row["is_self_loop"]][:100],
    )
    issue(
        "INVALID_RELATION_TYPES",
        "BLOCKER",
        "relations",
        sum(1 for row in active_relations if row["is_invalid_type"]),
        "未隔离关系中仍有六值词表之外的类型。",
        [row["id"] for row in active_relations if row["is_invalid_type"]][:100],
    )
    issue(
        "RELATION_EVIDENCE_GAP",
        "REVIEW",
        "relations",
        sum(1 for row in active_relations if not relation_evidence_present(row)),
        "有效关系没有 description 证据句。",
        [row["id"] for row in active_relations if not relation_evidence_present(row)][:100],
    )
    issue(
        "PARALLEL_EDGE_GROUPS",
        "REVIEW",
        "relations",
        len(reciprocal_groups),
        "同一无向知识点对存在多条有效关系，需检查方向或是否应合并。",
        [
            [row["id"] for row in group]
            for group in reciprocal_groups[:50]
        ],
    )
    issue(
        "POINT_EVIDENCE_GAP",
        "REVIEW",
        "textbook-evidence",
        sum(1 for value in evidence_by_point.values() if value.get("evidence_status") != "DIRECT_NAME_MATCH"),
        "知识点名称未在权威教材正文中直接命中，需人工补证据或确认别名。",
        [
            point["name"]
            for point in points_with_depth
            if evidence_by_point[as_int(point["id"])].get("evidence_status") != "DIRECT_NAME_MATCH"
        ][:100],
    )

    return {
        "textbook": textbook,
        "textbook_chapters": [
            {key: value for key, value in chapter.items() if key != "_body"}
            for chapter in textbook_chapters
        ],
        "standalone_assets": standalone,
        "database": database,
        "points_with_depth": points_with_depth,
        "chapters_with_depth": chapters_with_depth,
        "chapter_mappings": chapter_mappings,
        "master_rows": master_rows,
        "relations": relations,
        "quarantined_relations": quarantined_relations,
        "teacher_review_rows": review_rows,
        "issues": issue_rows,
        "evidence_by_point": evidence_by_point,
        "summary": {
            "textbook_chapter_count": textbook.get("chapter_count", 0),
            "textbook_section_count": sum(
                len(chapter.get("sections", [])) for chapter in textbook_chapters
            ),
            "standalone_hierarchy_node_count": standalone.get("hierarchy", {}).get("node_count", 0),
            "standalone_hierarchy_chapter_root_count": standalone.get("hierarchy", {}).get("chapter_root_count", 0),
            "standalone_section_graph_file_count": standalone.get("section_graph_file_count", 0),
            "standalone_missing_section_graph_chapters": standalone.get("missing_section_graph_chapters", []),
            "platform_chapter_count": len(chapters_with_depth),
            "platform_top_level_chapter_count": sum(1 for row in chapters_with_depth if as_int(row.get("depth")) == 0),
            "platform_point_count": len(points_with_depth),
            "platform_chapter_point_link_count": len(database["chapter_point_links"]),
            "relation_total": len(relations),
            "relation_active": len(active_relations),
            "relation_quarantined": len(quarantined_relations),
            "relation_cross_course": sum(1 for row in relations if row["is_cross_course"]),
            "relation_missing_evidence": sum(1 for row in active_relations if not relation_evidence_present(row)),
            "relation_types": dict(sorted(relation_type_counts.items())),
            "quarantine_types": dict(quarantine_type_counts.most_common()),
            "promoted_relation_raw_predicate_count": len(promoted_relations),
            "orphan_point_count": len(orphan_points),
            "duplicate_point_name_group_count": len(platform_duplicate_names),
            "parallel_edge_group_count": len(reciprocal_groups),
            "point_evidence_direct_count": sum(
                1 for value in evidence_by_point.values() if value.get("evidence_status") == "DIRECT_NAME_MATCH"
            ),
            "point_evidence_gap_count": sum(
                1 for value in evidence_by_point.values() if value.get("evidence_status") != "DIRECT_NAME_MATCH"
            ),
        },
    }


def _group_by(
    rows: Iterable[Dict[str, Any]],
    key_fn,
) -> Dict[Any, List[Dict[str, Any]]]:
    grouped: Dict[Any, List[Dict[str, Any]]] = defaultdict(list)
    for row in rows:
        grouped[key_fn(row)].append(row)
    return grouped


def build_teacher_review_rows(
    points: Sequence[Dict[str, Any]],
    evidence_by_point: Dict[int, Dict[str, Any]],
    relations: Sequence[Dict[str, Any]],
    chapter_mappings: Sequence[Dict[str, Any]],
) -> List[Dict[str, Any]]:
    rows: List[Dict[str, Any]] = []
    seen: set[Tuple[str, str]] = set()

    def add(category: str, target_id: Any, title: str, detail: str, source: str) -> None:
        key = (category, str(target_id))
        if key in seen:
            return
        seen.add(key)
        rows.append(
            {
                "review_category": category,
                "target_id": target_id,
                "title_or_endpoint": title,
                "detail": detail,
                "source": source,
                "teacher_decision": "",
                "teacher_comment": "",
            }
        )

    for mapping in chapter_mappings:
        if mapping["mapping_status"] in {"FUZZY", "AMBIGUOUS", "UNMAPPED"}:
            add(
                "CHAPTER_MAPPING",
                mapping["textbook_chapter_label"],
                str(mapping["textbook_chapter_title"]),
                (
                    f"状态={mapping['mapping_status']}，平台章={mapping['platform_chapter_title']!r}，"
                    f"分数={mapping['mapping_score']}"
                ),
                "textbook-platform",
            )

    for point in points:
        point_id = as_int(point["id"])
        evidence = evidence_by_point.get(point_id, {})
        if evidence.get("evidence_status") != "DIRECT_NAME_MATCH":
            add(
                "POINT_EVIDENCE",
                point_id,
                clean_text(point.get("name")),
                f"证据状态={evidence.get('evidence_status', 'UNKNOWN')}",
                "authoritative-docx",
            )

    quarantine_groups: Dict[str, List[Dict[str, Any]]] = defaultdict(list)
    for relation in relations:
        if relation["is_quarantined"]:
            key = clean_text(relation.get("raw_relation_type") or relation.get("relation_type"))
            quarantine_groups[key].append(relation)
    for predicate, group in sorted(quarantine_groups.items(), key=lambda item: (-len(item[1]), item[0])):
        for relation in group[:5]:
            add(
                "QUARANTINED_RELATION",
                relation["id"],
                f"{relation.get('source_name')} -> {relation.get('target_name')}",
                f"原始谓语={predicate!r}；类别共 {len(group)} 条；描述={clean_text(relation.get('description'))[:160]}",
                "mysql-quarantine",
            )

    for relation in relations:
        if relation["is_cross_course"]:
            add(
                "CROSS_COURSE_RELATION",
                relation["id"],
                f"{relation.get('source_name')} -> {relation.get('target_name')}",
                f"源课程={relation.get('source_course_id')}，目标课程={relation.get('target_course_id')}",
                "mysql-relations",
            )

    direction_rows = [
        relation
        for relation in relations
        if not relation["is_quarantined"]
        and clean_text(relation.get("relation_type")) in DIRECTION_SENSITIVE_TYPES
    ]
    for relation in direction_rows[:150]:
        add(
            "RELATION_DIRECTION",
            relation["id"],
            f"{relation.get('source_name')} -> {relation.get('target_name')}",
            f"类型={relation.get('relation_type')}；描述={clean_text(relation.get('description'))[:180]}",
            "mysql-relations",
        )

    for relation in relations:
        if not relation["is_quarantined"] and not relation_evidence_present(relation):
            add(
                "RELATION_EVIDENCE",
                relation["id"],
                f"{relation.get('source_name')} -> {relation.get('target_name')}",
                f"类型={relation.get('relation_type')}；description 为空",
                "mysql-relations",
            )
    return rows


def write_json(path: Path, payload: Dict[str, Any]) -> None:
    path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def write_csv(path: Path, rows: Sequence[Dict[str, Any]], preferred: Sequence[str] = ()) -> None:
    fieldnames: List[str] = []
    for name in preferred:
        if any(name in row for row in rows):
            fieldnames.append(name)
    for row in rows:
        for name in row:
            if name not in fieldnames:
                fieldnames.append(name)
    if not fieldnames:
        fieldnames = ["status"]
        rows = [{"status": "NO_ROWS"}]
    with path.open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=fieldnames, extrasaction="ignore")
        writer.writeheader()
        for row in rows:
            writer.writerow({key: "" if row.get(key) is None else row.get(key) for key in fieldnames})


def write_report_bundle(
    output_dir: Path,
    payload: Dict[str, Any],
) -> Dict[str, str]:
    output_dir.mkdir(parents=True, exist_ok=True)
    paths: Dict[str, str] = {}

    audit_path = output_dir / "audit.json"
    write_json(audit_path, payload)
    paths["audit_json"] = str(audit_path)

    tables = {
        "chapter_mapping_csv": (
            "chapter-mapping.csv",
            payload.get("chapter_mappings", []),
            [
                "textbook_chapter_number",
                "textbook_chapter_label",
                "textbook_chapter_title",
                "textbook_body_chars",
                "textbook_section_count",
                "platform_chapter_id",
                "platform_chapter_title",
                "mapping_status",
                "mapping_score",
                "runner_up_score",
                "reasons",
                "requires_teacher_confirmation",
            ],
        ),
        "chapter_section_csv": (
            "textbook-sections.csv",
            [
                {
                    "chapter_label": chapter["chapter_label"],
                    "chapter_number": chapter["chapter_number"],
                    "chapter_title": chapter["chapter_title"],
                    "chapter_body_chars": chapter["body_chars"],
                    **section,
                }
                for chapter in payload.get("textbook_chapters", [])
                for section in chapter.get("sections", [])
            ],
            [
                "chapter_label",
                "chapter_title",
                "chapter_body_chars",
                "section_label",
                "section_title",
                "body_chars",
                "absolute_start",
                "absolute_end",
            ],
        ),
        "knowledge_master_csv": (
            "chapter-section-knowledge-master.csv",
            payload.get("master_rows", []),
            [],
        ),
        "knowledge_points_csv": (
            "knowledge-points.csv",
            payload.get("points_with_depth", []),
            [
                "id",
                "name",
                "point_type",
                "parent_id",
                "depth",
                "hierarchy_status",
                "hierarchy_path",
                "description",
            ],
        ),
        "relations_csv": (
            "relations.csv",
            payload.get("relations", []),
            [],
        ),
        "quarantine_csv": (
            "quarantine-review.csv",
            payload.get("quarantined_relations", []),
            [
                "id",
                "source_id",
                "source_name",
                "target_id",
                "target_name",
                "relation_type",
                "raw_relation_type",
                "description",
            ],
        ),
        "teacher_review_csv": (
            "teacher-review.csv",
            payload.get("teacher_review_rows", []),
            [
                "review_category",
                "target_id",
                "title_or_endpoint",
                "detail",
                "source",
                "teacher_decision",
                "teacher_comment",
            ],
        ),
        "issues_csv": (
            "issues.csv",
            payload.get("issues", []),
            ["severity", "code", "scope", "count", "description", "samples"],
        ),
        "standalone_assets_csv": (
            "standalone-assets.csv",
            payload.get("standalone_assets", {}).get("files", []),
            ["kind", "file_name", "label", "chapter_number", "node_count", "link_count", "size_bytes", "sha256"],
        ),
    }
    for path_key, (filename, rows, preferred) in tables.items():
        path = output_dir / filename
        write_csv(path, rows, preferred)
        paths[path_key] = str(path)

    readme_path = output_dir / "README.md"
    readme_path.write_text(render_readme(payload), encoding="utf-8")
    paths["readme"] = str(readme_path)
    return paths


def render_readme(payload: Dict[str, Any]) -> str:
    summary = payload["summary"]
    db = payload.get("database", {})
    textbook = payload.get("textbook", {})
    standalone = payload.get("standalone_assets", {})
    issues = payload.get("issues", [])
    review_counts = Counter(row["review_category"] for row in payload.get("teacher_review_rows", []))
    gate = payload.get("gate", {})
    lines = [
        "# 《计算机网络》知识图谱数据资产盘点",
        "",
        f"- 生成时间：{payload.get('generated_at')}",
        f"- 审计模式：{payload.get('mode')}",
        f"- 数据库门禁：{db.get('status', 'SKIPPED')}",
        f"- 权威教材：`{textbook.get('file_name', '')}`",
        f"- 教材 SHA-256：`{textbook.get('sha256', '')}`",
        f"- 教师验收状态：**{gate.get('status', 'NOT_READY')}**",
        "",
        "## 当前读数",
        "",
        "| 资产 | 读数 |",
        "| --- | ---: |",
        f"| 权威教材章数 | {summary.get('textbook_chapter_count', 0)} |",
        f"| 权威教材节数 | {summary.get('textbook_section_count', 0)} |",
        f"| 独立层次树节点 | {summary.get('standalone_hierarchy_node_count', 0)} |",
        f"| 独立层次树章根 | {summary.get('standalone_hierarchy_chapter_root_count', 0)} |",
        f"| 独立章节子图文件 | {summary.get('standalone_section_graph_file_count', 0)} |",
        f"| 平台章节 | {summary.get('platform_chapter_count', 0)} |",
        f"| 平台知识点 | {summary.get('platform_point_count', 0)} |",
        f"| 当前关系（含隔离） | {summary.get('relation_total', 0)} |",
        f"| 当前有效关系 | {summary.get('relation_active', 0)} |",
        f"| 当前隔离关系 | {summary.get('relation_quarantined', 0)} |",
        f"| 教材直接证据命中知识点 | {summary.get('point_evidence_direct_count', 0)} |",
        f"| 证据缺口知识点 | {summary.get('point_evidence_gap_count', 0)} |",
        "",
        "> 所有计数均来自本次实际读取；数据库不可达时平台计数保持 0，且不会据此宣称“数据为空”。",
        "",
        "## 教师优先核对",
        "",
    ]
    if standalone.get("missing_section_graph_chapters"):
        lines.append(
            f"- 独立项目章节子图未覆盖：第 {', '.join(map(str, standalone['missing_section_graph_chapters']))} 章。"
        )
    for category, count in review_counts.most_common():
        lines.append(f"- `{category}`：{count} 条，详见 `teacher-review.csv`。")
    if not review_counts:
        lines.append("- 本次没有生成教师抽检项。")
    lines.extend(
        [
            "",
            "## 门禁与异常",
            "",
            "| 级别 | 代码 | 数量 | 说明 |",
            "| --- | --- | ---: | --- |",
        ]
    )
    for issue in issues:
        description = str(issue.get("description", "")).replace("|", "\\|")
        lines.append(
            f"| {issue.get('severity')} | `{issue.get('code')}` | {issue.get('count')} | {description} |"
        )
    lines.extend(
        [
            "",
            "## CSV 使用说明",
            "",
            "- 所有 CSV 均为 UTF-8 with BOM，可直接用 Excel 打开。",
            "- `chapter-section-knowledge-master.csv` 是“章—节—知识点”统一主表。",
            "- `teacher-review.csv` 留有空白的 `teacher_decision` 和 `teacher_comment`，供教师逐条填写。",
            "- `quarantine-review.csv` 收录全部隔离边，不能把隔离边当作平台已生效关系。",
            "- 映射状态 `FUZZY`、`AMBIGUOUS`、`UNMAPPED` 都必须人工确认。",
            "",
            "## 安全边界",
            "",
            "- 本盘点没有写 MySQL、Neo4j、DeepGraph，也没有修改前端。",
            "- 数据库目标固定为 `127.0.0.1:3307/ai_course_platform`、课程 `4178`。",
            "- 口令未写入报告、CSV 或命令行参数。",
            "",
        ]
    )
    return "\n".join(lines)


def password_from_environment() -> str:
    for name in ("MYSQL_PWD", "MYSQL_ROOT_PASSWORD", "SPRING_DATASOURCE_PASSWORD"):
        value = os.environ.get(name, "")
        if value:
            return value
    return ""


def build_gate(payload: Dict[str, Any], database_status: str) -> Dict[str, Any]:
    blockers = [
        issue["code"]
        for issue in payload.get("issues", [])
        if issue.get("severity") == "BLOCKER" and as_int(issue.get("count")) > 0
    ]
    if database_status != "audited":
        return {
            "status": "DATABASE_AUDIT_REQUIRED",
            "ready_for_formal_import": False,
            "blockers": blockers + ["DATABASE_NOT_AUDITED"],
        }
    if blockers:
        return {
            "status": "TEACHER_REVIEW_REQUIRED",
            "ready_for_formal_import": False,
            "blockers": blockers,
        }
    return {
        "status": "READY_FOR_TEACHER_REVIEW",
        "ready_for_formal_import": False,
        "note": "仍须教师逐项验收；本脚本不执行正式入库。",
    }


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="《计算机网络》知识图谱只读数据资产盘点")
    parser.add_argument("--textbook-zip", required=True, help="包含权威 DOCX 的 ZIP")
    parser.add_argument("--textbook-member", default="", help="ZIP 内 DOCX 成员路径")
    parser.add_argument("--output-dir", required=True, help="报告输出目录")
    parser.add_argument("--offline", action="store_true", help="只盘点本地资产，不连接数据库")
    parser.add_argument("--host", default=DEFAULT_HOST)
    parser.add_argument("--port", type=int, default=DEFAULT_PORT)
    parser.add_argument("--database", default=DEFAULT_DATABASE)
    parser.add_argument("--course-id", type=int, default=DEFAULT_COURSE_ID)
    parser.add_argument("--user", default=os.getenv("MYSQL_USER", "root"))
    parser.add_argument("--mysql", default=os.getenv("MYSQL_CLI", str(DEFAULT_MYSQL)))
    parser.add_argument("--timeout", type=int, default=30)
    parser.add_argument("--expected-chapters", type=int, default=DEFAULT_EXPECTED_CHAPTERS)
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = parse_args(argv)
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    try:
        zip_path = Path(args.textbook_zip).expanduser().resolve()
        textbook, textbook_chapters = build_textbook_inventory(
            zip_path,
            args.textbook_member,
            args.expected_chapters,
        )
        standalone = inspect_standalone_assets(zip_path)
        if args.offline:
            database = {
                "status": "SKIPPED_OFFLINE",
                "metadata": {},
                "course": {},
                "chapters": [],
                "points": [],
                "relations": [],
                "chapter_point_links": [],
            }
        else:
            validate_database_target(args.host, args.port, args.database, args.course_id)
            password = password_from_environment()
            if not password:
                raise AuditError("缺少 MYSQL_PWD / MYSQL_ROOT_PASSWORD / SPRING_DATASOURCE_PASSWORD")
            conn = ReadOnlyMySql(
                mysql=args.mysql,
                host=args.host,
                port=args.port,
                user=args.user,
                database=args.database,
                password=password,
                timeout=args.timeout,
            )
            database = inspect_database(conn, args.course_id)

        payload = {
            "schema_version": SCHEMA_VERSION,
            "generated_at": now_utc(),
            "mode": "offline" if args.offline else "read-only",
            "target": {
                "host": args.host,
                "port": args.port,
                "database": args.database,
                "course_id": args.course_id,
                "loopback": is_loopback_host(args.host),
            },
        }
        analysis = build_analysis(textbook, textbook_chapters, standalone, database)
        payload.update(analysis)
        payload["gate"] = build_gate(payload, database.get("status"))
        paths = write_report_bundle(Path(args.output_dir).resolve(), payload)

        output_summary = {
            "status": "OK",
            "database": database.get("status"),
            "gate": payload["gate"],
            "summary": payload["summary"],
            "paths": paths,
        }
        print(json.dumps(output_summary, ensure_ascii=False, indent=2))
        return 0
    except (AuditError, ValueError, zipfile.BadZipFile, OSError) as exc:
        print(f"[AUDIT-ERROR] {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
