"""兼容入口：DeepGraph/知识库合并 FastAPI 入口已迁入
``aicourse_engine.rag.document_graph.app``（路由在 ``routes.py``）。"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.rag.document_graph import app as _app

# 旧测试以 api_server 为补丁面；路由模块持有全部端点与运行期辅助，app.py 已回填 routes.app。
sys.modules[__name__] = _app.routes
