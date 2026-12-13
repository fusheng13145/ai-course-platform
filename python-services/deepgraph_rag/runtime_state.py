"""兼容入口：进程内运行态已迁入 ``aicourse_engine.rag.document_graph.runtime_state``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.rag.document_graph import runtime_state as _impl

sys.modules[__name__] = _impl
