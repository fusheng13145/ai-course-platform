#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""《计算机网络》课程知识图谱数据资产盘点（严格只读）。

本脚本用于教师验收前的三类资产对账：

1. 权威 DOCX：核对 9 章、节标题和正文证据；
2. 平台 MySQL：核对课程 4007 的章节、知识点、关系、隔离边和映射；
3. 独立图谱 ZIP：核对章节目录、层次树和现有章节子图覆盖。

安全边界：
  * 数据库目标固定为回环地址、端口 3307、库 ai_course_platform、课程 4007；
  * MySQL 只允许执行单条 SELECT，任何写语句在启动子进程前即被拒绝；
  * 口令只经 MYSQL_PWD 子进程环境传递，不写命令行参数和报告；
  * 默认没有数据库就失败；``--offline`` 才允许只盘点教材和独立图谱资产；
  * 本脚本不调用导入接口，不写 MySQL/Neo4j，不修改前端。

典型用法::

    $env:MYSQL_PWD = '<从安全位置注入>'
    python scripts/audit-computer-network-kg.py \
      --textbook-zip "D:/资料/DeepSeek-RAG-Chatbot-main.zip" \
      --textbook-member "DeepSeek-RAG-Chatbot-main/temp/计算机网络第八版.docx" \
      --output-dir data/kg-audit/computer-network/course-4007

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
SCHEMA_VERSION = 4
DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 3307
DEFAULT_DATABASE = "ai_course_platform"
DEFAULT_COURSE_ID = 4007
DEFAULT_COURSE_NAME = "计算机网络（A班）"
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
SEMANTIC_RELATION_TYPES = {"PREREQUISITE", "RELATED"}
PROMOTED_PREDICATES = {"依赖", "需要"}
SEMANTIC_RISK_STATUSES = {
    "UNSUPPORTED",
    "WRONG_DIRECTION",
    "WRONG_ENDPOINT",
    "MISSING_EVIDENCE",
    "DUPLICATE",
}
SEMANTIC_RISK_PRIORITIES = {"P0", "P1"}
STRUCTURAL_REVIEW_CLASSIFICATIONS = {
    "NON_DIRECT_PARENT_EDGE",
    "SEMANTIC_EDGE_ONLY",
    "PARENT_EDGE_MISSING",
    "PARENT_NODE_MISSING",
    "CHAPTER_ASSOCIATION_ONLY",
}
GENERIC_RELATION_DESCRIPTIONS = {
    "模块主线知识。",
    "同一主题簇，建议对照学习。",
    "示范课图谱融合。",
}
GENERIC_ENDPOINT_NAMES = {
    "通信",
    "服务",
    "速率",
    "转发",
    "长度",
    "电子邮件",
    "公钥",
    "ca",
    "as",
    "tcp连接",
    "移动站",
    "站",
    "用户",
    "实体",
    "核心功能",
    "版本",
    "符号序列",
}

# 2026-11-29 正式导入报告与教师验收已经确认的教学口径。
# 自动标题匹配不能覆盖此口径；平台第 4、5 章共同承载教材第 4 章。
CONFIRMED_PLATFORM_TO_TEXTBOOK_CHAPTER = {
    1: 1,
    2: 2,
    3: 3,
    4: 4,
    5: 4,
    6: 5,
    7: 6,
    8: 7,
}
CONFIRMED_TEXTBOOK_TO_PLATFORM_CHAPTERS = {
    1: (1,),
    2: (2,),
    3: (3,),
    4: (4, 5),
    5: (6,),
    6: (7,),
    7: (8,),
    8: (),
    9: (),
}

# 只标记需要教师优先裁决的已知高风险三元组，不自动删除。
# 键为“源点 compact 名、目标 compact 名”，值为“状态、建议动作、原因”。
SPECIFIC_RELATION_REVIEW_OVERRIDES = {
    ("电子邮件", "公钥"): (
        "WRONG_ENDPOINT",
        "CORRECT_OR_QUARANTINE",
        "正文仅说明证书包含电子邮件地址和公钥，不能支持二者先修关系。",
    ),
    ("服务", "ca"): (
        "WRONG_ENDPOINT",
        "CORRECT_OR_QUARANTINE",
        "正文讨论 TLS 服务与 CA 的组成关系，不能直接支持当前先修关系。",
    ),
    ("速率", "通信"): (
        "WRONG_ENDPOINT",
        "CORRECT_OR_QUARANTINE",
        "两个端点都过于宽泛，需要限定到具体速率指标与通信过程。",
    ),
    ("转发", "as"): (
        "WRONG_ENDPOINT",
        "CORRECT_OR_QUARANTINE",
        "路由选择与自治系统不等同于“转发先于 AS”的认知先修。",
    ),
    ("tcp连接", "移动站"): (
        "WRONG_DIRECTION",
        "CORRECT_OR_QUARANTINE",
        "两端语义层级不同，现有方向不能表达移动 IP 切换对 TCP 连接的影响。",
    ),
    ("长度", "安全性"): (
        "WRONG_ENDPOINT",
        "CORRECT_OR_QUARANTINE",
        "应限定为密钥长度对安全性的影响，而不是任意“长度”。",
    ),
    ("移动ip与切换机制", "cdn内容分发原理"): (
        "UNSUPPORTED",
        "QUARANTINE",
        "移动 IP/CDN 两个主题簇之间没有可复核的教学先修依据。",
    ),
    ("http与dns", "对称与非对称加密"): (
        "UNSUPPORTED",
        "QUARANTINE",
        "正文没有支持 HTTP/DNS 是密码体制先修内容的证据。",
    ),
}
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


