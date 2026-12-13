"""DeepGraph RAG 文档图谱服务 · FastAPI 应用装配。

路由在 ``routes.py``；本模块只负责认证/限流/trace 中间件、异常信封与路由挂载。
"""
from __future__ import annotations

import os
import re
import time
import uuid

from fastapi import FastAPI, HTTPException, Request
from fastapi.encoders import jsonable_encoder
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from . import api as routes


def create_app() -> FastAPI:
    app = FastAPI(title="AI Course DeepGraph RAG Service", version="1.0.0")

    @app.middleware("http")
    async def _request_guard(request: Request, call_next):
        """认证、限流、trace/user 透传与响应头回写，全部在平台适配器内完成。"""
        trace = (request.headers.get(routes.TRACE_HEADER) or "").strip() or uuid.uuid4().hex
        user = (request.headers.get(routes.USER_HEADER) or "").strip()
        trace = re.sub(r"[^A-Za-z0-9_.:-]", "_", trace)[:64]
        user = re.sub(r"[^A-Za-z0-9_.@:-]", "_", user)[:64]
        trace_token = routes.TRACE_ID.set(trace)
        user_token = routes.USER_ID.set(user)
        try:
            health = request.url.path.endswith("/health")
            expected = (os.getenv("INTERNAL_API_KEY") or "").strip()
            auth_mode = (os.getenv("DG_INTERNAL_AUTH_MODE", "optional") or "optional").strip().lower()
            if not health:
                if not expected:
                    if auth_mode == "required":
                        return JSONResponse(
                            status_code=503,
                            content={
                                "code": 503,
                                "mode": "UNAVAILABLE",
                                "message": "服务间认证已启用但 INTERNAL_API_KEY 未配置",
                                "error": "INTERNAL_API_KEY is required but empty",
                                "trace_id": routes.TRACE_ID.get(),
                            },
                        )
                elif request.headers.get(routes.INTERNAL_KEY_HEADER) != expected:
                    return JSONResponse(
                        status_code=401,
                        content={
                            "code": 401,
                            "mode": "UNAVAILABLE",
                            "message": "缺少或错误的 X-Internal-Key（服务间内部认证）",
                            "trace_id": routes.TRACE_ID.get(),
                        },
                    )
                if routes._rate_limited(
                    routes._client_identity(request), time.monotonic(), request.url.path
                ):
                    return JSONResponse(
                        status_code=429,
                        content={
                            "code": 429,
                            "mode": "UNAVAILABLE",
                            "message": f"请求过于频繁（上限 {routes._rate_limit_per_minute()} 次/分钟）",
                            "trace_id": routes.TRACE_ID.get(),
                        },
                    )
            response = await call_next(request)
            response.headers[routes.TRACE_HEADER] = routes.TRACE_ID.get()
            if routes.USER_ID.get():
                response.headers[routes.USER_HEADER] = routes.USER_ID.get()
            return response
        finally:
            routes.USER_ID.reset(user_token)
            routes.TRACE_ID.reset(trace_token)

    @app.exception_handler(RequestValidationError)
    async def _validation_error_handler(request: Request, exc: RequestValidationError):
        return JSONResponse(
            status_code=422,
            content={
                "code": 422,
                "mode": "UNAVAILABLE",
                "message": "请求参数校验失败",
                "error": "request validation failed",
                "detail": jsonable_encoder(exc.errors()),
                "trace_id": routes.TRACE_ID.get(),
            },
        )

    @app.exception_handler(HTTPException)
    async def _http_error_handler(request: Request, exc: HTTPException):
        return JSONResponse(
            status_code=exc.status_code,
            content={
                "code": exc.status_code,
                "mode": "UNAVAILABLE",
                "message": str(exc.detail),
                "detail": str(exc.detail),
                "trace_id": routes.TRACE_ID.get(),
            },
        )

    @app.exception_handler(Exception)
    async def _unhandled_error_handler(request: Request, exc: Exception):
        return routes._degrade(f"未处理异常：{type(exc).__name__}: {exc}")

    app.include_router(routes.router)
    # 兼容旧测试/旧入口：历史 `deepgraph_rag.api_server` 以路由模块为补丁面，同时需要 `.app`。
    routes.app = app
    return app


app = create_app()
