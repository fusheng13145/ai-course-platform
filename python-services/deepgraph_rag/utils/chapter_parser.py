"""教材章节标题识别与正文切章。

这里只放标准库逻辑，供上传接口、层次树和离线盘点共同复用。真实教材中常见的
``第 1 章 概述``、``第1章 概述`` 以及全角空格都应被识别；目录中的同名条目
则通过“选择正文跨度最大的候选”过滤掉。
"""

from __future__ import annotations

import re
from typing import Dict, List, Tuple


_CN_NUM = "一二三四五六七八九十百零〇0-9０-９"
_SPACE = " \t\u3000"

CHAPTER_RE = re.compile(
    rf"^[{_SPACE}]*第[{_SPACE}]*([{_CN_NUM}]{{1,4}})[{_SPACE}]*章"
    rf"[{_SPACE}]*([^\n，。！？；：]{{0,40}})$",
    re.MULTILINE,
)
SECTION_RE = re.compile(
    rf"^[{_SPACE}]*第[{_SPACE}]*([{_CN_NUM}]{{1,4}})[{_SPACE}]*节"
    rf"[{_SPACE}]*([^\n，。！？；：]{{0,40}})$",
    re.MULTILINE,
)

MIN_CHAPTER_BODY_CHARS = 20


def chapter_label(match: re.Match[str]) -> str:
    return f"第{match.group(1)}章"


def chapter_title(match: re.Match[str]) -> str:
    title = (match.group(2) or "").strip()
    return f"{chapter_label(match)} {title}".strip()


def split_textbook_chapters(
    text: str,
) -> Dict[str, str]:
    """按章号切章，每个章号只保留正文跨度最大的候选。

    Word 的目录页常先出现书名目录，再出现正文标题。仅做 ``setdefault`` 会把目录
    标题当成正文；这里按章号聚合候选，用候选到下一章标题之间的正文字符数选出真正
    的正文标题。小于 20 字符的候选通常属于目录行，直接忽略。
    """

    source = text or ""
    matches = list(CHAPTER_RE.finditer(source))
    if not matches:
        return {"全文": source} if source.strip() else {}

    selected: Dict[str, Tuple[str, str, int]] = {}
    order: List[str] = []
    for index, match in enumerate(matches):
        label = chapter_label(match)
        end = matches[index + 1].start() if index + 1 < len(matches) else len(source)
        body = source[match.start():end].strip()
        if len(body) < MIN_CHAPTER_BODY_CHARS:
            continue
        title = chapter_title(match)
        if label not in selected:
            order.append(label)
            selected[label] = (title, body, len(body))
        elif len(body) > selected[label][2]:
            selected[label] = (title, body, len(body))

    if not selected:
        return {"全文": source} if source.strip() else {}
    return {selected[label][0]: selected[label][1] for label in order}


def selected_chapter_candidates(text: str) -> List[Tuple[str, str, int, int]]:
    """返回 ``(章号, 标题, 起始位置, 正文字符数)``，供离线盘点报告使用。"""

    source = text or ""
    matches = list(CHAPTER_RE.finditer(source))
    best: Dict[str, Tuple[str, str, int, int]] = {}
    order: List[str] = []
    for index, match in enumerate(matches):
        label = chapter_label(match)
        end = matches[index + 1].start() if index + 1 < len(matches) else len(source)
        body_chars = max(0, end - match.start())
        candidate = (label, (match.group(2) or "").strip(), match.start(), body_chars)
        if label not in best:
            order.append(label)
            best[label] = candidate
        elif body_chars > best[label][3]:
            best[label] = candidate
    return [best[label] for label in order]
