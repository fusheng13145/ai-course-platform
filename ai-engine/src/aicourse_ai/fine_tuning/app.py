"""LoRA 微调 FastAPI 应用装配。

路由契约在 ``api.py``；本模块只负责创建 app、共享 HTTP 边界与存储损坏降级。
"""
from __future__ import annotations

from fastapi import FastAPI
from fastapi.responses import JSONResponse

from ..core.http import install_internal_auth, install_unhandled_degrade
from . import service as lora_engine
from .api import router


def _on_corrupt(_request, exc):
    """存储损坏按 §38 出降级体（HTTP 200 + code=503），绝不冒泡成 500。"""
    return JSONResponse(status_code=200, content={
        "error": f"引擎存储损坏：{exc}", "mode": "UNAVAILABLE", "code": 503})


def create_app() -> FastAPI:
    app = FastAPI(title="AI Course Fine-Tune Service", version="0.1.0")
    install_internal_auth(app)
    app.add_exception_handler(lora_engine.StoreCorruptedError, _on_corrupt)
    install_unhandled_degrade(app, "微调服务内部错误，已按降级契约返回")
    app.include_router(router)
    return app


app = create_app()
