"""兼容入口：文本分块已迁入 ``aicourse_engine.rag.knowledge_base.chunking``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.rag.knowledge_base import chunking as _impl

sys.modules[__name__] = _impl