def explicit_chapter_number(value: Any) -> Optional[int]:
    """只接受章标签，避免把 1.1 这类节号误判为第 1 章。"""

    text = clean_text(value)
    match = RAW_NUMBER_RE.match(text)
    if match:
        return cn_number_to_int(match.group(1))
    if re.match(r"^\s*(?:Chapter\s*)?\d{1,2}\.\d", text, flags=re.IGNORECASE):
        return None
    match = re.match(
        r"^\s*Chapter\s*(\d{1,2})(?:\s|[:：]|$)", text, flags=re.IGNORECASE
    )
    if match:
        return int(match.group(1))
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


def apply_confirmed_chapter_mapping(
    mappings: Sequence[Dict[str, Any]],
    platform_chapters: Sequence[Dict[str, Any]],
) -> List[Dict[str, Any]]:
    """用正式教学口径覆盖自动标题匹配，保留自动分数作审计背景。"""

    platform_by_number = {
        chapter_number(row.get("title")): row
        for row in platform_chapters
        if chapter_number(row.get("title")) is not None
    }
    rows: List[Dict[str, Any]] = []
    for source in mappings:
        row = dict(source)
        textbook_number = as_int(row.get("textbook_chapter_number"))
        confirmed_numbers = CONFIRMED_TEXTBOOK_TO_PLATFORM_CHAPTERS.get(textbook_number)
        if confirmed_numbers is None:
            rows.append(row)
            continue
        platforms = [
            platform_by_number[number]
            for number in confirmed_numbers
            if number in platform_by_number
        ]
        row["automatic_mapping_status"] = row.get("mapping_status", "")
        row["automatic_mapping_score"] = row.get("mapping_score", "")
        row["platform_chapter_id"] = ";".join(
            str(platform.get("id")) for platform in platforms
        )
        row["platform_chapter_title"] = "；".join(
            clean_text(platform.get("title")) for platform in platforms
        )
        if platforms:
            row["mapping_status"] = "CURRICULUM_CONFIRMED"
            row["mapping_score"] = 1.0
            row["runner_up_score"] = ""
            row["reasons"] = "正式导入报告与教师验收确认的教学口径"
        else:
            row["mapping_status"] = "NO_PLATFORM_CHAPTER"
            row["mapping_score"] = ""
            row["runner_up_score"] = ""
            row["reasons"] = "教材独立章节点保留，无平台课程章"
        row["requires_teacher_confirmation"] = False
        rows.append(row)
    return rows


def locate_in_section(
    absolute_offset: int,
    sections: Sequence[Dict[str, Any]],
) -> Optional[Dict[str, Any]]:
    for section in sections:
        if as_int(section["absolute_start"]) <= absolute_offset < as_int(section["absolute_end"]):
            return section
    return None


def textbook_term_matches(
    term_text: str,
    textbook_chapters: Sequence[Dict[str, Any]],
) -> Dict[str, Any]:
    term = compact_text(term_text)
    if not term:
        return {"evidence_status": "EMPTY_POINT_NAME", "match_count": 0}
    matches: List[Dict[str, Any]] = []
    for chapter in textbook_chapters:
        body = chapter["_body"]
        normalized_chars: List[str] = []
        offsets: List[int] = []
        for index, char in enumerate(body):
            if not char.isspace():
                normalized_char = unicodedata.normalize("NFKC", char).casefold()
                normalized_chars.extend(normalized_char)
                offsets.extend([index] * len(normalized_char))
        searchable = "".join(normalized_chars)
        start = 0
        while True:
            found = searchable.find(term, start)
            if found < 0:
                break
            original_offset = offsets[found]
            match_end = found + len(term)
            original_end = offsets[match_end - 1] + 1
            absolute = as_int(chapter["absolute_start"]) + original_offset
            section = locate_in_section(absolute, chapter["sections"])
            snippet_start = max(0, original_offset - 60)
            snippet_end = min(len(body), original_end + 90)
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


def point_evidence(
    point_name: str,
    textbook_chapters: Sequence[Dict[str, Any]],
) -> Dict[str, Any]:
    return textbook_term_matches(point_name, textbook_chapters)


