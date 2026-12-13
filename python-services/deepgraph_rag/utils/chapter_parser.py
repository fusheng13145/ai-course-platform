"""兼容入口：章节解析已迁入 ``aicourse_engine.rag.document_graph.utils.chapter_parser``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[2] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.rag.document_graph.utils import chapter_parser as _impl

sys.modules[__name__] = _impl
