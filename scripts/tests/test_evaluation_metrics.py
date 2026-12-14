"""`tools/evaluation/evaluate.py` 的度量字段守卫。

为什么测它：K-01 的答案正确率评测走 Java `/api/rag/retrieve`，响应字段是
`documentName` / `snippet`；脚本曾只认 `name` / `description`，导致 recall 恒为 0
（2026-12-05 实测）。这里钉住两种形态都能被读到，并保留阴性对照。

运行：`python -m pytest scripts/tests -q`（仓库根）。
"""

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "tools" / "evaluation" / "evaluate.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("evaluate", MODULE_PATH)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


ev = _load_module()


def test_recall_at_k_reads_the_java_contract_fields():
    rows = [{"documentName": "计算机网络-第1章", "snippet": "物理层 数据链路层 网络层"}]
    recall, hits = ev.recall_at_k(rows, ["物理层", "网络层", "传输层"])
    assert recall == 2 / 3
    assert set(hits) == {"物理层", "网络层"}
    # 阴性对照：只认 name/description 的旧写法在同一份 Java 数据上会得到 0
    old = " ".join((r.get("name", "") + " " + r.get("description", "")) for r in rows)
    assert ev.keyword_hits(old, ["物理层", "网络层"]) == []


def test_recall_at_k_keeps_legacy_shape_working():
    rows = [{"name": "知识点", "description": "包含 TCP 三次握手"}]
    recall, hits = ev.recall_at_k(rows, ["TCP", "三次握手"])
    assert recall == 1.0 and set(hits) == {"TCP", "三次握手"}


def test_answer_coverage_and_refusal_signal_are_independent():
    assert ev.answer_coverage("包含物理层与网络层", ["物理层", "网络层"])[0] == 1.0
    assert ev.refused_signal("知识库未涵盖该问题") is True
    assert ev.refused_signal("物理层负责比特传输") is False
    # 阴性对照：正常叙述里的"没有找到"不是拒答（DNS 答案实测假阳性）
    assert ev.refused_signal("如果本地缓存中没有找到对应的 IP 地址，就发起递归查询") is False
