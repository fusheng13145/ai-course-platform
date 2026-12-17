# -*- coding: utf-8 -*-
"""《计算机网络》教材接入 v2：默认只读盘点，显式 --apply 才写入。

安全边界：
  1. 默认模式只读取本地教材，不访问网络、不写数据库。
  2. DOCX 必须是真实 OOXML 文件；伪装成 .docx 的纯文本会被拒绝。
  3. 使用 /api/v1/deepgraph/ingest-file 原样上传二进制，不再把 DOCX 当 UTF-8 文本。
  4. 默认要求完整识别 9 章；任何章节门禁失败都会在写入前终止。
  5. --apply 只允许连接 loopback DeepGraph；远程目标必须额外显式 --allow-remote。

示例：
  # 只读盘点（默认）
  python tools/db/ingest-textbook-deepgraph.py ^
      --textbook "D:/教材/计算机网络第八版.docx" ^
      --report data/kg-audit/computer-network/inventory.json

  # 上传文档并逐章建图（显式写入）
  python tools/db/ingest-textbook-deepgraph.py ^
      --textbook "D:/教材/计算机网络第八版.docx" ^
      --apply --report data/kg-audit/computer-network/apply.json

  # 文档已上传、章节图谱中途失败时，仅续跑逐章建图
  python tools/db/ingest-textbook-deepgraph.py ^
      --textbook "D:/教材/计算机网络第八版.docx" ^
      --apply --resume-graphs
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Tuple


DEFAULT_BASE_URL = "http://127.0.0.1:8600"
DEFAULT_COURSE_ID = 4178
DEFAULT_EXPECTED_CHAPTERS = 9
MIN_CHAPTER_BODY_CHARS = 20
SCHEMA_VERSION = 1

_CHAPTER_RE = re.compile(
    r"^[\t \u3000]*第[\t \u3000]*"
    r"([一二三四五六七八九十百零〇两\d]{1,4})[\t \u3000]*章"
    r"[\t \u3000]*([^\r\n，。！？；：]{0,40}?)[\t \u3000]*$",
    re.MULTILINE,
)
_BATCH_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,119}$")
_W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"


@dataclass(frozen=True)
class ChapterRecord:
    label: str
    title: str
    start: int
    end: int
    body_chars: int
    occurrence: int

    def as_dict(self) -> Dict[str, Any]:
        return {
            "label": self.label,
            "title": self.title,
            "start": self.start,
            "end": self.end,
            "body_chars": self.body_chars,
            "occurrence": self.occurrence,
        }


@dataclass
class HttpResult:
    status: int
    body: Dict[str, Any]

    @property
    def ok(self) -> bool:
        return 200 <= self.status < 300


def _now_iso() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_text(text: str) -> str:
    return sha256_bytes(text.encode("utf-8"))


def normalize_text(text: str) -> str:
    text = (text or "").replace("\r\n", "\n").replace("\r", "\n")
    lines = [line.rstrip().lstrip("\ufeff") for line in text.split("\n")]
    while lines and not lines[0].strip():
        lines.pop(0)
    while lines and not lines[-1].strip():
        lines.pop()
    return "\n".join(lines)


def decode_plain_text(raw: bytes) -> Optional[str]:
    for encoding in ("utf-8-sig", "utf-8", "gb18030"):
        try:
            return raw.decode(encoding)
        except UnicodeDecodeError:
            continue
    return None


def extract_ooxml_paragraphs_bytes(raw: bytes) -> Tuple[List[str], str]:
    """从 OOXML 字节读取主文档段落；不依赖第三方库，适合写入前门禁。"""
    try:
        with zipfile.ZipFile(io.BytesIO(raw)) as archive:
            names = set(archive.namelist())
            if "[Content_Types].xml" not in names or "word/document.xml" not in names:
                raise ValueError("ZIP 容器缺少 Word 必需的 [Content_Types].xml 或 word/document.xml")
            xml_bytes = archive.read("word/document.xml")
    except zipfile.BadZipFile as exc:
        raise ValueError(f"DOCX 不是有效 OOXML ZIP：{exc}") from exc

    try:
        root = ET.fromstring(xml_bytes)
    except ET.ParseError as exc:
        raise ValueError(f"DOCX word/document.xml 无法解析：{exc}") from exc

    paragraphs: List[str] = []
    for paragraph in root.iter(f"{{{_W_NS}}}p"):
        pieces: List[str] = []
        for node in paragraph.iter():
            if node.tag == f"{{{_W_NS}}}t" and node.text:
                pieces.append(node.text)
            elif node.tag == f"{{{_W_NS}}}tab":
                pieces.append("\t")
            elif node.tag in {f"{{{_W_NS}}}br", f"{{{_W_NS}}}cr"}:
                pieces.append("\n")
        text = "".join(pieces).strip()
        if text:
            paragraphs.append(text)
    return paragraphs, "\n".join(paragraphs)


def extract_ooxml_paragraphs(path: Path) -> Tuple[List[str], str]:
    return extract_ooxml_paragraphs_bytes(path.read_bytes())


def chapter_inventory(text: str) -> List[ChapterRecord]:
    matches = list(_CHAPTER_RE.finditer(text))
    counts: Dict[str, int] = {}
    records: List[ChapterRecord] = []
    for index, match in enumerate(matches):
        label = f"第{match.group(1)}章"
        title = (match.group(2) or "").strip()
        counts[label] = counts.get(label, 0) + 1
        end = matches[index + 1].start() if index + 1 < len(matches) else len(text)
        records.append(
            ChapterRecord(
                label=label,
                title=title,
                start=match.start(),
                end=end,
                body_chars=max(0, end - match.start()),
                occurrence=counts[label],
            )
        )
    return records


def collapse_chapters(records: Iterable[ChapterRecord]) -> List[Dict[str, Any]]:
    collapsed: Dict[str, Dict[str, Any]] = {}
    order: List[str] = []
    for record in records:
        if record.label not in collapsed:
            order.append(record.label)
            collapsed[record.label] = {
                "label": record.label,
                "titles": [],
                "occurrence_count": 0,
                "max_body_chars": 0,
                "first_start": record.start,
                "selected_start": record.start,
                "selected_title": record.title,
                "selected_occurrence": record.occurrence,
            }
        item = collapsed[record.label]
        if record.title and record.title not in item["titles"]:
            item["titles"].append(record.title)
        item["occurrence_count"] += 1
        if record.body_chars > item["max_body_chars"]:
            item["max_body_chars"] = record.body_chars
            item["selected_start"] = record.start
            item["selected_title"] = record.title
            item["selected_occurrence"] = record.occurrence
    for item in collapsed.values():
        selected_title = item["selected_title"]
        item["titles"] = [selected_title] + [
            title for title in item["titles"] if title != selected_title
        ]
    return [collapsed[label] for label in order]


def inspect_textbook_bytes(
    raw: bytes,
    file_name: str,
) -> Dict[str, Any]:
    if not raw:
        raise ValueError("教材文件为空")

    suffix = Path(file_name).suffix.lower()
    if suffix not in {".docx", ".txt"}:
        raise ValueError(f"当前盘点只接受 DOCX/TXT，收到：{suffix or '<无扩展名>'}")

    if suffix == ".txt" or not zipfile.is_zipfile(io.BytesIO(raw)):
        decoded = decode_plain_text(raw)
        if decoded is None:
            raise ValueError("不是有效 OOXML DOCX，且无法按 UTF-8/GB18030 解码为纯文本")
        kind = "plain_text"
        paragraphs = [line.strip() for line in decoded.splitlines() if line.strip()]
        text = decoded
        extension_matches_content = suffix == ".txt"
    else:
        paragraphs, text = extract_ooxml_paragraphs_bytes(raw)
        kind = "ooxml_docx"
        extension_matches_content = suffix == ".docx"

    normalized = normalize_text(text)
    if not normalized.strip():
        raise ValueError("教材未解析出任何正文")
    chapter_records = chapter_inventory(normalized)
    chapters = collapse_chapters(chapter_records)
    return {
        "path": "",
        "file_name": file_name,
        "size_bytes": len(raw),
        "sha256": sha256_bytes(raw),
        "content_kind": kind,
        "extension_matches_content": extension_matches_content,
        "paragraph_count": len(paragraphs),
        "body_chars": len(normalized),
        "body_sha256": sha256_text(normalized),
        "chapter_count": len(chapters),
        "chapters": chapters,
        "chapter_occurrences": [record.as_dict() for record in chapter_records],
    }


def inspect_textbook(path: Path) -> Dict[str, Any]:
    if not path.exists() or not path.is_file():
        raise ValueError(f"教材文件不存在或不是普通文件：{path}")
    inventory = inspect_textbook_bytes(path.read_bytes(), path.name)
    inventory["path"] = str(path.resolve())
    return inventory


def read_zip_member(zip_path: Path, member_name: str) -> Tuple[bytes, str]:
    if not zip_path.exists() or not zip_path.is_file():
        raise ValueError(f"压缩包不存在或不是普通文件：{zip_path}")
    if not member_name:
        raise ValueError("--zip-member 不能为空")
    try:
        with zipfile.ZipFile(zip_path) as archive:
            member = archive.getinfo(member_name)
            if member.is_dir():
                raise ValueError(f"ZIP 成员不是文件：{member_name}")
            raw = archive.read(member)
    except KeyError as exc:
        raise ValueError(f"压缩包中找不到成员：{member_name}") from exc
    except zipfile.BadZipFile as exc:
        raise ValueError(f"不是有效 ZIP：{zip_path}") from exc
    return raw, Path(member_name).name


def inspect_textbook_zip_member(zip_path: Path, member_name: str) -> Dict[str, Any]:
    raw, file_name = read_zip_member(zip_path, member_name)
    inventory = inspect_textbook_bytes(raw, file_name)
    inventory["path"] = f"{zip_path.resolve()}!{member_name}"
    inventory["source_archive_path"] = str(zip_path.resolve())
    inventory["source_archive_sha256"] = sha256_bytes(zip_path.read_bytes())
    inventory["source_member"] = member_name
    return inventory


def validate_inventory(
    inventory: Dict[str, Any],
    expected_chapters: int,
) -> None:
    if inventory["content_kind"] != "ooxml_docx":
        raise ValueError(
            "权威教材必须是真实 OOXML DOCX；当前文件实际是纯文本。"
            "请改用 Word 原件，不能用仅改了扩展名的文本文件。"
        )
    if not inventory["extension_matches_content"]:
        raise ValueError("文件扩展名与实际内容不一致")
    if inventory["chapter_count"] != expected_chapters:
        labels = [item["label"] for item in inventory["chapters"]]
        raise ValueError(
            f"章节门禁未通过：期望 {expected_chapters} 章，"
            f"实际识别 {inventory['chapter_count']} 章 {labels}"
        )
    weak = [
        item["label"]
        for item in inventory["chapters"]
        if item.get("max_body_chars", 0) < MIN_CHAPTER_BODY_CHARS
    ]
    if weak:
        raise ValueError(
            "章节门禁未通过：以下章号没有达到最低正文长度 "
            f"{MIN_CHAPTER_BODY_CHARS}：{weak}"
        )


def normalize_document_name(raw_name: str, source_name: str) -> str:
    source_path = Path(source_name)
    name = (raw_name or source_path.name).strip()
    if not name:
        raise ValueError("document_name 不能为空")
    if not Path(name).suffix:
        name = f"{name}{source_path.suffix.lower()}"
    if Path(name).suffix.lower() != source_path.suffix.lower():
        raise ValueError(
            f"document_name 扩展名 {Path(name).suffix} 与教材 {source_path.suffix} 不一致"
        )
    if any(char in name for char in '\\/:*?"<>|\r\n'):
        raise ValueError("document_name 不能包含路径分隔符或 Windows 文件名非法字符")
    return name


def make_batch_id(
    course_id: int,
    textbook_sha256: str,
    now: Optional[datetime] = None,
) -> str:
    current = now or datetime.now(timezone.utc)
    stamp = current.astimezone(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    return f"kg-cn-{course_id}-{stamp}-{textbook_sha256[:12]}"


def validate_batch_id(batch_id: str) -> str:
    if not _BATCH_RE.fullmatch(batch_id or ""):
        raise ValueError("batch_id 只能包含字母、数字、点、下划线和连字符，长度 1-120")
    return batch_id


def target_is_loopback(base_url: str) -> bool:
    host = (urllib.parse.urlparse(base_url).hostname or "").lower()
    return host in {"127.0.0.1", "localhost", "::1"}


def _read_http_response(response: Any) -> HttpResult:
    raw = response.read().decode("utf-8", errors="replace")
    try:
        body = json.loads(raw)
    except json.JSONDecodeError:
        body = {"_raw": raw[:1000]}
    return HttpResult(status=int(getattr(response, "status", 200)), body=body)


def http_json(
    method: str,
    url: str,
    body: Optional[Dict[str, Any]] = None,
    timeout: float = 1800,
    headers: Optional[Dict[str, str]] = None,
) -> HttpResult:
    data = None
    final_headers = dict(headers or {})
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        final_headers.setdefault("Content-Type", "application/json; charset=utf-8")
    request = urllib.request.Request(url, data=data, method=method, headers=final_headers)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return _read_http_response(response)
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        try:
            parsed = json.loads(raw)
        except json.JSONDecodeError:
            parsed = {"_raw": raw[:1000]}
        return HttpResult(status=exc.code, body=parsed)


def http_upload(
    url: str,
    content: bytes,
    content_type: str,
    timeout: float = 1800,
    headers: Optional[Dict[str, str]] = None,
) -> HttpResult:
    final_headers = dict(headers or {})
    final_headers.setdefault("Content-Type", content_type)
    final_headers.setdefault("Content-Length", str(len(content)))
    request = urllib.request.Request(url, data=content, method="POST", headers=final_headers)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return _read_http_response(response)
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        try:
            parsed = json.loads(raw)
        except json.JSONDecodeError:
            parsed = {"_raw": raw[:1000]}
        return HttpResult(status=exc.code, body=parsed)


def ingestion_url(
    base_url: str,
    course_id: int,
    document_name: str,
) -> str:
    query = urllib.parse.urlencode(
        {
            "course_id": course_id,
            "document_name": document_name,
            "build_hierarchical": "true",
            "build_global": "false",
            "build_chapter": "true",
        }
    )
    return f"{base_url.rstrip('/')}/api/v1/deepgraph/ingest-file?{query}"


def content_type_for(path: Path) -> str:
    return {
        ".docx": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        ".txt": "text/plain; charset=utf-8",
    }.get(path.suffix.lower(), "application/octet-stream")


def _find_document(
    documents_body: Dict[str, Any],
    stored_name: str,
) -> Optional[Dict[str, Any]]:
    for document in documents_body.get("documents") or []:
        if document.get("document_name") == stored_name:
            return document
    return None


def _check_health(result: HttpResult) -> None:
    if not result.ok:
        raise RuntimeError(f"DeepGraph 健康检查 HTTP {result.status}: {_summarize(result.body)}")
    engine = result.body.get("engine") or {}
    if not engine.get("available"):
        raise RuntimeError(
            "DeepGraph 引擎不可用："
            f"engine.available={engine.get('available')} "
            f"dep_errors={engine.get('dep_errors')}"
        )


def _summarize(body: Dict[str, Any], limit: int = 800) -> str:
    return json.dumps(body, ensure_ascii=False)[:limit]


def _write_report(report: Dict[str, Any], report_path: Optional[Path]) -> None:
    if report_path is None:
        return
    report_path.parent.mkdir(parents=True, exist_ok=True)
    temporary = report_path.with_suffix(f"{report_path.suffix}.tmp")
    temporary.write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    os.replace(temporary, report_path)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="《计算机网络》真实 DOCX 安全接入 v2（默认 dry-run）"
    )
    parser.add_argument(
        "--textbook",
        required=True,
        help="权威 DOCX/TXT 文件路径，或包含教材的 ZIP 路径",
    )
    parser.add_argument(
        "--zip-member",
        default="",
        help="教材位于 ZIP 中时，直接读取该成员，不落盘解压",
    )
    parser.add_argument("--course-id", type=int, default=DEFAULT_COURSE_ID)
    parser.add_argument(
        "--document-name",
        default="",
        help="DeepGraph 文档名；默认取教材文件名，必须保留 .docx 扩展名",
    )
    parser.add_argument("--base-url", default=DEFAULT_BASE_URL)
    parser.add_argument("--expected-chapters", type=int, default=DEFAULT_EXPECTED_CHAPTERS)
    parser.add_argument("--batch-id", default="", help="留空时按 UTC 时间和教材 SHA-256 自动生成")
    parser.add_argument("--report", default="", help="JSON 报告路径")
    parser.add_argument("--timeout", type=float, default=1800)
    parser.add_argument("--apply", action="store_true", help="执行真实写入；未给出时永不访问网络")
    parser.add_argument("--ingest-only", action="store_true", help="apply 时只上传文档，不构建章节图谱")
    parser.add_argument("--resume-graphs", action="store_true", help="apply 时跳过上传，只续跑章节图谱")
    parser.add_argument("--allow-remote", action="store_true", help="允许 apply 连接非 loopback 地址")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.course_id < 1:
        parser.error("--course-id 必须为正整数")
    if args.expected_chapters < 1:
        parser.error("--expected-chapters 必须为正整数")
    if args.ingest_only and args.resume_graphs:
        parser.error("--ingest-only 与 --resume-graphs 不能同时使用")
    if not args.apply and (args.ingest_only or args.resume_graphs):
        parser.error("--ingest-only / --resume-graphs 仅能与 --apply 一起使用")
    if args.apply and not target_is_loopback(args.base_url) and not args.allow_remote:
        parser.error("写入目标不是 loopback；如确需远程执行，必须额外显式 --allow-remote")

    textbook_path = Path(args.textbook).expanduser()
    source_name = Path(args.zip_member).name if args.zip_member else textbook_path.name
    document_name = normalize_document_name(args.document_name, source_name)
    report_path = Path(args.report).expanduser() if args.report else None
    started = time.time()
    report: Dict[str, Any] = {
        "schema_version": SCHEMA_VERSION,
        "generated_at": _now_iso(),
        "mode": (
            "resume-graphs"
            if args.apply and args.resume_graphs
            else "ingest-only"
            if args.apply and args.ingest_only
            else "apply"
            if args.apply
            else "dry-run"
        ),
        "batch_id": "",
        "target": {
            "base_url": args.base_url.rstrip("/"),
            "course_id": args.course_id,
            "document_name": document_name,
            "loopback": target_is_loopback(args.base_url),
            "expected_chapters": args.expected_chapters,
        },
        "textbook": {},
        "operations": [],
        "result": {"status": "planned"},
    }

    try:
        inventory = (
            inspect_textbook_zip_member(textbook_path, args.zip_member)
            if args.zip_member
            else inspect_textbook(textbook_path)
        )
        validate_inventory(inventory, args.expected_chapters)
        batch_id = validate_batch_id(
            args.batch_id or make_batch_id(args.course_id, inventory["sha256"])
        )
        stored_name = f"course{args.course_id}_{document_name}"
        endpoint_base = f"{args.base_url.rstrip('/')}/api/v1/deepgraph"
        upload_url = ingestion_url(
            args.base_url,
            args.course_id,
            document_name,
        )
        report["batch_id"] = batch_id
        report["textbook"] = inventory
        report["target"]["stored_as"] = stored_name
        report["operations"] = [
            {
                "operation": "verify-local-docx-sha256-and-9-chapters",
                "status": "passed",
            },
            {
                "operation": "upload-document-binary",
                "endpoint": upload_url,
                "status": "planned" if not args.apply or args.resume_graphs else "pending",
            },
            {
                "operation": "build-chapter-graphs",
                "chapters": [
                    f"{item['label']} {item['titles'][0] if item['titles'] else ''}".strip()
                    for item in inventory["chapters"]
                ],
                "status": "skipped" if args.ingest_only else "planned",
            },
        ]

        print(f"[PASS] 本地教材：{inventory['path']}")
        print(f"       sha256={inventory['sha256']}")
        print(
            f"       kind={inventory['content_kind']} "
            f"paragraphs={inventory['paragraph_count']} "
            f"chars={inventory['body_chars']} chapters={inventory['chapter_count']}"
        )
        print(f"       batch_id={batch_id}")
        for item in inventory["chapters"]:
            title = item["titles"][0] if item["titles"] else ""
            print(f"       {item['label']} {title} (occurrences={item['occurrence_count']})")

        if not args.apply:
            report["result"]["status"] = "dry-run-passed"
            print("[DRY-RUN] 未访问网络、未写入图谱。确认权威教材后再加 --apply。")
            _write_report(report, report_path)
            return 0

        health = http_json(
            "GET",
            f"{endpoint_base}/health",
            timeout=min(args.timeout, 120),
        )
        _check_health(health)
        request_headers = {"X-KG-Batch-ID": batch_id}

        if args.resume_graphs:
            report["operations"][1]["status"] = "skipped:resume"
            document_name_for_graph = document_name
        else:
            content = (
                read_zip_member(textbook_path, args.zip_member)[0]
                if args.zip_member
                else textbook_path.read_bytes()
            )
            uploaded = http_upload(
                upload_url,
                content,
                content_type_for(Path(source_name)),
                timeout=args.timeout,
                headers=request_headers,
            )
            report["upload_result"] = {
                "http_status": uploaded.status,
                "body": uploaded.body,
            }
            if not uploaded.ok or uploaded.body.get("success") is not True:
                raise RuntimeError(
                    f"文档上传失败 HTTP {uploaded.status}: {_summarize(uploaded.body)}"
                )
            if uploaded.body.get("course_id") != args.course_id:
                raise RuntimeError(
                    f"服务端回传 course_id={uploaded.body.get('course_id')}，"
                    f"与目标 {args.course_id} 不一致"
                )
            if uploaded.body.get("chapters") != args.expected_chapters:
                raise RuntimeError(
                    f"服务端切分 {uploaded.body.get('chapters')} 章，"
                    f"与门禁 {args.expected_chapters} 章不一致"
                )
            stored_name = uploaded.body.get("stored_as") or stored_name
            document_name_for_graph = uploaded.body.get("document_name") or document_name
            report["target"]["stored_as"] = stored_name
            report["operations"][1]["status"] = "passed"
            print(
                f"[PASS] 上传成功 stored_as={stored_name} "
                f"chunks={uploaded.body.get('chunk_count')}"
            )

        documents = http_json(
            "GET",
            f"{endpoint_base}/documents?"
            f"{urllib.parse.urlencode({'course_id': args.course_id, 'page_size': 200})}",
            timeout=min(args.timeout, 120),
        )
        if not documents.ok:
            raise RuntimeError(
                f"章节清单读取失败 HTTP {documents.status}: {_summarize(documents.body)}"
            )
        document = _find_document(documents.body, stored_name)
        if document is None:
            raise RuntimeError(f"服务端文档列表中找不到 {stored_name}")
        chapter_names = list(document.get("chapter_names") or [])
        if document.get("chapters_count") != args.expected_chapters:
            raise RuntimeError(
                f"服务端文档章节数 {document.get('chapters_count')} "
                f"与门禁 {args.expected_chapters} 不一致"
            )
        report["document_check"] = document
        print(f"[PASS] 文档章节核验：{len(chapter_names)} 章")

        if args.ingest_only:
            report["operations"][2]["status"] = "skipped:ingest-only"
            report["result"]["status"] = "ingest-success"
            _write_report(report, report_path)
            print("[DONE] 仅完成文档上传；章节图谱未运行。")
            return 0

        chapter_results: List[Dict[str, Any]] = []
        for index, chapter_name in enumerate(chapter_names, start=1):
            print(f"[{index}/{len(chapter_names)}] 建图 {chapter_name} ...")
            result = http_json(
                "POST",
                f"{endpoint_base}/chapter-graph",
                body={
                    "course_id": args.course_id,
                    "document_name": document_name_for_graph,
                    "chapter_name": chapter_name,
                },
                timeout=args.timeout,
                headers=request_headers,
            )
            item = {
                "chapter": chapter_name,
                "http_status": result.status,
                "body": result.body,
            }
            chapter_results.append(item)
            report["chapter_graph_results"] = chapter_results
            if not result.ok or result.body.get("success") is not True:
                report["operations"][2]["status"] = f"failed-at:{chapter_name}"
                raise RuntimeError(
                    f"章节建图失败「{chapter_name}」HTTP {result.status}: "
                    f"{_summarize(result.body)}"
                )
            print(
                f"       nodes={result.body.get('nodes')} "
                f"edges={result.body.get('edges')} "
                f"neo4j={result.body.get('neo4j_synced')}"
            )

        report["operations"][2]["status"] = "passed"
        report["result"] = {
            "status": "success",
            "elapsed_seconds": round(time.time() - started, 3),
        }
        _write_report(report, report_path)
        print(
            f"[DONE] {len(chapter_results)}/{len(chapter_names)} 章建图完成，"
            f"耗时 {time.time() - started:.0f}s"
        )
        return 0
    except Exception as exc:
        report["result"] = {
            "status": "failed",
            "error": f"{type(exc).__name__}: {exc}",
            "elapsed_seconds": round(time.time() - started, 3),
        }
        _write_report(report, report_path)
        print(f"[FAIL] {type(exc).__name__}: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    sys.exit(main())
