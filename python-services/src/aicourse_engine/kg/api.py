"""兼容别名：知识图谱路由已更名为 ``aicourse_engine.kg.routes``。

保留此模块只为不打断旧导入；新代码请直接 import ``routes``。
"""
from . import routes as _impl
from .routes import *  # noqa: F401,F403
