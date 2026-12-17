# -*- coding: utf-8 -*-
"""脏数据回流负向门禁的单元测试（不依赖 EngineHub）。"""
from __future__ import annotations

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def _load():
    spec = importlib.util.spec_from_file_location(
        "rag_dirty_corpus", ROOT / "tools" / "evaluation" / "rag-dirty-corpus.py"
    )
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


dirty = _load()


def _cases():
    return {
        "course_id": 4178,
        "cases": [
            {
                "id": "D-1",
                "query": "E2E-RES-1.png",
                "forbidden_source_contains": ["E2E-RES-1.png"],
                "reason": "test",
            }
        ],
    }


def test_extract_sources_supports_three_shapes():
    assert dirty.extract_sources({"results": [{"document_name": "a"}]})[0]["document_name"] == "a"
    assert dirty.extract_sources({"data": {"sources": [{"x": 1}]}})[0]["x"] == 1
    assert dirty.extract_sources({"sources": [{"y": 2}]})[0]["y"] == 2
    assert dirty.extract_sources(None) == []


def test_pass_when_dirty_source_absent():
    result = dirty.evaluate(_cases(), lambda cid, q, k: {"results": [{"document_name": "[章节] 正常"}]})
    assert result["ok"] is True
    assert result["rows"][0]["status"] == "PASS"


def test_fail_when_dirty_source_returned():
    result = dirty.evaluate(
        _cases(),
        lambda cid, q, k: {"results": [{"document_name": "[资源] E2E-RES-1.png", "snippet": "x"}]},
    )
    assert result["ok"] is False
    assert result["failed"] == 1
    assert "仍被召回" in result["problems"][0]


def test_invalid_case_is_error():
    bad = {"course_id": 4178, "cases": [{"id": "D-2", "query": "", "forbidden_source_contains": []}]}
    result = dirty.evaluate(bad, lambda cid, q, k: {"results": []})
    assert result["ok"] is False
    assert result["rows"][0]["status"] == "INVALID"


def test_retrieve_exception_is_error():
    def boom(cid, q, k):
        raise TimeoutError("timeout")

    result = dirty.evaluate(_cases(), boom)
    assert result["ok"] is False
    assert result["errors"] == 1
    assert "调用失败" in result["problems"][0]


def test_source_text_covers_document_name_and_snippet():
    assert "doc" in dirty.source_text({"document_name": "doc"})
    assert "snip" in dirty.source_text({"snippet": "snip"})
