"""统一 Python 引擎测试入口：优先从 ``ai-engine/src`` 导入包。"""
import os
import sys
import tempfile
from pathlib import Path

SRC = Path(__file__).resolve().parents[1] / "src"
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))

# 测试绝不读写真实运行数据：把统一引擎根指向 ASCII 临时目录（显式 AICOURSE_ENGINE_DATA_DIR
# 仍优先，便于个别用例用 monkeypatch 指定自己的隔离目录）。否则仓库在中文路径下时，
# 文档图 bootstrap 会把测试数据写进 ~/.aicourse-platform 的真实数据根。
os.environ.setdefault(
    "AICOURSE_ENGINE_DATA_DIR",
    str(Path(tempfile.gettempdir()) / "aicourse-engine-tests"),
)
