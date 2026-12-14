"""知识图谱 FastAPI 应用装配。

生产入口由组合根 ``aicourse_ai.app`` 以 ``/api/v1/graph`` 前缀分发；单能力调试可用
``uvicorn aicourse_ai.knowledge_graph.app:app --port <port>``。
路由契约在 ``api.py``，本模块只负责创建 app、挂载共享 HTTP 边界与路由。
"""
from __future__ import annotations

from fastapi import FastAPI

from ..core.http import install_internal_auth, install_unhandled_degrade
from .api import router


def create_app() -> FastAPI:
    app = FastAPI(title="AI Course Knowledge Graph Service", version="1.1.0")
    install_internal_auth(app)
    # 与检索/微调对齐：未捕获异常返回 code=503/mode=UNAVAILABLE；Java 端按契约
    # 对 503 不重试、直接回退本地 BFS，裸 500 会触发满额重试等待。
    install_unhandled_degrade(app, "知识图谱服务内部错误，已按降级契约返回")
    app.include_router(router)
    return app


app = create_app()
