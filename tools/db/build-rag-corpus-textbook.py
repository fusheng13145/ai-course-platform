#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""从只读蓝本的教材章节 JSON 生成 4178 的 RAG 语料（默认只盘点，--write 才落盘）。

为什么用整章而不是 169 个分节：
  `data/chapters` 的分节键存在漏节（例如缺 4.2.2「分类的 IP 地址」），
  直接按分节导入会丢正文；`graph_data` 的 9 个整章键是连续完整正文，
  且已包含各分节与「本章的重要概念」。整章切块后由 RAG 引擎按 chunk 检索，
  引用仍能定位到章与原文片段。

清洗边界（只做可复核的机械清洗，不改写知识内容）：
  - 去掉单独的页码标记行（`·`、`·97 ·`、`·  VII ·`、`·461·`）；
  - 合并 OCR 在汉字之间插入的空格（`它 是` -> `它是`）；
  - 删除「扫一扫 视频讲解」这类版式提示；
  - 在正文后 50% 位置出现独立「习题」标题时截断，避免习题页污染概念检索；
  - 不删除纯数字行、公式、图注、表格数字，避免误伤教材数据。

用法：
    python tools/db/build-rag-corpus-textbook.py                 # 只读盘点
    python tools/db/build-rag-corpus-textbook.py --write         # 生成语料 JSON
    python tools/db/build-rag-corpus-textbook.py --write --course-id 4178
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path


for _stream in (sys.stdout, sys.stderr):
    try:
        _stream.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_SOURCE_BASE = ROOT.parent / "DeepSeek-RAG-Chatbot-main"
CHAPTER_REL = "graph_data/计算机网络第八版谢希仁-第八版（1）.docx_chapters.json"
REFERENCE_REL = "data/chapters/计算机网络第八版谢希仁-第八版（1）.docx_chapters.json"
DOCX_REL = "data/documents/计算机网络第八版谢希仁-第八版（1）.docx"
DEFAULT_OUTPUT = ROOT / "tools" / "db" / "data" / "rag_corpus_4178_textbook.json"
CHAPTER_KEY_RE = re.compile(r"^第\s*(\d+)\s*章\s*(.*)$")

# 页码标记：`·`、`·97 ·`、`·  VII ·`、`·461·`。只认带 ·/• 的行，
# 不碰纯数字行——教材里的纯数字可能是表格单元格或协议字段。
_PAGE_MARK_RE = re.compile(
    r"^[·•]\s*(?:\d+|[IVXLCDM]+|[ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ]+)?\s*[·•]?\s*$",
    re.IGNORECASE,
)
_CJK_SPACE_RE = re.compile(r"(?<=[\u4e00-\u9fff])[ \t]+(?=[\u4e00-\u9fff])")
_EXERCISE_RE = re.compile(
    r"\n[ \t]*习[ \t]*题(?:\s*\d+\s*[-－]\s*\d+)?[ \t]*\n"
)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def clean_text(text: str) -> str:
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    # PDF/DOCX 提取常见的连字符断行：`计算-\n机网络` -> `计算机网络`
    text = re.sub(r"(\w)-\s*\n\s*(\w)", r"\1\2", text)
    text = re.sub(r"[ \t]+", " ", text)

    lines: list[str] = []
    for raw in text.split("\n"):
        line = raw.strip()
        if not line:
            continue
        if _PAGE_MARK_RE.fullmatch(line):
            continue
        if re.fullmatch(r"扫一扫|视频讲解", line):
            continue
        lines.append(line)

    text = "\n".join(lines)
    # OCR 往往在汉字之间插空格；连做两遍以处理 `它 是 一 个` 的交替间隔。
    text = _CJK_SPACE_RE.sub("", text)
    text = _CJK_SPACE_RE.sub("", text)
    text = re.sub(r"[ \t]+([，。；：、！？])", r"\1", text)
    return text.strip()


def trim_exercises(text: str) -> tuple[str, bool]:
    """只截断正文后半段出现的独立「习题」标题，保留前面的本章重要概念。"""
    matches = list(_EXERCISE_RE.finditer(text))
    if matches and matches[-1].start() > len(text) * 0.5:
        return text[: matches[-1].start()].rstrip(), True
    return text, False


def chapter_title(key: str) -> str:
    match = CHAPTER_KEY_RE.match(key)
    if not match:
        raise ValueError(f"不是章标题：{key!r}")
    number = int(match.group(1))
    title = re.sub(r"\s+", " ", match.group(2)).strip()
    title = _CJK_SPACE_RE.sub("", title)
    return f"计算机网络（第8版）第{number}章 {title}"