def point_evidence_attribution(
    point: Dict[str, Any],
    direct_evidence: Dict[str, Any],
    textbook_chapters: Sequence[Dict[str, Any]],
) -> Dict[str, Any]:
    """区分别名、章标题差异、抽取片段和真正缺证。"""

    if direct_evidence.get("evidence_status") == "DIRECT_NAME_MATCH":
        return {
            **direct_evidence,
            "evidence_attribution": "DIRECT_NAME_MATCH",
            "evidence_explanation": "知识点完整名称在教材正文中直接命中。",
        }

    point_name = clean_text(point.get("name"))
    point_type = clean_text(point.get("point_type")).upper()
    number = chapter_number(point_name)
    if point_type == "CHAPTER" and number is not None:
        textbook_chapter = next(
            (
                row
                for row in textbook_chapters
                if as_int(row.get("chapter_number")) == number
            ),
            None,
        )
        if textbook_chapter:
            title_evidence = textbook_term_matches(
                textbook_chapter.get("chapter_title", ""),
                textbook_chapters,
            )
            return {
                **title_evidence,
                "evidence_attribution": "TITLE_DIFFERENCE",
                "evidence_explanation": (
                    f"平台章名含课程化扩展或标题缩写；教材同章标题为"
                    f"“{textbook_chapter.get('chapter_title')}”。"
                ),
                "matched_term": textbook_chapter.get("chapter_title"),
            }

    without_section_number = re.sub(
        r"^\s*(?:第\s*[一二三四五六七八九十百零〇两\d]{1,4}\s*章|"
        r"\d{1,2}(?:\.\d{1,2})+)\s*",
        "",
        point_name,
    )
    base = re.sub(r"（[^）]*）|\([^\)]*\)", "", without_section_number).strip()
    parenthetical = re.findall(r"（([^）]+)）|\(([^\)]+)\)", without_section_number)
    candidates: List[Tuple[str, str]] = []
    seen_terms = set()

    def candidate(term: str, reason: str, minimum: int = 2) -> None:
        cleaned = clean_text(term)
        compact = compact_text(cleaned)
        if len(compact) < minimum or compact in seen_terms:
            return
        seen_terms.add(compact)
        candidates.append((cleaned, reason))

    if base and base != point_name:
        reason = "EXTRACTED_FRAGMENT" if re.search(r"\d", point_name) else "ALIAS_SUPPORTED"
        candidate(base, reason)
    for parts in parenthetical:
        for part in parts:
            if part:
                candidate(part, "ALIAS_SUPPORTED")

    for part in re.split(r"[、,，;；/｜|]", without_section_number):
        if len(compact_text(part)) >= 3:
            candidate(part, "ALIAS_SUPPORTED")

    conjunction_parts = [
        part
        for part in re.split(r"\s*(?:与|和|及)\s*", without_section_number)
        if len(compact_text(part)) >= 3
    ]
    if len(conjunction_parts) >= 2:
        matches = [
            (part, textbook_term_matches(part, textbook_chapters))
            for part in conjunction_parts
        ]
        if all(match.get("evidence_status") == "DIRECT_NAME_MATCH" for _, match in matches):
            first_part, first_match = matches[0]
            return {
                **first_match,
                "evidence_attribution": "COMPOSITE_SUPPORTED",
                "evidence_explanation": (
                    "知识点由教材中的多个完整短语组成："
                    + "、".join(part for part, _ in matches)
                ),
                "matched_term": first_part,
            }

    for term, reason in candidates:
        match = textbook_term_matches(term, textbook_chapters)
        if match.get("evidence_status") == "DIRECT_NAME_MATCH":
            return {
                **match,
                "evidence_attribution": reason,
                "evidence_explanation": (
                    "未命中完整名称，但教材直接支持候选表述"
                    f"“{term}”。"
                ),
                "matched_term": term,
            }

    return {
        **direct_evidence,
        "evidence_attribution": "MISSING_EVIDENCE",
        "evidence_explanation": "完整名称、去编号名称、别名和组成短语均未在教材正文中直接命中。",
    }


def relation_evidence_present(relation: Dict[str, Any]) -> bool:
    description = clean_text(relation.get("description"))
    if not description or description in GENERIC_RELATION_DESCRIPTIONS:
        return False
    if re.fullmatch(r"掌握「.+」是学习「.+」的前提[。.]?", description):
        return False
    if re.fullmatch(r"「.+」与「.+」常结合出题[。.]?", description):
        return False
    return True


def load_formal_relation_index(path: Path) -> Dict[Tuple[int, int, str, str], Dict[str, Any]]:
    raw = json.loads(path.read_text(encoding="utf-8-sig"))
    rows = raw.get("relations", []) if isinstance(raw, dict) else raw
    if not isinstance(rows, list):
        raise AuditError(f"正式关系文件格式不正确：{path}")
    index: Dict[Tuple[int, int, str, str], Dict[str, Any]] = {}
    for relation in rows:
        if not isinstance(relation, dict):
            continue
        key = (
            as_int(relation.get("source_id")),
            as_int(relation.get("target_id")),
            clean_text(relation.get("relation_type")),
            clean_text(relation.get("description")),
        )
        index[key] = dict(relation)
    return index


def relation_formal_metadata(
    relation: Dict[str, Any],
    index: Optional[Dict[Tuple[int, int, str, str], Dict[str, Any]]],
) -> Dict[str, Any]:
    if not index:
        return {}
    key = (
        as_int(relation.get("source_id")),
        as_int(relation.get("target_id")),
        clean_text(relation.get("relation_type")),
        clean_text(relation.get("description")),
    )
    return dict(index.get(key, {}))


