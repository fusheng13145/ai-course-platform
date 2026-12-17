#!/usr/bin/env python3
"""兼容入口：课程知识图谱数据包工具（已迁至 ``tools/course/package.py``）。

旧路径与导出符号保持不变（``validate_package`` / ``build_import_sql`` /
``import_package`` / ``export_package`` / ``_normalise_key`` / ``PackageError`` 等），
供既有脚本与测试无缝切换；新代码请直接用 ``python tools/course/cli.py ...``。
"""

from __future__ import annotations

import sys
from pathlib import Path

_ROOT = Path(__file__).resolve().parents[1]
if str(_ROOT) not in sys.path:
    sys.path.insert(0, str(_ROOT))

from tools.course import package as _impl  # noqa: E402

globals().update(
    {name: value for name, value in vars(_impl).items() if not name.startswith("__")}
)

if __name__ == "__main__":
    raise SystemExit(main())