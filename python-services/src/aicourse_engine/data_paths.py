"""引擎运行数据目录的唯一解析入口（C3）。

设计目标：把 KG / DeepGraph / 知识库 / 微调四处各自拼路径的写法收敛到一处，
同时**不物理搬迁已有数据**——旧目录仍在时继续读旧目录，避免 4178 语料与
FAISS 索引因为换默认路径而整体失效。

优先级（从高到低）：
1. 能力级环境变量（`RAG_DATA_DIR` / `DG_DATA_DIR` / `FT_DATA_DIR`）——显式覆盖；
2. `AICOURSE_ENGINE_DATA_DIR`（统一根）+ 能力子目录（`knowledge` / `deepgraph` / `finetune`）；
3. `python-services/data/<能力>`（统一默认，仅在目录已存在时启用）；
4. 旧目录（兼容回退）。

这样新部署只要设置 `AICOURSE_ENGINE_DATA_DIR`（或在 `python-services/data` 下放数据）
就得到统一布局；存量部署不改环境变量时行为与迁移前完全一致。
"""
from __future__ import annotations

import os
from pathlib import Path

# __file__ = python-services/src/aicourse_engine/data_paths.py
ENGINE_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_DATA_ROOT = ENGINE_ROOT / "data"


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
    """按上表优先级返回能力数据目录；只做路径裁决，不创建目录。"""
    explicit = _first_env(env_names)
    if explicit:
        return Path(explicit)

    root_override = (os.getenv("AICOURSE_ENGINE_DATA_DIR") or "").strip()
    if root_override:
        return Path(root_override) / component

    unified = DEFAULT_DATA_ROOT / component
    if unified.exists():
        return unified

    return Path(legacy)


def legacy_deepgraph_dir() -> Path:
    return ENGINE_ROOT / "deepgraph_rag" / "data"


def legacy_knowledge_dir() -> Path:
    return ENGINE_ROOT / "deepgraph_rag" / "data" / "knowledge"


def legacy_finetune_dir() -> Path:
    return ENGINE_ROOT / "fine_tune_service" / "data"
