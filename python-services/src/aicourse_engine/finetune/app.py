"""LoRA 微调 FastAPI 应用装配。

路由契约在 ``routes.py``；本模块只负责创建 app、内部认证与存储损坏降级。
"""
from __future__ import annotations

import os

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from . import engine as lora_engine
from .routes import router

INTERNAL_KEY_HEADER = "X-Internal-Key"


def _on_corrupt(_request, exc):
    """存储损坏按 §38 出降级体（HTTP 200 + code=503），绝不冒泡成 500。"""
    return JSONResponse(status_code=200, content={
        "error": f"引擎存储损坏：{exc}", "mode": "UNAVAILABLE", "code": 503})


def create_app() -> FastAPI:
    app = FastAPI(title="AI Course Fine-Tune Service", version="0.1.0")

    @app.middleware("http")
    async def _internal_auth_guard(request: Request, call_next):
        expected = (os.getenv("INTERNAL_API_KEY") or "").strip()
        if expected and not request.url.path.endswith("/health"):
            if request.headers.get(INTERNAL_KEY_HEADER) != expected:
                return JSONResponse(
                    status_code=401,
                    content={"code": 401, "message": "缺少或错误的 X-Internal-Key（服务间内部认证）"},
                )
        return await call_next(request)

    app.add_exception_handler(lora_engine.StoreCorruptedError, _on_corrupt)
    app.include_router(router)
    return app


app = create_app()
