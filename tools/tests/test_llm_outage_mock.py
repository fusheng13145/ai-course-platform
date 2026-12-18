# -*- coding: utf-8 -*-
"""故障上游模拟服务的模式映射测试（X-06 网络演练）。"""

from __future__ import annotations

import importlib.util
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "ai" / "llm-outage-mock.py"


def _load():
    spec = importlib.util.spec_from_file_location("llm_outage_mock", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


mock = _load()


def test_status_modes():
    for mode, expected in (("auth401", 401), ("quota429", 429), ("server500", 500),
                           ("empty", 200), ("ok", 200)):
        mock.STATE.update({"mode": mode, "failures": 0, "hits": 0})
        status, body, _ = mock._next_outcome()
        assert status == expected, f"{mode} 期望 {expected}，实得 {status}"
        if mode == "empty":
            assert '"choices": []' in body
        if mode == "ok":
            assert mock.ANSWER in body


def test_flaky_recovers_after_configured_failures():
    mock.STATE.update({"mode": "flaky", "failures": 0, "flaky_failures": 2, "hits": 0})
    statuses = [mock._next_outcome()[0] for _ in range(3)]
    assert statuses == [500, 500, 200]


def test_unknown_mode_rejected_by_control_endpoint():
    assert "auth401" in mock.MODES and "ok" in mock.MODES
    assert "not-a-mode" not in mock.MODES