# -*- coding: utf-8 -*-
"""RAG 检索评测回归门禁的测试。"""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "evaluation" / "rag-regression.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("rag_regression", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


rag = _load_module()


def _report(**overrides):
    data = {
        "course_id": 4178,
        "top_k": 5,
        "total": 10,
        "recall_rate": 1.0,
        "keyword_hit_rate": 0.9,
        "errors": 0,
    }
    data.update(overrides)
    return data


def test_identical_reports_pass():
    result = rag.compare(_report(), _report())
    assert result["ok"] is True
    assert all(row["status"] == "PASS" for row in result["rows"])


def test_recall_drop_fails():
    result = rag.compare(_report(recall_rate=0.9), _report())
    assert result["ok"] is False
    assert any("召回率下降" in item for item in result["problems"])


def test_tolerance_allows_small_drop():
    result = rag.compare(_report(recall_rate=0.9), _report(), tolerance=0.1)
    assert result["ok"] is True


def test_error_increase_fails():
    result = rag.compare(_report(errors=1), _report())
    assert result["ok"] is False
    assert any("调用失败增加" in item for item in result["problems"])


def test_total_decrease_fails():
    result = rag.compare(_report(total=9), _report())
    assert result["ok"] is False
    assert any("题目数减少" in item for item in result["problems"])


def test_course_mismatch_fails():
    result = rag.compare(_report(course_id=4007), _report())
    assert result["ok"] is False
    assert any("课程不一致" in item for item in result["problems"])


def test_cli_returns_zero_and_one(tmp_path):
    baseline = tmp_path / "baseline.json"
    current = tmp_path / "current.json"
    baseline.write_text(json.dumps(_report(), ensure_ascii=False), encoding="utf-8")
    current.write_text(json.dumps(_report(), ensure_ascii=False), encoding="utf-8")
    assert rag.main(["--baseline", str(baseline), "--current", str(current)]) == 0

    current.write_text(json.dumps(_report(recall_rate=0.8), ensure_ascii=False), encoding="utf-8")
    assert rag.main(["--baseline", str(baseline), "--current", str(current)]) == 1
