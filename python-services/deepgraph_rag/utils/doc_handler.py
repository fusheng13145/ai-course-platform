"""兼容入口：文档接入流水线已迁入 ``aicourse_engine.rag.document_graph.utils.doc_handler``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[2] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.rag.document_graph.utils import doc_handler as _impl

sys.modules[__name__] = _impl
