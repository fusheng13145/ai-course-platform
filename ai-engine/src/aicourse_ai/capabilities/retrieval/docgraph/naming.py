"""文档名 / 课程文档身份的规范化与来源回退。"""
from __future__ import annotations

import os
import re
from typing import Optional


def doc_prefix(course_id: int) -> str:
    return f"course{course_id}_"


def course_id_from_doc(name: str) -> Optional[int]:
    """从 course{courseId}_ 前缀反解课程身份；无前缀返回 None，不猜测。"""
    match = re.match(r"^course(\d+)_", name or "")
    return int(match.group(1)) if match else None


def sanitize_doc_name(name: str) -> str:
    cleaned = re.sub(r'[\\/:*?"<>|\r\n]+', "_", (name or "").strip())
    return cleaned[:180] if cleaned else "document"


def course_doc_name(course_id: int, document_name: str) -> str:
    base = sanitize_doc_name(document_name)
    if base.endswith(".txt") or base.endswith(".pdf") or base.endswith(".docx"):
        stem = base
    else:
        stem = f"{base}.txt"
    return f"{doc_prefix(course_id)}{stem}"


class UploadedShim:
    """入参文件的最小接口（.name / .getvalue()），让 HTTP 字节直接进文档接入流水线。"""

    def __init__(self, name: str, data: bytes):
        self.name = name
        self._data = data

    def getvalue(self) -> bytes:
        return self._data


def source_name_for(doc, pipeline: dict) -> str:
    """取片段真实来源文档名：优先 Document.metadata.source，最后回退课程首个文档。

    解析器会把上传内容落到临时文件再读取，
    metadata.source 因此可能是 ``tmpXXXX.txt``；这种临时名不是课程文档身份，
    不能透给前端，必须回退到课程持久化文档名。
    """
    metadata = getattr(doc, "metadata", None) or {}
    for key in ("source", "file_name", "document_name"):
        value = metadata.get(key) if isinstance(metadata, dict) else None
        if value:
            # 先统一分隔符再取末段：上传 loader 在 Windows 上落的是反斜杠临时路径，
            # 而 Linux 上的 os.path.basename 只按 "/" 切分，会把整条路径当成文件名返回，
            # tmp 判定随之漏过、临时路径被当成文档名透给前端（CI linux runner 实测复现）。
            base = os.path.basename(str(value).replace("\\", "/"))
            if not re.match(r"^tmp[a-z0-9_]+\.(txt|pdf|docx)$", base, re.IGNORECASE):
                return base
            break
    names = pipeline.get("doc_names") or []
    return names[0] if names else "deepgraph"
