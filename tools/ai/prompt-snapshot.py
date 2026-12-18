# -*- coding: utf-8 -*-
"""提示词全文快照与哈希归档（X-06 剩余项）。

背景：`prompt-registry.json` 只登记 key/version/source/description，不含提示词全文，
因此“版本号没变但措辞被改”无法被发现。本工具按 key 从源码中抽取提示词字面量，
归档全文与 SHA-256；`--check` 与归档比对，措辞改动而未重新归档即失败。

用法：
    python tools/ai/prompt-snapshot.py --write    # 重新生成归档
    python tools/ai/prompt-snapshot.py --check    # 校验归档与源码一致（CI/提交前）
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REGISTRY = ROOT / "backend" / "src" / "main" / "resources" / "prompts" / "prompt-registry.json"
ARCHIVE_JSON = ROOT / "docs" / "operations" / "active" / "prompt-snapshots.json"
ARCHIVE_MD = ROOT / "docs" / "operations" / "active" / "x06-prompt-snapshots.md"

AI_DIR = "backend/src/main/java/com/aicourse/ai/domain"
AI_APP_DIR = "backend/src/main/java/com/aicourse/ai/application"

# key -> [(相对文件, 起始标记, 结束标记)]；结束标记所在行不计入。
SEGMENTS: dict[str, list[tuple[str, str, str]]] = {
    "rag": [
        # 拒答停止条款是常量（不在方法体内），单独切一段，否则“改了硬约束”快照看不出来
        (f"{AI_DIR}/AiRagComponent.java",
         "private static final String REFUSAL_STOP_CLAUSE",
         "private final CourseEvidenceComponent evidence;"),
        (f"{AI_DIR}/AiRagComponent.java",
         "private QaAnswerVO answerFromRetrieval",
         "String raw = refusalLeakGuard.sanitize("),
        (f"{AI_DIR}/AiRagComponent.java",
         "private FallbackContext buildFallbackContext",
         "private record FallbackContext"),
    ],
    "qa_stream": [
        (f"{AI_DIR}/AiDialogueComponent.java",
         "private String buildGrounding",
         "return sb.toString();"),
    ],
    "question": [
        (f"{AI_DIR}/AiDialogueComponent.java",
         "String prompt = String.format(",
         'AiCoreComponent.orDefault(type, "SINGLE_CHOICE"));'),
        (f"{AI_DIR}/AiDialogueComponent.java",
         "private String withGrounding",
         "return sb.toString();"),
    ],
    "chat": [
        (f"{AI_DIR}/AiDialogueComponent.java",
         "private String buildGrounding",
         "return sb.toString();"),
        (f"{AI_DIR}/AiDialogueComponent.java",
         "private static String joinPrompts",
         "return hasGrounding ? grounding : null;"),
    ],
    "content": [
        (f"{AI_DIR}/AiDialogueComponent.java",
         "public String generateContent",
         'return core.completeAndSanitize(core.buildMessages(prompt, null), 0.7, "content");'),
        (f"{AI_DIR}/AiDialogueComponent.java",
         "public String generateSummary",
         'return core.completeAndSanitize(core.buildMessages(prompt, null), 0.3, "content");'),
    ],
    "plagiarism": [
        (f"{AI_DIR}/AiDialogueComponent.java",
         "public String checkPlagiarism",
         '0.2, "plagiarism");'),
    ],
    "recommend": [
        (f"{AI_DIR}/AiStructuredComponent.java",
         "public String recommendLearningJson",
         "public String recommendLearningWithContext"),
    ],
    "extract_graph": [
        (f"{AI_DIR}/AiStructuredComponent.java",
         "public String extractKnowledgeGraphJson",
         "private String withGrounding"),
    ],
    "analyze": [
        (f"{AI_DIR}/AiStructuredComponent.java",
         "public String generateLearningAdviceJson",
         "public String analyzeAnomaliesJson"),
        (f"{AI_DIR}/AiStructuredComponent.java",
         "public String analyzeWeakPointsJson",
         "public String recommendQuestionsJson"),
    ],
    "hint_l1": [
        (f"{AI_APP_DIR}/NetworkTutorService.java",
         "private String buildHintPrompt",
         "==================== 计算题生成与步骤评分"),
    ],
    "hint_l2": [
        (f"{AI_APP_DIR}/NetworkTutorService.java",
         "private String buildHintPrompt",
         "==================== 计算题生成与步骤评分"),
    ],
    "hint_l3": [
        (f"{AI_APP_DIR}/NetworkTutorService.java",
         "private String buildHintPrompt",
         "==================== 计算题生成与步骤评分"),
    ],
}

# Java 字符串字面量（含转义）；不跨越行尾。
LITERAL = re.compile(r'"((?:[^"\\\\]|\\\\.)*)"')
ESCAPES = {"n": "\n", "t": "\t", "r": "\r", '"': '"', "\\": "\\"}


def scan_java_literals(source: str) -> list[str]:
    """逐字符扫描 Java 源码，只取双引号字符串字面量。

    不能按行 `split("//")`：`"http://..."`、`"//"` 之类会截断字符串，而带引号的注释又会
    被误当成字面量。因此这里做最小状态机（字符串 / 字符 / 行注释 / 块注释）。
    """
    out: list[str] = []
    i, n = 0, len(source)
    while i < n:
        ch = source[i]
        if ch == "/" and i + 1 < n and source[i + 1] == "/":
            end = source.find("\n", i)
            i = n if end == -1 else end + 1
            continue
        if ch == "/" and i + 1 < n and source[i + 1] == "*":
            end = source.find("*/", i + 2)
            i = n if end == -1 else end + 2
            continue
        if ch == "'":
            i += 1
            while i < n and source[i] != "'":
                i += 2 if source[i] == "\\" else 1
            i += 1
            continue
        if ch == '"':
            i += 1
            buf: list[str] = []
            while i < n and source[i] != '"':
                if source[i] == "\\" and i + 1 < n:
                    buf.append(ESCAPES.get(source[i + 1], source[i + 1]))
                    i += 2
                    continue
                buf.append(source[i])
                i += 1
            i += 1
            out.append("".join(buf))
            continue
        i += 1
    return out


def _unescape(raw: str) -> str:
    out: list[str] = []
    i = 0
    while i < len(raw):
        ch = raw[i]
        if ch == "\\" and i + 1 < len(raw):
            nxt = raw[i + 1]
            out.append(ESCAPES.get(nxt, nxt))
            i += 2
            continue
        out.append(ch)
        i += 1
    return "".join(out)


def extract_segment(rel_path: str, start_marker: str, end_marker: str) -> str:
    path = ROOT / rel_path
    lines = path.read_text(encoding="utf-8").splitlines()
    start = next((i for i, line in enumerate(lines) if start_marker in line), None)
    if start is None:
        raise ValueError(f"{rel_path} 未找到起始标记：{start_marker}")
    end = next((i for i in range(start + 1, len(lines)) if end_marker in lines[i]), None)
    if end is None:
        raise ValueError(f"{rel_path} 未找到结束标记：{end_marker}")
    literals: list[str] = []
    literals.extend(scan_java_literals("\n".join(lines[start:end])))
    return "\n".join(literals)


def extract_prompt(key: str) -> tuple[str, list[str]]:
    segments = SEGMENTS.get(key)
    if not segments:
        raise KeyError(f"未定义抽取规则：{key}")
    texts: list[str] = []
    files: list[str] = []
    for rel_path, start_marker, end_marker in segments:
        texts.append(extract_segment(rel_path, start_marker, end_marker))
        if rel_path not in files:
            files.append(rel_path)
    return "\n".join(texts), files


def digest(text: str) -> str:
    normalized = text.replace("\r\n", "\n").strip()
    return hashlib.sha256(normalized.encode("utf-8")).hexdigest()


def registry_keys() -> list[tuple[str, str]]:
    data = json.loads(REGISTRY.read_text(encoding="utf-8"))
    return [(p["key"], p["version"]) for p in data["prompts"]]


def build_archive() -> dict:
    entries = []
    for key, version in registry_keys():
        text, files = extract_prompt(key)
        entries.append({
            "key": key,
            "version": version,
            "files": files,
            "chars": len(text),
            "sha256": digest(text),
            "text": text,
        })
    return {
        "generatedAt": date.today().isoformat(),
        "registry": str(REGISTRY.relative_to(ROOT)).replace("\\", "/"),
        "algorithm": "sha256(normalize_crlf_strip(text))",
        "entries": entries,
    }


def _md_cell(text: str) -> str:
    return text.replace("|", "\\|")


def render_markdown(archive: dict) -> str:
    lines = [
        "# 提示词全文快照与哈希归档（X-06）",
        "",
        f"生成日期：{archive['generatedAt']}　算法：`{archive['algorithm']}`",
        "",
        "由 `python tools/ai/prompt-snapshot.py --write` 生成；"
        "`--check` 校验源码提示词与归档一致，措辞改动未重新归档即失败。",
        "",
        "| key | 版本 | 字符数 | SHA-256（前 16 位） | 源文件 |",
        "| --- | --- | --- | --- | --- |",
    ]
    for e in archive["entries"]:
        lines.append(
            f"| `{e['key']}` | {e['version']} | {e['chars']} | `{e['sha256'][:16]}` | "
            f"{'<br>'.join(e['files'])} |"
        )
    lines.append("")
    for e in archive["entries"]:
        lines.append(f"## {e['key']} · {e['version']}")
        lines.append("")
        lines.append(f"- SHA-256：`{e['sha256']}`")
        lines.append(f"- 字符数：{e['chars']}")
        lines.append("")
        lines.append("```text")
        lines.append(e["text"])
        lines.append("```")
        lines.append("")
    return "\n".join(lines)


def write_archive() -> int:
    archive = build_archive()
    ARCHIVE_JSON.parent.mkdir(parents=True, exist_ok=True)
    ARCHIVE_JSON.write_text(json.dumps(archive, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    ARCHIVE_MD.write_text(render_markdown(archive), encoding="utf-8")
    print(f"[prompt-snapshot] 已写入 {ARCHIVE_JSON.relative_to(ROOT)} 与 {ARCHIVE_MD.relative_to(ROOT)}"
          f"（{len(archive['entries'])} 个 key）")
    return 0


def check_archive() -> int:
    if not ARCHIVE_JSON.exists():
        print("[prompt-snapshot] 归档缺失，请先运行 --write", file=sys.stderr)
        return 1
    archived = {e["key"]: e for e in json.loads(ARCHIVE_JSON.read_text(encoding="utf-8"))["entries"]}
    current = build_archive()
    problems: list[str] = []
    seen: set[str] = set()
    for entry in current["entries"]:
        key = entry["key"]
        seen.add(key)
        old = archived.get(key)
        if old is None:
            problems.append(f"{key}: 归档缺失")
        elif old["sha256"] != entry["sha256"]:
            problems.append(f"{key}: 提示词已变更但未重新归档（{old['sha256'][:12]} -> {entry['sha256'][:12]}）")
        elif old["version"] != entry["version"]:
            problems.append(f"{key}: 版本号不一致（{old['version']} -> {entry['version']}）")
    for key in archived:
        if key not in seen:
            problems.append(f"{key}: 归档条目已不在登记表中")
    if problems:
        for p in problems:
            print(f"[prompt-snapshot] {p}", file=sys.stderr)
        return 1
    print(f"[prompt-snapshot] 校验通过：{len(seen)} 个 key 与归档一致")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="提示词全文快照与哈希归档")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--write", action="store_true", help="重新生成归档")
    group.add_argument("--check", action="store_true", help="校验归档与源码一致")
    args = parser.parse_args(argv)
    return write_archive() if args.write else check_archive()


if __name__ == "__main__":
    raise SystemExit(main())
