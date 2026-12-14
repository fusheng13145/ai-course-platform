"""引擎运行数据目录的唯一解析入口。

数据目录是部署配置，不是代码路径。这里只做裁决，不创建目录：

1. 能力级环境变量（``RAG_DATA_DIR`` / ``DG_DATA_DIR`` / ``FT_DATA_DIR``）优先；
2. ``AICOURSE_ENGINE_DATA_DIR`` 指定统一根时，返回 ``<root>/<component>``；
3. 否则返回新引擎默认根 ``ai-engine/data/<component>``。

旧 ``python-services`` 数据目录已于 2026-12-14 迁入统一根后删除，不再保留回退分支：
两套数据根并存会让备份与迁移必然漏一侧。
"""

from __future__ import annotations

import os
from pathlib import Path

# __file__ = ai-engine/src/aicourse_ai/core/paths.py
ENGINE_ROOT = Path(__file__).resolve().parents[3]
DEFAULT_DATA_ROOT = ENGINE_ROOT / "data"


def _first_env(names: tuple[str, ...]) -> str:
    for name in names:
        value = (os.getenv(name) or "").strip()
        if value:
            return value
    return ""


def resolve_data_dir(env_names: tuple[str, ...], component: str) -> Path:
    """按优先级返回能力数据目录；只做路径裁决，不创建目录。"""
    explicit = _first_env(env_names)
    if explicit:
        return Path(explicit)

    root_override = (os.getenv("AICOURSE_ENGINE_DATA_DIR") or "").strip()
    if root_override:
        return Path(root_override) / component

    return DEFAULT_DATA_ROOT / component
