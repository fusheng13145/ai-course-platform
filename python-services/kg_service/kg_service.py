"""兼容入口：知识图谱应用已迁入 ``aicourse_engine.kg``。

保留本文件是为了让旧的 ``uvicorn kg_service:app``、hub 的裸模块名导入与既有测试
在迁移期继续工作。这里只做 re-export，不包含任何业务实现。
"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.kg.app import app
from aicourse_engine.kg.models import (  # noqa: F401
    IngestIn,
    IngestNodeIn,
    IngestRelationIn,
    NodeIn,
    PathPlanIn,
    RelationIn,
    SubGraphIn,
)

__all__ = [
    "app",
    "NodeIn",
    "RelationIn",
    "PathPlanIn",
    "IngestNodeIn",
    "IngestRelationIn",
    "IngestIn",
    "SubGraphIn",
]
