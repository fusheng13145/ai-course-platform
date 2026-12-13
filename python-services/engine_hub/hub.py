"""兼容入口：EngineHub 组合根已迁入 ``aicourse_engine.runtime.hub``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.runtime import hub as _impl

sys.modules[__name__] = _impl
