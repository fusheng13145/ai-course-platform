#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""课程域端点对象级权限静态审计。

用途：把 ``backend/src/main/java/com/aicourse`` 下所有 ``*Controller.java`` 的 HTTP 映射与
ACL 调用点抽出来，生成可复跑的端点矩阵，回答两个问题：

1. 课程域（课程/章节/资源/RAG/任务/考试/成绩/提交/学情）还有哪些端点
   **没有任何对象级权限信号**（无 ``@PreAuthorize``、无 ``CourseAccessControl``、
   无 ``ResourceAccessSupport``、无 ``AccessSupport`` 等）；
2. 每个端点的 ACL 信号是什么，便于人工复核“有信号但可能只判角色、不判对象”。

边界：这是**静态近似**，不是运行时授权证明。方法体里的动态调用、AOP、
过滤器链都可能补位；工具只负责把“明显没有校验”的端点挑出来，最终结论
仍以成对越权测试为准。

用法：
    python tools/ci/audit-course-endpoints.py
    python tools/ci/audit-course-endpoints.py --strict
    python tools/ci/audit-course-endpoints.py --output data/security-audit/course-endpoints.md

退出码：0 正常；1 ``--strict`` 下课程域存在无 ACL 信号端点；2 输入错误。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional

ROOT = Path(__file__).resolve().parents[2]
CONTROLLER_DIR = ROOT / "backend" / "src" / "main" / "java" / "com" / "aicourse"
DEFAULT_OUTPUT = ROOT / "data" / "security-audit" / "course-endpoints.md"

# 课程内容域：这些控制器的端点若没有对象级 ACL 信号，优先人工复核。
COURSE_DOMAIN = re.compile(
    r"(Course|Chapter|Resource|Rag|RAG|DeepGraph|Task|Exam|Grade|Submission|"
    r"Analytics|Knowledge|LearningPath|StudentLearning|Teacher)"
)

MAPPING_RE = re.compile(
    r"@(?P<verb>Get|Post|Put|Patch|Delete|Request)Mapping\s*(?:\((?P<args>.*?)\))?",
    re.S,
)
PATH_RE = re.compile(r'"([^"]*)"')
METHOD_NAME_RE = re.compile(
    r"\b(?:public|protected|private)\s+(?:[\w<>\[\], ?.]+?\s+)?(?P<name>\w+)\s*\("
)

# 只要出现任一信号，就认为该端点“有静态 ACL 线索”。宁可高估有、不可高估无。
ACL_SIGNALS: List[tuple[str, re.Pattern[str]]] = [
    ("@PreAuthorize", re.compile(r"@PreAuthorize\b")),
    ("CourseAccessControl", re.compile(r"\bcourseAccessControl\s*\.")),
    ("ResourceAccessSupport", re.compile(r"\bresourceAccessSupport\s*\.")),
    ("AdminScopeGuard", re.compile(r"\badminScopeGuard\s*\.")),
    ("AccessSupport", re.compile(r"\bAccessSupport\s*\.")),
    ("assert*", re.compile(r"\bassert[A-Z]\w*\s*\(")),
    ("require*", re.compile(r"\brequire[A-Z]\w*\s*\(")),
    ("canAccess*", re.compile(r"\bcanAccess\w*\s*\(")),
    ("hasApprovedEnrollment", re.compile(r"\bhasApprovedEnrollment\s*\(")),
    ("isAdmin/isTeacher/isStudent", re.compile(r"\bis(?:Admin|Teacher|Student)\s*\(")),
    ("assertRagCourseScope", re.compile(r"\bassertRagCourseScope\s*\(")),
    # 5A SC-03 增强：识别委托给 ApplicationService/Component 的 assert* 方法
    ("delegated-assert", re.compile(r"\b\w*(?:Service|Component|Support)\s*\.\s*assert[A-Z]\w*\s*\(")),
    # 5A SC-03 增强：识别查询过滤器中的对象归属条件（courseId/studentId/teacherId/collegeId）
    ("filter-path", re.compile(r"\.(?:eq|and|apply)\s*\([^)]*(?:courseId|studentId|teacherId|collegeId|course_id|student_id)")),
    # 5A SC-03 增强：识别统一权限校验组件方法
    ("permission-check", re.compile(r"\b\w*(?:AccessControl|AccessSupport|PermissionGuard|ScopeGuard)\s*\.\s*\w+\s*\(")),
]

