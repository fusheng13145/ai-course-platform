"""能力子应用共享的 HTTP 边界规则。

三个能力各有一个 FastAPI 子应用，但“内部认证、健康探针豁免、未处理异常按
503/UNAVAILABLE 降级”是同一套边界语义。实现只放在这里，能力 app 只做装配，
避免一处修了另一处漏（此前 KG/FT 的 401 与 503 信封字段就各写了一份）。

刻意不把检索的限流与 trace 搬进来：它们只作用于检索能力，属于该能力的策略，
不是三能力共有的边界。
"""
from __future__ import annotations

import os
from typing import Any, Optional

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

INTERNAL_KEY_HEADER = "X-Internal-Key"
INTERNAL_AUTH_REQUIRED_MESSAGE = "服务间认证已启用但 INTERNAL_API_KEY 未配置"


def expected_internal_key() -> str:
    return (os.getenv("INTERNAL_API_KEY") or "").strip()


def degraded_response(
    message: str,
    *,
    status: int = 503,
    error: Optional[str] = None,
    trace_id: Optional[str] = None,
    extra: Optional[dict[str, Any]] = None,
) -> JSONResponse:
    """统一降级/错误信封：HTTP 状态与 body.code 一致，不出现裸 500。"""
    body: dict[str, Any] = {
        "code": status,
        "mode": "UNAVAILABLE",
        "message": message,
        "error": error or message,
    }
    if trace_id:
        body["trace_id"] = trace_id
    if extra:
        body.update(extra)
    return JSONResponse(status_code=status, content=body)


def auth_rejection(
    request: Request,
    *,
    required: bool = False,
    trace_id: Optional[str] = None,
) -> Optional[JSONResponse]:
    """返回内部认证拒绝体；通过则返回 None。

    ``required=True`` 表示“未配置密钥即 fail-closed”，仅在检索能力显式开启
    ``DG_INTERNAL_AUTH_MODE=required`` 时使用；KG/FT 沿用原语义——密钥为空时放行。
    健康探针永远豁免，编排器不携带业务密钥。
    """
    if request.url.path.endswith("/health"):
        return None
    expected = expected_internal_key()
    if not expected:
        if required:
            return degraded_response(
                INTERNAL_AUTH_REQUIRED_MESSAGE,
                error="INTERNAL_API_KEY is required but empty",
                trace_id=trace_id,
            )
        return None
    if request.headers.get(INTERNAL_KEY_HEADER) != expected:
        return degraded_response(
            "缺少或错误的 X-Internal-Key（服务间内部认证）",
            status=401,
            trace_id=trace_id,
        )
    return None


def install_internal_auth(app: FastAPI) -> None:
    """给能力子应用装内部认证；密钥为空（默认）时不校验，保持本机直连可用。"""

    @app.middleware("http")
    async def _internal_auth_guard(request: Request, call_next):
        rejection = auth_rejection(request)
        if rejection is not None:
            return rejection
        return await call_next(request)


def install_unhandled_degrade(app: FastAPI, message: str) -> None:
    """未捕获异常统一按 503/UNAVAILABLE 返回，避免 Java 侧把裸 500 当满额重试。"""

    @app.exception_handler(Exception)
    async def _unhandled_exception_handler(request: Request, exc: Exception):
        return degraded_response(message)
