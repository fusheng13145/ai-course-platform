"""运行数据目录裁决（C3）的优先级测试。

为什么单独测：目录裁决错了不会立刻报错，而是“服务起来了、语料/索引全是空”，
属于最隐蔽的能力降级。这里用 tmp_path 隔离，逐条钉死优先级。

旧 `python-services` 回退分支已于 2026-12-14 删除：数据已迁入统一根，
保留回退只会制造第二个数据根。因此这里同时断言“默认路径就是唯一兜底”。
"""
from __future__ import annotations

from aicourse_ai.core import paths as data_paths


def test_explicit_component_env_wins(monkeypatch, tmp_path):
    monkeypatch.setenv("RAG_DATA_DIR", str(tmp_path / "explicit"))
    monkeypatch.setenv("AICOURSE_ENGINE_DATA_DIR", str(tmp_path / "root"))
    got = data_paths.resolve_data_dir(("RAG_DATA_DIR",), "knowledge")
    assert got == tmp_path / "explicit"


def test_unified_root_wins(monkeypatch, tmp_path):
    monkeypatch.delenv("RAG_DATA_DIR", raising=False)
    monkeypatch.setenv("AICOURSE_ENGINE_DATA_DIR", str(tmp_path / "root"))
    got = data_paths.resolve_data_dir(("RAG_DATA_DIR",), "knowledge")
    assert got == tmp_path / "root" / "knowledge"


def test_default_root_is_the_only_fallback(monkeypatch, tmp_path):
    monkeypatch.delenv("RAG_DATA_DIR", raising=False)
    monkeypatch.delenv("AICOURSE_ENGINE_DATA_DIR", raising=False)
    monkeypatch.setattr(data_paths, "DEFAULT_DATA_ROOT", tmp_path / "data")
    got = data_paths.resolve_data_dir(("RAG_DATA_DIR",), "knowledge")
    assert got == tmp_path / "data" / "knowledge"
    # 不存在的默认目录也照常返回，由调用方按需创建；不得再去猜旧目录
    assert not got.exists()


def test_deepgraph_double_env_names(monkeypatch, tmp_path):
    monkeypatch.delenv("DG_DATA_DIR", raising=False)
    monkeypatch.setenv("DEEPGRAPH_DATA_DIR", str(tmp_path / "dg"))
    got = data_paths.resolve_data_dir(("DG_DATA_DIR", "DEEPGRAPH_DATA_DIR"), "deepgraph")
    assert got == tmp_path / "dg"