def relation_description_quality(
    description: str,
    compact_textbook_corpus: str,
) -> Tuple[str, str]:
    text = clean_text(description)
    if not text:
        return "MISSING_DESCRIPTION", "description 为空"
    if text in GENERIC_RELATION_DESCRIPTIONS:
        return "TEMPLATE_ONLY", "只有通用图谱模板，没有可核对的教学证据"
    if re.fullmatch(r"掌握「.+」是学习「.+」的前提[。.]?", text):
        return "TEMPLATE_ONLY", "先修关系由模板句式声明，正文未形成独立论据"
    if re.fullmatch(r"「.+」与「.+」常结合出题[。.]?", text):
        return "TEMPLATE_ONLY", "关联关系由命题模板声明，正文未形成独立论据"
    compact_description = compact_text(text)
    if len(compact_description) >= 16 and compact_description in compact_textbook_corpus:
        return "TEXTBOOK_EXACT", "description 可在权威教材正文中直接匹配"
    return "NARRATIVE_DESCRIPTION", "description 是叙述性说明，但未能整体匹配教材正文"


def build_relation_review_rows(
    relations: Sequence[Dict[str, Any]],
    textbook_chapters: Sequence[Dict[str, Any]],
    formal_relation_index: Optional[Dict[Tuple[int, int, str, str], Dict[str, Any]]] = None,
) -> List[Dict[str, Any]]:
    """为全部先修/关联边生成逐条可复核、可回滚的处置建议。"""

    compact_textbook_corpus = compact_text(
        "\n".join(clean_text(chapter.get("_body")) for chapter in textbook_chapters)
    )
    active_semantic = [
        dict(row)
        for row in relations
        if not row.get("is_quarantined")
        and clean_text(row.get("relation_type")) in SEMANTIC_RELATION_TYPES
    ]
    pair_groups: Dict[Tuple[int, int], List[Dict[str, Any]]] = defaultdict(list)
    for row in active_semantic:
        pair_groups[
            tuple(sorted((as_int(row.get("source_id")), as_int(row.get("target_id")))))
        ].append(row)

    review_rows: List[Dict[str, Any]] = []
    for relation in active_semantic:
        formal = relation_formal_metadata(relation, formal_relation_index)
        source_name = clean_text(relation.get("source_name"))
        target_name = clean_text(relation.get("target_name"))
        description = clean_text(relation.get("description"))
        source_compact = compact_text(source_name)
        target_compact = compact_text(target_name)
        quality, quality_detail = relation_description_quality(
            description, compact_textbook_corpus
        )
        source_kind = clean_text(formal.get("source_kind"))
        decision = clean_text(formal.get("decision"))
        audit_id = clean_text(formal.get("audit_id"))

        semantic_status = "CURRICULUM_PLAUSIBLE"
        proposed_action = "KEEP_PENDING_TEACHER_SPOT_CHECK"
        review_priority = "P2"
        reason = quality_detail
        if source_kind.startswith("teacher_") and decision in {"保留", "修正"}:
            semantic_status = "CURRICULUM_SAFE"
            proposed_action = "KEEP"
            review_priority = "P3"
            reason = f"教师验收已签核：{decision}；{quality_detail}"
        elif quality == "TEMPLATE_ONLY":
            semantic_status = "MISSING_EVIDENCE"
            proposed_action = "REWRITE_EVIDENCE_OR_QUARANTINE"
            review_priority = "P1"
        elif quality == "MISSING_DESCRIPTION":
            semantic_status = "MISSING_EVIDENCE"
            proposed_action = "ADD_EVIDENCE_OR_QUARANTINE"
            review_priority = "P0"
        elif quality == "NARRATIVE_DESCRIPTION":
            semantic_status = "CURRICULUM_PLAUSIBLE"
            proposed_action = "KEEP_PENDING_TEACHER_SPOT_CHECK"
            review_priority = "P2"

        override = SPECIFIC_RELATION_REVIEW_OVERRIDES.get(
            (source_compact, target_compact)
        )
        if override:
            semantic_status, proposed_action, reason = override
            review_priority = "P0"
        elif clean_text(relation.get("relation_type")) == "PREREQUISITE" and (
            source_compact in GENERIC_ENDPOINT_NAMES
            or target_compact in GENERIC_ENDPOINT_NAMES
        ):
            semantic_status = "WRONG_ENDPOINT"
            proposed_action = "CORRECT_OR_QUARANTINE"
            review_priority = "P0"
            reason = "先修关系端点过宽，无法形成可执行的认知台阶。"

        pair = tuple(sorted((as_int(relation.get("source_id")), as_int(relation.get("target_id")))))
        pair_relations = pair_groups[pair]
        pair_types = {clean_text(row.get("relation_type")) for row in pair_relations}
        if len(pair_relations) > 1 and pair_types == {"PREREQUISITE", "RELATED"}:
            if clean_text(relation.get("relation_type")) == "RELATED" and not override:
                semantic_status = "DUPLICATE"
                proposed_action = "REMOVE_DUPLICATE_EDGE"
                review_priority = "P0"
                reason = "同一无向节点对同时存在先修边和关联边；优先复核并保留先修边。"
        if len(pair_relations) > 1 and pair_types == {"PREREQUISITE"}:
            semantic_status = "WRONG_DIRECTION"
            proposed_action = "KEEP_ONE_DIRECTION_OR_QUARANTINE"
            review_priority = "P0"
            reason = "同一节点对存在双向先修声明，至少一侧方向错误。"

        review_rows.append(
            {
                "db_relation_id": relation.get("id"),
                "formal_relation_id": formal.get("id", ""),
                "audit_id": audit_id,
                "source_kind": source_kind,
                "formal_decision": decision,
                "source_id": relation.get("source_id"),
                "target_id": relation.get("target_id"),
                "source_name": source_name,
                "target_name": target_name,
                "relation_type": relation.get("relation_type"),
                "description": description,
                "description_quality": quality,
                "semantic_status": semantic_status,
                "proposed_action": proposed_action,
                "review_priority": review_priority,
                "reason": reason,
                "teacher_decision": "",
                "teacher_comment": "",
            }
        )
    review_rows.sort(
        key=lambda row: (
            row["review_priority"],
            row["semantic_status"],
            as_int(row["source_id"]),
            as_int(row["target_id"]),
        )
    )
    return review_rows