def build_documents(source_base: Path, course_id: int) -> tuple[list[dict], dict]:
    chapter_path = source_base / CHAPTER_REL
    reference_path = source_base / REFERENCE_REL
    docx_path = source_base / DOCX_REL
    for path in (chapter_path, reference_path, docx_path):
        if not path.is_file():
            raise FileNotFoundError(f"蓝本文件不存在：{path}")

    chapters = json.loads(chapter_path.read_text(encoding="utf-8"))
    reference = json.loads(reference_path.read_text(encoding="utf-8"))
    if not isinstance(chapters, dict) or not isinstance(reference, dict):
        raise ValueError("章节 JSON 顶层必须是对象")

    keys = [key for key in chapters if CHAPTER_KEY_RE.match(key)]
    if len(keys) != 9:
        raise ValueError(f"整章键应为 9 个，实际 {len(keys)}：{keys}")

    documents: list[dict] = []
    chapter_stats: list[dict] = []
    seen_texts: set[str] = set()
    exercises_trimmed = 0
    for key in keys:
        raw = chapters[key]
        if not isinstance(raw, str) or not raw.strip():
            raise ValueError(f"章节正文为空：{key}")
        cleaned = clean_text(raw)
        cleaned, trimmed = trim_exercises(cleaned)
        # 源文件是 PDF/DOCX 的视觉换行，保留会把每个短行都切成一个 chunk；
        # 压平成空格后由引擎按中文句末标点聚合到 ~300 字，检索上下文才完整。
        cleaned = re.sub(r"\n+", " ", cleaned)
        cleaned = re.sub(r"[ \t]+", " ", cleaned).strip()
        exercises_trimmed += int(trimmed)
        if len(cleaned) < 20_000:
            raise ValueError(f"章节清洗后仅 {len(cleaned)} 字符，疑似提取残缺：{key}")
        fingerprint = hashlib.sha256(cleaned.encode("utf-8")).hexdigest()
        if fingerprint in seen_texts:
            raise ValueError(f"章节正文重复：{key}")
        seen_texts.add(fingerprint)
        name = chapter_title(key)
        documents.append({"course_id": course_id, "document_name": name, "content": cleaned})
        chapter_stats.append({
            "source_key": key,
            "document_name": name,
            "raw_chars": len(raw),
            "clean_chars": len(cleaned),
            "exercises_trimmed": trimmed,
            "page_mark_lines_removed": sum(
                1 for line in raw.split("\n")
                if _PAGE_MARK_RE.fullmatch(line.strip())
            ),
        })

    meta = {
        "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "generator": "tools/db/build-rag-corpus-textbook.py",
        "course_id": course_id,
        "source_base": str(source_base),
        "source_chapters": str(chapter_path),
        "source_chapters_sha256": sha256_file(chapter_path),
        "reference_sections": str(reference_path),
        "reference_sections_sha256": sha256_file(reference_path),
        "textbook_docx": str(docx_path),
        "textbook_docx_sha256": sha256_file(docx_path),
        "chapter_count": len(documents),
        "raw_chars": sum(item["raw_chars"] for item in chapter_stats),
        "clean_chars": sum(item["clean_chars"] for item in chapter_stats),
        "exercises_trimmed_chapters": exercises_trimmed,
        "selection_reason": (
            "data/chapters 漏掉 4.2.2 等分节；graph_data 的整章键是连续完整正文，"
            "整章导入后由 RAG 按 chunk 检索，避免漏节与聚合节重复。"
        ),
        "chapters": chapter_stats,
    }
    return documents, meta


def main() -> None:
    parser = argparse.ArgumentParser(description="生成 4178 教材 RAG 语料")
    parser.add_argument("--source-base", type=Path, default=DEFAULT_SOURCE_BASE)
    parser.add_argument("--course-id", type=int, default=4178)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--write", action="store_true", help="写入语料 JSON；缺省只盘点")
    args = parser.parse_args()

    documents, meta = build_documents(args.source_base, args.course_id)
    print(f"[textbook] 章节 {meta['chapter_count']} 篇，"
          f"原始 {meta['raw_chars']:,} 字符 -> 清洗后 {meta['clean_chars']:,} 字符")
    for item in meta["chapters"]:
        print(f"  {item['document_name']}: {item['clean_chars']:,} 字符 "
              f"(页码行 {item['page_mark_lines_removed']}, 截习题 {item['exercises_trimmed']})")

    if not args.write:
        print("[textbook] 只读盘点完成；加 --write 才会生成语料文件")
        return

    payload = {"meta": meta, "documents": documents}
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
        newline="\n",
    )
    print(f"[textbook] 已写入 {args.out}（{len(documents)} 篇）")


if __name__ == "__main__":
    main()
