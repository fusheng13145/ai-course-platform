"""`tools/evaluation/evaluate.py` 的度量字段守卫。

为什么测它：K-01 的答案正确率评测走 Java `/api/rag/retrieve`，响应字段是
`documentName` / `snippet`；脚本曾只认 `name` / `description`，导致 recall 恒为 0
（2026-12-05 实测）。这里钉住两种形态都能被读到，并保留阴性对照。

运行：`python -m pytest tools/tests -q`（仓库根）。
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


def test_first_relevant_rank_and_reciprocal_rank():
    rows = [
        {"documentName": "资料A", "snippet": "与问题无关的说明"},
        {"documentName": "资料B", "snippet": "包含 TCP 三次握手"},
        {"documentName": "资料C", "snippet": "包含 SYN 与 ACK"},
    ]
    assert ev.first_relevant_rank(rows, ["TCP", "三次握手"]) == 2
    assert ev.reciprocal_rank(rows, ["TCP", "三次握手"]) == 0.5
    # 阴性对照：完全未命中时不能伪造 rank 1
    assert ev.first_relevant_rank(rows, ["不存在关键词"]) is None
    assert ev.reciprocal_rank(rows, ["不存在关键词"]) == 0.0


def test_refusal_correct_uses_explicit_label_only():
    assert ev.refusal_correct({"expected_refusal": True}, "知识库未涵盖该问题") is True
    assert ev.refusal_correct({"expected_refusal": True}, "TCP 是面向连接协议") is False
    assert ev.refusal_correct({"expected_refusal": False}, "TCP 是面向连接协议") is True
    # 无标注时返回 None，不能把普通问题误算成拒答正确
    assert ev.refusal_correct({}, "知识库未涵盖该问题") is None

    # 真实失败形态：先声明资料未涉及、随后仍给出完整实现，不能记为正确拒答
    leaked = ("根据提供的课程资料，资料中并没有涉及快速排序算法的内容。"
              "因此，无法使用资料中的信息来回答这个问题。\n```python\ndef quick_sort(a):\n    return a\n```")
    assert ev.refused_signal(leaked) is True
    assert ev.answer_leak_after_refusal(leaked) is True
    assert ev.refusal_correct({"expected_refusal": True}, leaked) is False

    clean = "根据课程资料，资料中没有涉及快速排序算法，因此无法回答该问题。"
    assert ev.refused_signal(clean) is True
    assert ev.answer_leak_after_refusal(clean) is False
    assert ev.refusal_correct({"expected_refusal": True}, clean) is True

    # 真实干净拒答变体（2026-12-18 守卫基线）：未提及/无法得知/无法直接回答
    for text in (
        "课程资料中并没有提到如何在 Linux 系统中查看磁盘 inode 使用率。",
        "根据提供的课程资料，无法直接回答关于 React 中 useEffect 的问题。",
        "根据提供的课程资料，无法得知 2026 年 FIFA 世界杯冠军是谁。",
        "根据提供的课程资料，这些资料主要涉及计算机网络的相关内容，并没有提及高考数学导数大题的解题技巧。",
    ):
        assert ev.refused_signal(text) is True
        assert ev.answer_leak_after_refusal(text) is False
        assert ev.refusal_correct({"expected_refusal": True}, text) is True

    # 先给答案、末尾才补“资料没有直接提到”不是拒答（CN-G20 误判回归）
    answered = ("根据提供的资料，集线器工作在物理层，交换机在数据链路层，路由器在网络层。"
                "资料中没有直接提到它们在 OSI 模型中的具体位置，但可以根据功能推断。")
    assert ev.refused_signal(answered) is False
    assert ev.refusal_correct({"expected_refusal": False}, answered) is True

    # 先说资料没有、随后用外部常识给方法，属于泄漏（CN-G04 基线样本）
    leaked_method = ("课程资料中并没有提到如何在 Linux 系统中查看磁盘 inode 使用率。"
                     "通常查看 Linux 系统中 inode 使用率的方法是使用 df 命令。")
    assert ev.refused_signal(leaked_method) is True
    assert ev.answer_leak_after_refusal(leaked_method) is True
    assert ev.refusal_correct({"expected_refusal": True}, leaked_method) is False


def test_evaluate_question_survives_retrieve_failure():
    class BrokenClient:
        def post(self, *args, **kwargs):
            raise RuntimeError("engine down")

    row = ev.evaluate_question(
        BrokenClient(),
        {"id": "T-1", "course": "计算机网络", "domain": "测试", "difficulty": "easy",
         "question": "TCP 三次握手", "keywords": ["TCP", "三次握手"]},
        4178, 5, False,
    )
    assert row["retrieve_count"] == 0
    assert row["retrieve_mode"] == ""
    assert "engine down" in row["retrieve_error"]
    assert row["first_hit_rank"] is None


def test_evaluate_question_deepgraph_uses_deepgraph_endpoint():
    calls = []

    class Client:
        def post(self, path, params=None, **kwargs):
            calls.append((path, params))
            return {"data": {"mode": "ENGINE", "results": [{"snippet": "TCP 三次握手"}]}}

    row = ev.evaluate_question(
        Client(),
        {"id": "T-2", "course": "计算机网络", "domain": "测试", "difficulty": "easy",
         "question": "TCP 三次握手", "keywords": ["TCP", "三次握手"]},
        4178, 5, False, strategy="deepgraph",
    )
    assert calls and calls[0][0] == "/rag/deepgraph/retrieve"
    assert row["retrieval_strategy"] == "deepgraph"
    assert row["retrieve_mode"] == "ENGINE"
    assert row["recall@k"] == 1.0


def test_summarize_rows_keeps_human_metrics_null_without_ratings():
    rows = [
        {"id": "Q1", "recall@k": 1.0, "reciprocal_rank": 1.0, "coverage": 0.8,
         "refused": False, "expected_refusal": False, "refusal_correct": True},
        {"id": "Q2", "recall@k": 0.0, "reciprocal_rank": 0.0, "coverage": 0.2,
         "refused": False, "expected_refusal": False, "refusal_correct": True},
        {"id": "Q3", "recall@k": 0.0, "reciprocal_rank": 0.0, "coverage": 0.0,
         "refused": True, "expected_refusal": True, "refusal_correct": True},
    ]
    summary = ev.summarize_rows(rows, {})
    assert summary["answerable_questions"] == 2
    assert summary["retrieval_hit@k"] == 0.5
    assert summary["mrr@k"] == 0.5
    assert summary["refusal_accuracy"] == 1.0
    assert summary["human_correct_rate"] is None
    assert summary["human_faithfulness_rate"] is None
    assert summary["human_rated_count"] == 0

    rated = ev.summarize_rows(rows, {"Q1": {"correct": 1, "faithful": 1},
                                     "Q2": {"correct": 0, "faithful": 0}})
    assert rated["human_correct_rate"] == 0.5
    assert rated["human_faithfulness_rate"] == 0.5
    assert rated["human_rated_count"] == 2


def test_load_qa_and_ratings_custom_files(tmp_path):
    qa_file = tmp_path / "qa.json"
    qa_file.write_text('{"meta": {}, "questions": [{"id": "Q1"}]}', encoding="utf-8")
    assert ev.load_qa(str(qa_file))["questions"][0]["id"] == "Q1"

    csv_file = tmp_path / "ratings.csv"
    csv_file.write_text("id,correct,faithful\nQ1,1,0\nQ2,0,1\n", encoding="utf-8")
    ratings = ev.load_ratings(str(csv_file))
    assert ratings["Q1"] == {"correct": 1, "faithful": 0}
    assert ratings["Q2"] == {"correct": 0, "faithful": 1}

    json_file = tmp_path / "ratings.json"
    json_file.write_text('[{"question_id": "Q1", "correct": true, "faithfulness": 1}]',
                         encoding="utf-8")
    ratings_json = ev.load_ratings(str(json_file))
    assert ratings_json["Q1"] == {"correct": 1, "faithful": 1}


def test_guardrail_set_has_balanced_labels_and_keeps_100_set_untouched():
    main = ev.load_qa(str(ROOT / "tools" / "evaluation" / "qa-set-4178-100.json"))
    guard = ev.load_qa(str(ROOT / "tools" / "evaluation" / "qa-set-4178-guardrails.json"))
    assert len(main["questions"]) == 100
    assert len(guard["questions"]) == 20
    refusal = [q for q in guard["questions"] if q.get("expected_refusal") is True]
    controls = [q for q in guard["questions"] if q.get("expected_refusal") is False]
    assert len(refusal) == 10 and len(controls) == 10
    assert all(q.get("human_reviewed") is False for q in guard["questions"])

    merged = ev.load_qa_many([
        str(ROOT / "tools" / "evaluation" / "qa-set-4178-100.json"),
        str(ROOT / "tools" / "evaluation" / "qa-set-4178-guardrails.json"),
    ])
    assert merged["meta"]["total"] == 120
    assert len({q["id"] for q in merged["questions"]}) == 120


def test_load_qa_many_rejects_duplicate_ids(tmp_path):
    a = tmp_path / "a.json"
    b = tmp_path / "b.json"
    payload = '{"meta": {}, "questions": [{"id": "Q1", "question": "x"}]}'
    a.write_text(payload, encoding="utf-8")
    b.write_text(payload, encoding="utf-8")
    try:
        ev.load_qa_many([str(a), str(b)])
    except ValueError as exc:
        assert "重复" in str(exc)
    else:
        raise AssertionError("重复 ID 必须被拒绝")