def build_structure_parent_rows(
    points: Sequence[Dict[str, Any]],
    relations: Sequence[Dict[str, Any]],
    chapter_point_links: Sequence[Dict[str, Any]] = (),
) -> List[Dict[str, Any]]:
    """解释 parent_id 与分层/章节边不一致的真实原因。"""

    point_by_id = {as_int(row.get("id")): row for row in points}
    active_relations = [row for row in relations if not row.get("is_quarantined")]
    contains_by_target: Dict[int, List[Dict[str, Any]]] = defaultdict(list)
    belongs_by_source: Dict[int, List[Dict[str, Any]]] = defaultdict(list)
    contains_chapter_by_source: Dict[int, List[Dict[str, Any]]] = defaultdict(list)
    chapter_links_by_point: Dict[int, List[Dict[str, Any]]] = defaultdict(list)
    semantic_by_node: Dict[int, int] = Counter()
    for link in chapter_point_links:
        chapter_links_by_point[as_int(link.get("knowledge_point_id"))].append(link)
    for relation in active_relations:
        source_id = as_int(relation.get("source_id"))
        target_id = as_int(relation.get("target_id"))
        relation_type = clean_text(relation.get("relation_type"))
        if relation_type == "CONTAINS":
            contains_by_target[target_id].append(relation)
        elif relation_type == "BELONGS_TO":
            belongs_by_source[source_id].append(relation)
        elif relation_type == "CONTAINS_CHAPTER":
            contains_chapter_by_source[source_id].append(relation)
        elif relation_type in SEMANTIC_RELATION_TYPES:
            semantic_by_node[source_id] += 1
            semantic_by_node[target_id] += 1

    rows: List[Dict[str, Any]] = []
    for point in points:
        point_id = as_int(point.get("id"))
        parent_id = as_int(point.get("parent_id"))
        if parent_id in {0, None}:
            continue
        parent = point_by_id.get(parent_id)
        contains = contains_by_target.get(point_id, [])
        belongs = belongs_by_source.get(point_id, [])
        contains_chapter = contains_chapter_by_source.get(point_id, [])
        chapter_links = chapter_links_by_point.get(point_id, [])
        direct_contains = [
            row for row in contains if as_int(row.get("source_id")) == parent_id
        ]
        direct_belongs = [
            row for row in belongs if as_int(row.get("target_id")) == parent_id
        ]
        direct_contains_chapter = [
            row
            for row in contains_chapter
            if as_int(row.get("target_id")) == parent_id
        ]
        contains_parents = sorted({as_int(row.get("source_id")) for row in contains})
        belongs_parents = sorted({as_int(row.get("target_id")) for row in belongs})
        contains_chapter_parents = sorted(
            {as_int(row.get("target_id")) for row in contains_chapter}
        )
        linked_chapter_ids = sorted(
            {as_int(row.get("chapter_id")) for row in chapter_links}
        )
        belongs_parent_titles = sorted(
            {
                clean_text(point_by_id[parent].get("name"))
                for parent in belongs_parents
                if parent in point_by_id and clean_text(point_by_id[parent].get("name"))
            }
        )
        belongs_parent_chapter_numbers = {
            number
            for title in belongs_parent_titles
            if (number := explicit_chapter_number(title)) is not None
        }
        linked_chapter_numbers = {
            number
            for title in {
                clean_text(link.get("chapter_title")) for link in chapter_links
            }
            if (number := explicit_chapter_number(title)) is not None
        }
        same_chapter_by_number = bool(
            belongs_parent_chapter_numbers & linked_chapter_numbers
        )
        all_parent_ids = (
            set(contains_parents)
            | set(belongs_parents)
            | set(contains_chapter_parents)
        )
        if parent is None:
            classification = "PARENT_NODE_MISSING"
            detail = "parent_id 指向不存在或跨课程节点。"
        elif direct_contains or direct_belongs:
            if len(all_parent_ids - {parent_id}) > 0:
                classification = "DIRECT_PARENT_WITH_MEMBERSHIPS"
                detail = "直接父子边成立，同时存在其他课程章节/模块成员关系。"
            else:
                classification = "DIRECT_PARENT_CONSISTENT"
                detail = "parent_id 与至少一条直接 CONTAINS/BELONGS_TO 边一致。"
        elif direct_contains_chapter:
            classification = "DIRECT_PARENT_AS_CHAPTER_EDGE"
            detail = "parent_id 与直接 CONTAINS_CHAPTER 边一致。"
        elif chapter_links and (
            set(belongs_parents) & set(linked_chapter_ids) or same_chapter_by_number
        ):
            classification = "CHAPTER_ASSOCIATION_WITH_DIRECT_CHAPTER_EDGE"
            detail = (
                "BELONGS_TO 的图章根与 chapter_knowledge_points 指向同一章"
                "（按章号对齐，兼容两套 ID 命名空间）；"
                "parent_id 另指向课程模块，属于多父/主题归属，不是结构缺失。"
            )
        elif chapter_links and parent_id in linked_chapter_ids:
            classification = "FLATTENED_PARENT_WITH_CHAPTER_EDGE"
            detail = (
                "parent_id 指向课程章节，章节关联成立；"
                "CONTAINS_CHAPTER 边保留更细的节/知识点层级。"
            )
        elif chapter_links:
            classification = "CHAPTER_ASSOCIATION_ONLY"
            detail = "仅由 chapter_knowledge_points 确认章节归属，未找到直接父子边。"
        elif all_parent_ids:
            classification = "NON_DIRECT_PARENT_EDGE"
            detail = "存在结构边，但 parent_id 不是该边的直接端点。"
        elif semantic_by_node[point_id]:
            classification = "SEMANTIC_EDGE_ONLY"
            detail = "只有先修/关联边，没有与 parent_id 对应的结构边。"
        else:
            classification = "PARENT_EDGE_MISSING"
            detail = "有 parent_id，但没有可定位的结构边。"
        rows.append(
            {
                "node_id": point_id,
                "node_name": clean_text(point.get("name")),
                "parent_id": parent_id,
                "parent_name": clean_text(parent.get("name")) if parent else "",
                "direct_contains_count": len(direct_contains),
                "direct_belongs_to_count": len(direct_belongs),
                "direct_contains_chapter_count": len(direct_contains_chapter),
                "all_contains_parent_ids": ";".join(map(str, contains_parents)),
                "all_belongs_to_parent_ids": ";".join(map(str, belongs_parents)),
                "all_belongs_to_parent_titles": ";".join(belongs_parent_titles),
                "belongs_to_parent_chapter_numbers": ";".join(
                    map(str, sorted(belongs_parent_chapter_numbers))
                ),
                "linked_chapter_numbers": ";".join(
                    map(str, sorted(linked_chapter_numbers))
                ),
                "all_contains_chapter_parent_ids": ";".join(
                    map(str, contains_chapter_parents)
                ),
                "chapter_link_count": len(chapter_links),
                "linked_chapter_ids": ";".join(map(str, linked_chapter_ids)),
                "linked_chapter_titles": ";".join(
                    sorted(
                        {
                            clean_text(link.get("chapter_title"))
                            for link in chapter_links
                            if clean_text(link.get("chapter_title"))
                        }
                    )
                ),
                "classification": classification,
                "detail": detail,
            }
        )
    return rows


