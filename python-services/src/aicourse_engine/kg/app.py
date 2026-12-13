"""知识图谱 FastAPI 应用装配。

生产入口由 ``aicourse_engine.runtime`` 以 ``/api/v1/graph`` 前缀分发；单服务调试可用
``uvicorn aicourse_engine.kg.app:app --port <port>``。

路由契约在 ``routes.py``，本模块只负责应用、内部认证、503 兜底与路由挂载。
"""
from __future__ import annotations

import os

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse

from .routes import router

INTERNAL_KEY_HEADER = "X-Internal-Key"


def create_app() -> FastAPI:
    app = FastAPI(title="AI Course Knowledge Graph Service", version="1.1.0")

    # ---------------- 服务间内部认证（可选，2026-11-07 验收整改批） ----------------
    # INTERNAL_API_KEY 非空时，所有业务端点要求请求头 X-Internal-Key 与之一致，否则 401；
    # 为空（默认）时不校验——本机裸跑与既有 CI 契约测试保持直连。
    # 豁免路径：*/health（容器/compose 健康探针与编排器不携带业务密钥）。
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

    # ---------------- 全局兜底：未捕获异常按 503 降级契约返回（2026-11-19） ----------------
    # 与 rag/ft 服务对齐：任何未捕获异常返回 code=503/mode=UNAVAILABLE，
    # Java 端 HttpKnowledgeGraphProvider 按 isUnavailable 契约对 503 不重试、直接回退本地 BFS；
    # 裸 500 则会触发 Java 侧满额重试等待。HTTPException（404）与 422 校验错误由 FastAPI
    # 自身处理，不进本兜底。
    @app.exception_handler(Exception)
    async def _unhandled_exception_handler(request: Request, exc: Exception):
        return JSONResponse(
            status_code=503,
            content={"code": 503, "mode": "UNAVAILABLE",
                     "message": "知识图谱服务内部错误，已按降级契约返回"},
        )

    app.include_router(router)
    return app


app = create_app()
