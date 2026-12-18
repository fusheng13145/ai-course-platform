# -*- coding: utf-8 -*-
"""提示词全文快照归档守卫（X-06）。

对照三件事：
1. 登记表每个 key 都有快照，且版本一致；
2. 源码提示词与归档哈希一致（措辞改动未重新归档即红）；
3. 阴性对照：篡改文本确实会改变哈希（证明检测器不是恒真）。
"""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "ai" / "prompt-snapshot.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("prompt_snapshot", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


snapshot = _load_module()


def test_every_registry_key_has_snapshot_with_same_version():
    archived = {e["key"]: e for e in
                json.loads(snapshot.ARCHIVE_JSON.read_text(encoding="utf-8"))["entries"]}
    keys = snapshot.registry_keys()
    assert keys, "提示词登记表为空"
    missing = [key for key, _ in keys if key not in archived]
    assert not missing, f"缺少快照：{missing}"
    for key, version in keys:
        assert archived[key]["version"] == version, f"{key} 版本与登记表不一致"
        assert archived[key]["text"].strip(), f"{key} 快照文本为空"
        assert len(archived[key]["sha256"]) == 64, f"{key} 哈希格式不对"


def test_archive_matches_current_source_prompts():
    assert snapshot.check_archive() == 0


def test_tampered_text_changes_hash():
    text, _ = snapshot.extract_prompt("rag")
    assert text.strip(), "rag 抽取结果为空，检测器无从生效"
    assert snapshot.digest(text) != snapshot.digest(text + "泄露答案")


def test_extraction_rejects_unknown_key():
    try:
        snapshot.extract_prompt("not-registered")
    except KeyError:
        return
    raise AssertionError("未登记 key 应抛 KeyError")