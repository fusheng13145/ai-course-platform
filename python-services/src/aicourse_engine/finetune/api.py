"""兼容别名：微调 HTTP 路由已拆为 ``routes.py``，应用装配已迁至 ``app.py``。

保留此模块只为不打断旧导入；新代码请使用 ``aicourse_engine.finetune.app``。
"""
from .app import app  # noqa: F401