METHOD_DEF_RE = re.compile(
    r"(?P<sig>(?:public|protected|private)\s+(?:static\s+)?(?:final\s+)?"
    r"[\w<>\[\], ?.]+?\s+(?P<name>\w+)\s*\([^;{]*\)\s*(?:throws [^{]+)?\{)"
)


def class_head(text: str) -> str:
    """类声明之前的注解区（类级 @PreAuthorize 等在这里）。"""
    class_idx = text.find("public class")
    return text[:class_idx] if class_idx > 0 else ""


def class_request_base(text: str) -> str:
    """取类级 ``@RequestMapping`` 的路径（无则空串）。"""
    head = class_head(text)
    if not head:
        return ""
    matches = list(MAPPING_RE.finditer(head))
    if not matches:
        return ""
    args = matches[-1].group("args") or ""
    paths = PATH_RE.findall(args)
    return paths[0] if paths else ""


def method_chunks(text: str) -> Iterable[tuple[str, str, str]]:
    """产出 ``(http_verb, mapping_args, chunk)``；chunk 含注解、签名与方法体。"""
    class_idx = text.find("public class")
    matches = [m for m in MAPPING_RE.finditer(text) if m.start() > class_idx]
    for i, match in enumerate(matches):
        end = matches[i + 1].start() if i + 1 < len(matches) else len(text)
        chunk = text[match.start():end]
        # 方法映射后必须能找到一个方法签名；否则是嵌套注解/伪匹配，跳过。
        if not METHOD_NAME_RE.search(chunk):
            continue
        yield match.group("verb"), match.group("args") or "", chunk


def http_verb(verb: str, args: str) -> str:
    if verb != "Request":
        return verb.upper()
    m = re.search(r"RequestMethod\.(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS)", args)
    return m.group(1) if m else "REQUEST"


def method_path(args: str) -> str:
    """取方法映射路径；``@RequestMapping(method=...)`` 无路径时返回空串。"""
    paths = PATH_RE.findall(args)
    return paths[0] if paths else ""


def acl_signals(chunk: str) -> List[str]:
    found: List[str] = []
    for label, pattern in ACL_SIGNALS:
        if pattern.search(chunk):
            found.append(label)
    return found


def _balanced_body(text: str, open_brace: int) -> str:
    depth = 0
    for i in range(open_brace, len(text)):
        ch = text[i]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return text[open_brace:i + 1]
    return text[open_brace:]


def helper_acl_map(text: str) -> Dict[str, List[str]]:
    """同文件私有/公有方法名 → 其方法体里的 ACL 信号。

    端点只调一个私有 helper（如 ``resolveChapterTree``）时，静态扫描不能只看
    端点方法体，否则会把“已收口”误报成“无 ACL”。
    """
    helpers: Dict[str, List[str]] = {}
    for match in METHOD_DEF_RE.finditer(text):
        brace = text.find("{", match.start())
        if brace < 0:
            continue
        body = _balanced_body(text, brace)
        signals = acl_signals(body)
        if signals:
            helpers[match.group("name")] = signals
    return helpers


def audit_file(path: Path) -> List[Dict[str, Any]]:
    text = path.read_text(encoding="utf-8")
    base = class_request_base(text)
    base_acl = acl_signals(class_head(text))
    helpers = helper_acl_map(text)
    rows: List[Dict[str, Any]] = []
    for verb, args, chunk in method_chunks(text):
        name_match = METHOD_NAME_RE.search(chunk)
        name = name_match.group("name") if name_match else "?"
        path_part = method_path(args)
        full_path = (base.rstrip("/") + "/" + path_part.lstrip("/")) if base else path_part
        if not full_path:
            full_path = "/"
        signals = set(base_acl + acl_signals(chunk))
        # 端点体只调私有 helper：把 helper 的 ACL 线索带上来，避免误报。
        for called in set(re.findall(r"\b(\w+)\s*\(", chunk)):
            if called != name and called in helpers:
                signals.add("via:" + called)
        rows.append({
            "controller": path.stem,
            "http": http_verb(verb, args),
            "path": full_path,
            "java_method": name,
            "acl": sorted(signals),
            "domain": bool(COURSE_DOMAIN.search(path.stem)),
        })
    return rows


