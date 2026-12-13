"""兼容别名：DeepGraph 入口已拆为 ``app.py``（应用装配）与 ``routes.py``（路由）。

保留此模块只为不打断旧导入；新代码请直接使用 ``aicourse_engine.rag.document_graph.app``。
"""
from .app import app  # noqa: F401
from . import routes  # noqa: F401