def build_analysis(
    textbook: Dict[str, Any],
    textbook_chapters: Sequence[Dict[str, Any]],
    standalone: Dict[str, Any],
    database: Dict[str, Any],
    formal_relation_index: Optional[Dict[Tuple[int, int, str, str], Dict[str, Any]]] = None,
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
    automatic_chapter_mappings, chapter_selection = build_chapter_mapping(
        textbook_chapters, chapters_with_depth
    )
    chapter_mappings = apply_confirmed_chapter_mapping(
        automatic_chapter_mappings, chapters_with_depth
    )
    textbook_by_number = {
        as_int(chapter.get("chapter_number")): chapter for chapter in textbook_chapters
    }

    evidence_by_point: Dict[int, Dict[str, Any]] = {}
    evidence_attribution_by_point: Dict[int, Dict[str, Any]] = {}
    for point in points_with_depth:
        point_id = as_int(point["id"])
        evidence = point_evidence(clean_text(point.get("name")), textbook_chapters)
        evidence_by_point[point_id] = evidence
        evidence_attribution_by_point[point_id] = point_evidence_attribution(
            point, evidence, textbook_chapters
        )

    relations: List[Dict[str, Any]] = []
    for relation in database["relations"]:
        row = dict(relation)
        formal = relation_formal_metadata(row, formal_relation_index)
        row["formal_relation_id"] = formal.get("id", "")
        row["audit_id"] = formal.get("audit_id", "")
        row["formal_decision"] = formal.get("decision", "")
        row["source_kind"] = formal.get("source_kind", "")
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
            confirmed_textbook_number = CONFIRMED_PLATFORM_TO_TEXTBOOK_CHAPTER.get(
                platform_chapter_number or -1
            )
            mapped_textbook = (
                textbook_by_number.get(confirmed_textbook_number)
                if confirmed_textbook_number is not None
                else chapter_selection.get(platform_chapter_number or -1)
            )
            evidence = evidence_attribution_by_point[point_id]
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
                        "CURRICULUM_CONFIRMED"
                        if confirmed_textbook_number is not None
                        else "NO_TEXTBOOK_MAPPING"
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
                    "evidence_attribution": evidence.get("evidence_attribution"),
                    "evidence_explanation": evidence.get("evidence_explanation"),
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
        evidence_attribution_by_point,
        relations,
        chapter_mappings,
    )
    relation_review_rows = build_relation_review_rows(
        relations,
        textbook_chapters,
        formal_relation_index,
    )
    structure_parent_rows = build_structure_parent_rows(
        points_with_depth,
        relations,
        database.get("chapter_point_links", []),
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

    chapter_unmapped = [
        row
        for row in chapter_mappings
        if row["mapping_status"] in {"FUZZY", "AMBIGUOUS", "UNMAPPED"}
    ]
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
        "关系两端并非都属于课程 4007。",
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
        "有效关系缺少可核对的证据句；通用模板不计为证据。",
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
        sum(
            1
            for value in evidence_attribution_by_point.values()
            if value.get("evidence_attribution") == "MISSING_EVIDENCE"
        ),
        "完整名称、别名、章节标题差异和组成短语归因后，仍无教材证据的知识点。",
        [
            point["name"]
            for point in points_with_depth
            if evidence_attribution_by_point[as_int(point["id"])].get(
                "evidence_attribution"
            )
            == "MISSING_EVIDENCE"
        ][:100],
    )
    semantic_status_counts = Counter(
        row["semantic_status"] for row in relation_review_rows
    )
    relation_quality_counts = Counter(
        row["description_quality"] for row in relation_review_rows
    )
    issue(
        "SEMANTIC_RELATION_REVIEW",
        "REVIEW",
        "relations",
        len(relation_review_rows),
        "全部 PREREQUISITE/RELATED 边已进入逐条语义复核表。",
        dict(semantic_status_counts),
    )
    issue(
        "SEMANTIC_RELATION_RISKS",
        "REVIEW",
        "relations",
        sum(
            count
            for status, count in semantic_status_counts.items()
            if status in SEMANTIC_RISK_STATUSES
        ),
        "存在模板证据、错误端点/方向、重复边或缺少证据的语义关系。",
        {
            status: count
            for status, count in sorted(semantic_status_counts.items())
        },
    )
    issue(
        "TEMPLATE_ONLY_RELATIONS",
        "REVIEW",
        "relations",
        relation_quality_counts.get("TEMPLATE_ONLY", 0),
        "description 只有模板句式，不能作为教学语义证据。",
    )
    structure_class_counts = Counter(
        row["classification"] for row in structure_parent_rows
    )
    issue(
        "STRUCTURAL_PARENT_DIFFERENCES",
        "REVIEW",
        "relations",
        sum(
            count
            for status, count in structure_class_counts.items()
            if status in STRUCTURAL_REVIEW_CLASSIFICATIONS
        ),
        "parent_id 与 CONTAINS/BELONGS_TO/CONTAINS_CHAPTER 结构边存在需要解释的差异。",
        dict(structure_class_counts),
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
        "relation_review_rows": relation_review_rows,
        "structure_parent_rows": structure_parent_rows,
        "quarantined_relations": quarantined_relations,
        "teacher_review_rows": review_rows,
        "issues": issue_rows,
        "evidence_by_point": evidence_by_point,
        "evidence_attribution_by_point": evidence_attribution_by_point,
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
            "semantic_relation_review_count": len(relation_review_rows),
            "semantic_relation_risk_count": sum(
                1
                for row in relation_review_rows
                if row["review_priority"] in SEMANTIC_RISK_PRIORITIES
            ),
            "semantic_relation_status_counts": dict(semantic_status_counts),
            "relation_description_quality_counts": dict(relation_quality_counts),
            "quarantine_types": dict(quarantine_type_counts.most_common()),
            "promoted_relation_raw_predicate_count": len(promoted_relations),
            "orphan_point_count": len(orphan_points),
            "duplicate_point_name_group_count": len(platform_duplicate_names),
            "parallel_edge_group_count": len(reciprocal_groups),
            "structure_parent_classification_counts": dict(structure_class_counts),
            "point_evidence_direct_count": sum(
                1 for value in evidence_by_point.values() if value.get("evidence_status") == "DIRECT_NAME_MATCH"
            ),
            "point_evidence_gap_count": sum(
                1 for value in evidence_by_point.values() if value.get("evidence_status") != "DIRECT_NAME_MATCH"
            ),
            "point_evidence_attribution_counts": dict(
                Counter(
                    value.get("evidence_attribution", "UNKNOWN")
                    for value in evidence_attribution_by_point.values()
                )
            ),
            "point_evidence_missing_count": sum(
                1
                for value in evidence_attribution_by_point.values()
                if value.get("evidence_attribution") == "MISSING_EVIDENCE"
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
                (
                    f"归因={evidence.get('evidence_attribution', 'UNKNOWN')}；"
                    f"{evidence.get('evidence_explanation', '')}"
                ),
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
        and clean_text(relation.get("relation_type")) in SEMANTIC_RELATION_TYPES
    ]
    for relation in direction_rows:
        add(
            "RELATION_DIRECTION",
            relation["id"],
            f"{relation.get('source_name')} -> {relation.get('target_name')}",
            (
                f"类型={relation.get('relation_type')}；"
                f"来源={relation.get('source_kind', '')}；"
                f"描述={clean_text(relation.get('description'))[:180]}"
            ),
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
        "relation_review_csv": (
            "semantic-relations-review.csv",
            payload.get("relation_review_rows", []),
            [
                "review_priority",
                "semantic_status",
                "proposed_action",
                "source_name",
                "target_name",
                "relation_type",
                "description_quality",
                "reason",
                "source_kind",
                "formal_decision",
                "audit_id",
                "db_relation_id",
                "formal_relation_id",
                "teacher_decision",
                "teacher_comment",
            ],
        ),
        "semantic_risks_csv": (
            "teacher-semantic-risks.csv",
            [
                row
                for row in payload.get("relation_review_rows", [])
                if row.get("review_priority") in SEMANTIC_RISK_PRIORITIES
            ],
            [
                "review_priority",
                "semantic_status",
                "proposed_action",
                "source_name",
                "target_name",
                "relation_type",
                "description_quality",
                "reason",
                "source_kind",
                "formal_decision",
                "audit_id",
                "db_relation_id",
                "formal_relation_id",
                "teacher_decision",
                "teacher_comment",
            ],
        ),
        "structure_parent_csv": (
            "structural-parent-differences.csv",
            payload.get("structure_parent_rows", []),
            [
                "classification",
                "node_id",
                "node_name",
                "parent_id",
                "parent_name",
                "direct_contains_count",
                "direct_belongs_to_count",
                "direct_contains_chapter_count",
                "all_contains_parent_ids",
                "all_belongs_to_parent_ids",
                "all_contains_chapter_parent_ids",
                "chapter_link_count",
                "linked_chapter_ids",
                "linked_chapter_titles",
                "detail",
            ],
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
        f"| 语义关系逐条复核 | {summary.get('semantic_relation_review_count', 0)} |",
        f"| 教师优先语义风险（P0/P1） | {summary.get('semantic_relation_risk_count', 0)} |",
        f"| 教材直接证据命中知识点 | {summary.get('point_evidence_direct_count', 0)} |",
        f"| 证据缺口知识点 | {summary.get('point_evidence_gap_count', 0)} |",
        f"| 其中真正缺证知识点 | {summary.get('point_evidence_missing_count', 0)} |",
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
            "- `semantic-relations-review.csv` 覆盖全部 `PREREQUISITE` 和 `RELATED`，包含证据质量、语义状态、建议动作和教师裁决栏。",
            "- `teacher-semantic-risks.csv` 只筛选 P0/P1 风险边，用于教师优先裁决；完整语义边仍保留在 `semantic-relations-review.csv`。",
            "- `structural-parent-differences.csv` 解释 `parent_id` 与 `CONTAINS/BELONGS_TO` 的差异，不据此自动删边。",
            "- `CHAPTER_ASSOCIATION_WITH_DIRECT_CHAPTER_EDGE` 表示图章根与平台章节按章号对齐后成立的多父关系，单独披露，不计入结构待复核数。",
            "- `quarantine-review.csv` 收录全部隔离边，不能把隔离边当作平台已生效关系。",
            "- 教材章映射采用正式导入报告确认的 `CURRICULUM_CONFIRMED` 口径；教材第 8、9 章为 `NO_PLATFORM_CHAPTER`，这是预期结构。",
            "- `MISSING_EVIDENCE`、`WRONG_DIRECTION`、`WRONG_ENDPOINT`、`UNSUPPORTED`、`DUPLICATE` 都只是待教师裁决的审计状态，不代表已经自动改库。",
            "",
            "## 安全边界",
            "",
            "- 本盘点没有写 MySQL、Neo4j、DeepGraph，也没有修改前端。",
            "- 数据库目标固定为 `127.0.0.1:3307/ai_course_platform`、课程 `4007`。",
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
    semantic_status_counts = payload.get("summary", {}).get(
        "semantic_relation_status_counts", {}
    )
    unresolved_semantic = sum(
        as_int(count)
        for status, count in semantic_status_counts.items()
        if status in SEMANTIC_RISK_STATUSES
    )
    if unresolved_semantic:
        return {
            "status": "TEACHER_SEMANTIC_REVIEW_REQUIRED",
            "ready_for_formal_import": False,
            "unresolved_semantic_relations": unresolved_semantic,
            "note": "结构边已入库，但语义边仍有待教师裁决项；不能宣称完整验收通过。",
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
    parser.add_argument(
        "--formal-relations",
        default="",
        help="可选：正式导入包的 final_relations.json，用于关联来源、教师裁决和审计编号",
    )
    parser.add_argument("--offline", action="store_true", help="只盘点本地资产，不连接数据库")
    parser.add_argument(
        "--allow-local-empty-password",
        action="store_true",
        help="仅用于已锁定的本机 3307 开发实例；显式允许空口令，不读取其他项目凭据",
    )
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
            password = (
                ""
                if args.allow_local_empty_password
                else password_from_environment()
            )
            if not password:
                if not args.allow_local_empty_password:
                    raise AuditError(
                        "缺少 MYSQL_PWD / MYSQL_ROOT_PASSWORD / SPRING_DATASOURCE_PASSWORD；"
                        "若确为锁定的本机 3307 空口令实例，可显式使用 "
                        "--allow-local-empty-password"
                    )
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
        formal_relation_index = (
            load_formal_relation_index(Path(args.formal_relations).expanduser().resolve())
            if args.formal_relations
            else None
        )
        analysis = build_analysis(
            textbook,
            textbook_chapters,
            standalone,
            database,
            formal_relation_index,
        )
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