def collect(directory: Path) -> List[Dict[str, Any]]:
    if not directory.is_dir():
        raise FileNotFoundError(f"controller 目录不存在：{directory}")
    rows: List[Dict[str, Any]] = []
    for path in sorted(directory.rglob("*Controller.java")):
        rows.extend(audit_file(path))
    return sorted(rows, key=lambda r: (r["controller"], r["path"], r["http"], r["java_method"]))


def render_markdown(rows: List[Dict[str, Any]], strict_failures: List[Dict[str, Any]]) -> str:
    domain_rows = [r for r in rows if r["domain"]]
    no_acl = [r for r in domain_rows if not r["acl"]]
    all_no_acl = [r for r in rows if not r["acl"]]
    lines = [
        "# 课程域端点对象级权限静态审计",
        "",
        "> 静态近似：只识别注解与显式 ACL 调用点；运行期 AOP/过滤器补位不在本表内。",
        "> 结论以成对越权测试为准，本表用于找“明显没校验”的端点。",
        "",
        "## 汇总",
        "",
        f"- 扫描端点：**{len(rows)}**",
        f"- 课程域端点：**{len(domain_rows)}**",
        f"- 课程域无 ACL 信号：**{len(no_acl)}**",
        f"- 全部无 ACL 信号：**{len(all_no_acl)}**",
        "",
    ]
    if no_acl:
        lines += ["## 课程域待人工复核（无静态 ACL 信号）", ""]
        lines += ["| 控制器 | 方法 | 路径 | Java 方法 |", "| --- | --- | --- | --- |"]
        for r in no_acl:
            lines.append(f"| {r['controller']} | {r['http']} | `{r['path']}` | `{r['java_method']}` |")
        lines.append("")
    else:
        lines += ["## 课程域待人工复核", "", "无——所有课程域端点至少有一个静态 ACL 信号。", ""]

    lines += ["## 课程域端点矩阵", ""]
    lines += ["| 控制器 | 方法 | 路径 | ACL 信号 |", "| --- | --- | --- | --- |"]
    for r in domain_rows:
        acl = "、".join(r["acl"]) if r["acl"] else "—"
        lines.append(f"| {r['controller']} | {r['http']} | `{r['path']}` | {acl} |")
    lines.append("")

    if all_no_acl:
        lines += ["## 附录：全控制器无 ACL 信号端点", ""]
        lines += ["| 控制器 | 方法 | 路径 | Java 方法 |", "| --- | --- | --- | --- |"]
        for r in all_no_acl:
            lines.append(f"| {r['controller']} | {r['http']} | `{r['path']}` | `{r['java_method']}` |")
        lines.append("")

    if strict_failures:
        lines += [
            "## `--strict` 结果：FAIL",
            "",
            f"课程域有 **{len(strict_failures)}** 个端点没有静态 ACL 信号。",
            "",
        ]
    else:
        lines += ["## `--strict` 结果：PASS", ""]
    return "\n".join(lines).rstrip() + "\n"


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="课程域端点对象级权限静态审计")
    parser.add_argument("--controllers", default=str(CONTROLLER_DIR), help="控制器目录")
    parser.add_argument("--output", default=str(DEFAULT_OUTPUT), help="Markdown 输出路径")
    parser.add_argument("--json", default="", help="可选 JSON 输出路径")
    parser.add_argument("--strict", action="store_true", help="课程域存在无 ACL 信号端点时退出 1")
    args = parser.parse_args(argv)

    try:
        rows = collect(Path(args.controllers))
    except FileNotFoundError as exc:
        print(f"[ERROR] {exc}", file=sys.stderr)
        return 2

    strict_failures = [r for r in rows if r["domain"] and not r["acl"]]
    markdown = render_markdown(rows, strict_failures)
    output = Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(markdown, encoding="utf-8", newline="\n")

    if args.json:
        json_path = Path(args.json)
        json_path.parent.mkdir(parents=True, exist_ok=True)
        json_path.write_text(json.dumps(rows, ensure_ascii=False, indent=2), encoding="utf-8", newline="\n")

    print(f"扫描端点：{len(rows)}；课程域：{sum(1 for r in rows if r['domain'])}；"
          f"课程域无 ACL 信号：{len(strict_failures)}")
    print(f"报告：{output}")
    if args.strict and strict_failures:
        for r in strict_failures:
            print(f"[FAIL] {r['controller']} {r['http']} {r['path']} ({r['java_method']})")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
