"""兼容入口：LoRA 微调应用已迁入 ``aicourse_engine.finetune.app``。

保留本文件是为了让旧的 ``uvicorn lora_service:app``、hub 的裸模块名导入与既有测试
在迁移期继续工作。这里只做 re-export，不包含任何业务实现。
"""
import sys
from pathlib import Path

_SRC = Path(__file__).resolve().parents[1] / "src"
if str(_SRC) not in sys.path:
    sys.path.insert(0, str(_SRC))

from aicourse_engine.finetune import app as _impl

sys.modules[__name__] = _impl
