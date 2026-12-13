"""运行数据目录裁决（C3）的优先级测试。

为什么单独测：目录裁决错了不会立刻报错，而是“服务起来了、语料/索引全是空”，
属于最隐蔽的能力降级。这里用 tmp_path 隔离，逐条钉死优先级。
"""
from __future__ import annotations

from pathlib import Path

from aicourse_ai.core import paths as data_paths


def test_explicit_component_env_wins(monkeypatch, tmp_path):
    monkeypatch.setenv("RAG_DATA_DIR", str(tmp_path / "explicit"))
    monkeypatch.setenv("AICOURSE_ENGINE_DATA_DIR", str(tmp_path / "root"))
    got = data_paths.resolve_data_dir(("RAG_DATA_DIR",), "knowledge", tmp_path / "legacy")
    assert got == tmp_path / "explicit"


def test_unified_root_wins_over_legacy(monkeypatch, tmp_path):
    monkeypatch.delenv("RAG_DATA_DIR", raising=False)
    monkeypatch.setenv("AICOURSE_ENGINE_DATA_DIR", str(tmp_path / "root"))
    got = data_paths.resolve_data_dir(("RAG_DATA_DIR",), "knowledge", tmp_path / "legacy")
    assert got == tmp_path / "root" / "knowledge"


def test_existing_package_data_dir_wins_over_legacy(monkeypatch, tmp_path):
    monkeypatch.delenv("RAG_DATA_DIR", raising=False)
    monkeypatch.delenv("AICOURSE_ENGINE_DATA_DIR", raising=False)
    root = tmp_path / "data"
    (root / "knowledge").mkdir(parents=True)
    monkeypatch.setattr(data_paths, "DEFAULT_DATA_ROOT", root)
    legacy = tmp_path / "legacy"
    legacy.mkdir()
    got = data_paths.resolve_data_dir(("RAG_DATA_DIR",), "knowledge", legacy)
    assert got == root / "knowledge"


def test_legacy_fallback_when_no_unified_dir(monkeypatch, tmp_path):
    monkeypatch.delenv("RAG_DATA_DIR", raising=False)
    monkeypatch.delenv("AICOURSE_ENGINE_DATA_DIR", raising=False)
    monkeypatch.setattr(data_paths, "DEFAULT_DATA_ROOT", tmp_path / "missing")
    legacy = tmp_path / "legacy"
    legacy.mkdir()
    got = data_paths.resolve_data_dir(("RAG_DATA_DIR",), "knowledge", legacy)
    assert got == legacy


def test_deepgraph_double_env_names(monkeypatch, tmp_path):
    monkeypatch.delenv("DG_DATA_DIR", raising=False)
    monkeypatch.setenv("DEEPGRAPH_DATA_DIR", str(tmp_path / "dg"))
    got = data_paths.resolve_data_dir(("DG_DATA_DIR", "DEEPGRAPH_DATA_DIR"), "deepgraph", tmp_path)
    assert got == tmp_path / "dg"
