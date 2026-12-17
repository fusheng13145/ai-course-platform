# -*- coding: utf-8 -*-
"""AI 追溯查询脚本的纯函数测试（不连接数据库）。"""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "ops" / "ai-trace-query.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("ai_trace_query", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


trace = _load_module()

SOURCES = [
    {
        "documentId": 101,
        "documentName": "计算机网络-第6章-传输层",
        "relevanceScore": 0.83,
        "snippet": "TCP 通过三次握手建立可靠连接。",
    }
]


def _message(**overrides):
    row = {
        "id": 12,
        "session_id": "s-1",
        "role": "assistant",
        "content": "TCP 是面向连接的协议。",
        "trace_id": "t-1",
        "sources_json": json.dumps(SOURCES, ensure_ascii=False),
        "corpus_version": "abc1234567890def",
        "created_at": "2026-12-12 10:00:00",
    }
    row.update(overrides)
    return row


def _call(**overrides):
    row = {
        "id": 7,
        "user_id": 1,
        "course_id": 4178,
        "scene": "QA_ASK",
        "trace_id": "t-1",
        "provider": "deepseek",
        "model": "deepseek-chat",
        "prompt_tokens": 120,
        "completion_tokens": 300,
        "duration_ms": 850,
        "success": 1,
        "error_msg": None,
        "created_at": "2026-12-12 10:00:00",
    }
    row.update(overrides)
    return row


def test_parse_sources_accepts_array_object_and_bad_values():
    assert trace.parse_sources(json.dumps(SOURCES)) == SOURCES
    assert trace.parse_sources({"sources": SOURCES}) == SOURCES
    assert trace.parse_sources("") == []
    assert trace.parse_sources(None) == []
    assert trace.parse_sources("not-json") == []
    assert trace.parse_sources("[1, 2]") == []
    assert trace.parse_sources(b'[{"documentName": "x"}]')[0]["documentName"] == "x"


def test_build_report_marks_found_when_message_exists():
    report = trace.build_report(
        trace_id="t-1",
        session_id=None,
        messages=[_message()],
        calls=[_call()],
        session={"session_id": "s-1", "user_id": 1, "course_id": 4178},
    )
    assert report["found"] is True
    assert report["messages"][0]["sources"][0]["documentId"] == 101
    assert report["calls"][0]["model"] == "deepseek-chat"


def test_build_report_not_found_when_all_empty():
    report = trace.build_report(
        trace_id="missing", session_id=None, messages=[], calls=[], session=None
    )
    assert report["found"] is False


def test_render_text_contains_chain_fields_and_no_crash_on_missing_session():
    report = trace.build_report(
        trace_id="t-1",
        session_id=None,
        messages=[_message()],
        calls=[_call()],
        session=None,
    )
    text = trace.render_text(report)
    assert "trace=t-1" in text
    assert "corpus=abc1234567890def" in text
    assert "TCP 通过三次握手建立可靠连接。" in text
    assert "deepseek/deepseek-chat" in text
    assert "会话：未找到" in text


def test_render_text_handles_assistant_without_sources():
    report = trace.build_report(
        trace_id="t-1",
        session_id=None,
        messages=[_message(sources_json=None)],
        calls=[],
        session=None,
    )
    text = trace.render_text(report)
    assert "来源：无" in text
    assert "调用链：未找到" in text
