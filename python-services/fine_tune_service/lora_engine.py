"""兼容入口：LoRA 训练引擎已迁入 ``aicourse_engine.finetune.engine``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.finetune import engine as _impl

sys.modules[__name__] = _impl
