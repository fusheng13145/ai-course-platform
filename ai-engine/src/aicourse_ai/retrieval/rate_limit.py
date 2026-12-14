"""检索能力的进程级限流与统一错误信封（能力级，不属于任何单一策略）。"""

from __future__ import annotations

import os
import threading
from contextvars import ContextVar
from typing import Dict, List

from fastapi import Request
from fastapi.responses import JSONResponse

from ..core.http import INTERNAL_KEY_HEADER  # noqa: F401 - 兼容既有导入面

TRACE_HEADER = "X-Trace-Id"
USER_HEADER = "X-User-Id"

TRACE_ID: ContextVar[str] = ContextVar("retrieval_trace_id", default="")
USER_ID: ContextVar[str] = ContextVar("retrieval_user_id", default="")

_RATE_LOCK = threading.Lock()
_RATE_BUCKETS: Dict[str, List[float]] = {}


def _rate_limit_per_minute() -> int:
    try:
        return max(0, int(os.getenv("DG_RATE_LIMIT_PER_MINUTE", "120") or "0"))
    except ValueError:
        return 120


def _rag_rate_limit_per_minute() -> int:
    """知识库端点（/api/v1/rag/*）的限流阈值。

    原知识库服务没有进程内限流（Java 侧已有方法级 QPS 限制），若直接套用 DG 的
    120/min，会让「建立索引 / 反复试问」这类正常使用被合并服务掐断——那是能力降级。
    故该前缀默认**关闭**限流（0），仅当运维显式设置 RAG_RATE_LIMIT_PER_MINUTE>0 才生效。
    """
    try:
        return max(0, int(os.getenv("RAG_RATE_LIMIT_PER_MINUTE", "0") or "0"))
    except ValueError:
        return 0


def _max_upload_bytes() -> int:
    try:
        return max(1, int(os.getenv("DG_MAX_UPLOAD_BYTES", str(50 * 1024 * 1024)) or "0"))
    except ValueError:
        return 50 * 1024 * 1024


def _client_identity(request: Request) -> str:
    user = (request.headers.get(USER_HEADER) or "").strip()
    if user:
        return f"user:{user[:64]}"
    return f"ip:{request.client.host if request.client else 'unknown'}"


def _rate_limited(identity: str, now: float, path: str = "") -> bool:
    limit = _rag_rate_limit_per_minute() if path.startswith("/api/v1/rag/") else _rate_limit_per_minute()
    if limit <= 0:
        return False
    window_start = now - 60.0
    with _RATE_LOCK:
        bucket = [t for t in _RATE_BUCKETS.get(identity, []) if t > window_start]
        if len(bucket) >= limit:
            _RATE_BUCKETS[identity] = bucket
            return True
        bucket.append(now)
        _RATE_BUCKETS[identity] = bucket
        if len(_RATE_BUCKETS) > 4096:  # 防止未知 IP/用户无限堆积
            for key in list(_RATE_BUCKETS)[:1024]:
                _RATE_BUCKETS.pop(key, None)
        return False


def _degrade(error: str, status: int = 503):
    """统一降级/错误信封：HTTP 状态与 body.code 必须一致。"""
    return JSONResponse(
        status_code=status,
        content={
            "mode": "UNAVAILABLE",
            "error": error,
            "message": error,
            "code": status,
            "results": [],
            "sources": [],
            "answer": None,
            "trace_id": TRACE_ID.get(),
            "user_id": USER_ID.get() or None,
        },
    )
