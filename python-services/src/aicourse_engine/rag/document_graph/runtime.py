"""DeepGraph 服务的进程级运行态、限流与统一错误信封。"""
from __future__ import annotations

import os
import threading
from contextvars import ContextVar
from typing import Dict, List

from fastapi import Request
from fastapi.responses import JSONResponse

from .runtime_state import STATE

INTERNAL_KEY_HEADER = "X-Internal-Key"
TRACE_HEADER = "X-Trace-Id"
USER_HEADER = "X-User-Id"

TRACE_ID: ContextVar[str] = ContextVar("deepgraph_trace_id", default="")
USER_ID: ContextVar[str] = ContextVar("deepgraph_user_id", default="")

# runtime_state.STATE 是进程级全局状态，无法按请求隔离；所有读写开关与当前文档的路径串行。
_SESSION_LOCK = threading.RLock()

_RATE_LOCK = threading.Lock()
_RATE_BUCKETS: Dict[str, List[float]] = {}


def _rate_limit_per_minute() -> int:
    try:
        return max(0, int(os.getenv("DG_RATE_LIMIT_PER_MINUTE", "120") or "0"))
    except ValueError:
        return 120


def _rag_rate_limit_per_minute() -> int:
    """知识库端点（/api/v1/rag/*）的限流阈值。

    Q-03 收敛后知识库的 9 个端点并入本服务：原知识库服务没有进程内限流（Java 侧已有
    方法级 QPS 限制），若直接套用 DG 的 120/min，会让「建立索引 / 反复试问」这类
    正常使用被合并服务掐断——那是能力降级。故该前缀默认**关闭**限流（0），
    仅当运维显式设置 RAG_RATE_LIMIT_PER_MINUTE>0 才生效。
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


def _sync_session_state(course_id, pipeline) -> None:
    """把课程管道与检索开关写进进程内运行态 STATE（无 UI 依赖）。"""
    try:
        with _SESSION_LOCK:
            if pipeline is not None:
                STATE["retrieval_pipeline"] = pipeline
                STATE["documents_loaded"] = True
                doc_names = pipeline.get("doc_names") or []
                if doc_names:
                    STATE["doc_names"] = doc_names
                    STATE.setdefault("current_source", doc_names[-1])
            # 开关默认值与产品默认一致（HyDE 默认关、GraphRAG/重排默认开）
            STATE.setdefault("enable_hyde", os.getenv("DG_ENABLE_HYDE", "0") == "1")
            STATE.setdefault("enable_graph_rag", True)
            STATE.setdefault("enable_reranking", True)
            STATE.setdefault("max_contexts", 3)
            STATE.setdefault("answer_mode", "向量检索 + 知识图谱")
    except Exception as exc:
        print(f"[deepgraph] session_state 同步告警（不影响检索）: {exc}")


def _apply_flags(req_flags: dict) -> None:
    mapping = {
        "enable_hyde": "enable_hyde",
        "enable_graph_rag": "enable_graph_rag",
        "enable_reranking": "enable_reranking",
    }
    with _SESSION_LOCK:
        for req_key, state_key in mapping.items():
            value = req_flags.get(req_key)
            if value is not None:
                STATE[state_key] = bool(value)
        if req_flags.get("max_contexts") is not None:
            STATE["max_contexts"] = int(req_flags["max_contexts"])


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
