"""最小证据长度过滤：占位文档不占 top-k。

X-06 消融实测：学生视角检索返回的 5 条命中里，片段只有 17–52 字（“[章节] 第3章 数据链路层
数据链路层、CSMA/CD 与以太网”），相关分却是 0.88–1.0，模型据此只能拒答。这里锁定过滤行为。
"""
from aicourse_ai.retrieval.corpus.search import filter_min_evidence


def _hit(snippet: str, score: float = 1.0) -> dict:
    return {"document_id": 1, "document_name": "doc", "relevance_score": score, "snippet": snippet}


def test_drops_placeholder_snippets():
    results = [_hit("第3章 数据链路层数据链路层、CSMA/CD 与以太网"), _hit("x" * 200)]
    kept = filter_min_evidence(results, min_chars=60)
    assert len(kept) == 1
    assert kept[0]["snippet"] == "x" * 200


def test_all_placeholders_returns_empty():
    assert filter_min_evidence([_hit("第2章 物理层物理层与数据通信基础")], min_chars=60) == []


def test_zero_threshold_disables_filter():
    results = [_hit("短")]
    assert filter_min_evidence(results, min_chars=0) == results


def test_none_input_is_empty_list():
    assert filter_min_evidence(None) == []