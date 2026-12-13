"""兼容入口：存储实现已迁入 ``aicourse_engine.kg.store``。

用模块别名而不是 ``from ... import *``：既有测试会直接重置 ``kg_store._store``，
必须让模块级状态指向同一个对象。
"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.kg import store as _impl

sys.modules[__name__] = _impl
