"""统一 Python 引擎测试入口：优先从 ``python-services/src`` 导入包。"""
import sys
from pathlib import Path

SRC = Path(__file__).resolve().parents[1] / "src"
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))
