"""兼容入口：IREM 已迁入 ``aicourse_engine.kg.irem``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.kg import irem as _impl

sys.modules[__name__] = _impl
