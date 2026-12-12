# -*- coding: utf-8 -*-
"""批量运维共享常量、错误与接口响应解包。"""
from __future__ import annotations

from typing import Any, Dict, List, Optional

DEFAULT_BASE_URL = "http://localhost:8080/api"
DEFAULT_TIMEOUT = 45
MAX_UPLOAD_BYTES = 50 * 1024 * 1024
# 与 ResourceUploadController 的 ALLOWED_MIME_TYPES 保持同一集合；不要放宽到服务端不接受的类型。
UPLOAD_SUFFIXES = {
    ".pdf", ".doc", ".docx", ".xls", ".xlsx",
    ".jpg", ".jpeg", ".png", ".gif", ".mp4", ".mp3",
}


class BatchError(RuntimeError):
    """清单、网络或业务错误；message 可直接展示给操作者。"""


class ApiError(BatchError):
    def __init__(self, method: str, path: str, status: int, code: Any, message: str,
                 transport: bool = False):
        self.method = method
        self.path = path
        self.status = status
        self.code = code
        self.transport = transport
        prefix = "网络错误" if transport else f"HTTP {status}"
        super().__init__(f"{prefix} {method} {path}: {message}")


def data_obj(response: Dict[str, Any]) -> Any:
    return response.get("data")


def data_list(response: Dict[str, Any]) -> List[Dict[str, Any]]:
    data = data_obj(response)
    if isinstance(data, list):
        return [x for x in data if isinstance(x, dict)]
    if isinstance(data, dict):
        for key in ("records", "list", "items", "content"):
            value = data.get(key)
            if isinstance(value, list):
                return [x for x in value if isinstance(x, dict)]
    return []


def data_id(response: Dict[str, Any], what: str) -> int:
    data = data_obj(response)
    if isinstance(data, dict) and data.get("id") is not None:
        try:
            return int(data["id"])
        except (TypeError, ValueError):
            pass
    raise BatchError(f"{what}响应缺少 id")
