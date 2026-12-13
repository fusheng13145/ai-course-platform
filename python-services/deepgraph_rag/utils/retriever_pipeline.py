"""兼容入口：混合检索已迁入 ``aicourse_engine.rag.document_graph.utils.retriever_pipeline``。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[2] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.rag.document_graph.utils import retriever_pipeline as _impl

sys.modules[__name__] = _impl
