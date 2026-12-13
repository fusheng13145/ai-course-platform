"""兼容入口：微调推理 LLM 已迁入 ``aicourse_engine.finetune.llm``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.finetune import llm as _impl

sys.modules[__name__] = _impl
