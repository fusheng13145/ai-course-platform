"""引擎运行数据目录的唯一解析入口。

数据目录是部署配置，不是代码路径。这里只做裁决，不创建目录：

1. 能力级环境变量（``RAG_DATA_DIR`` / ``DG_DATA_DIR`` / ``FT_DATA_DIR``）优先；
2. ``AICOURSE_ENGINE_DATA_DIR`` 指定统一根时，返回 ``<root>/<component>``；
3. 新引擎默认根 ``ai-engine/data/<component>``（目录已存在时启用）；
4. 迁移期回退到旧 ``python-services`` 数据目录（目录已存在时启用）；
5. 都没有时返回新默认路径，由调用方按需创建。

这样新部署得到干净的 ``ai-engine/data`` 布局；存量部署在未搬迁数据时仍能读到
旧目录，不会因为换目录导致 4178 语料、FAISS 索引或微调数据集失效。
"""

from __future__ import annotations

import os
from pathlib import Path

# __file__ = ai-engine/src/aicourse_ai/core/paths.py
ENGINE_ROOT = Path(__file__).resolve().parents[3]
DEFAULT_DATA_ROOT = ENGINE_ROOT / "data"
LEGACY_SERVICES_ROOT = ENGINE_ROOT.parent / "python-services"


def _first_env(names: tuple[str, ...]) -> str:
    for name in names:
        value = (os.getenv(name) or "").strip()
        if value:
            return value
    return ""


def resolve_data_dir(
    env_names: tuple[str, ...],
    component: str,
    legacy: Path | str,
) -> Path:
    """按优先级返回能力数据目录；只做路径裁决，不创建目录。"""
    explicit = _first_env(env_names)
    if explicit:
        return Path(explicit)

    root_override = (os.getenv("AICOURSE_ENGINE_DATA_DIR") or "").strip()
    if root_override:
        return Path(root_override) / component

    unified = DEFAULT_DATA_ROOT / component
    if unified.exists():
        return unified

    legacy_path = Path(legacy)
    if legacy_path.exists():
        return legacy_path

    return unified


def legacy_deepgraph_dir() -> Path:
    return LEGACY_SERVICES_ROOT / "deepgraph_rag" / "data"


def legacy_knowledge_dir() -> Path:
    return LEGACY_SERVICES_ROOT / "deepgraph_rag" / "data" / "knowledge"


def legacy_finetune_dir() -> Path:
    return LEGACY_SERVICES_ROOT / "fine_tune_service" / "data"
