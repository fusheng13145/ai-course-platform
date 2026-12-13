"""LoRA 微调 FastAPI 应用入口。

当前 ``api.py`` 仍沿用单文件契约 + 状态机布局；本模块只做稳定入口，后续可再拆
路由、模型与状态机，不改变 ``/api/v1/fine-tune/*`` 契约。
"""
from .api import app

__all__ = ["app"]
