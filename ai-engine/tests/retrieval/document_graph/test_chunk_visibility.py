"""SC-03d：引擎侧 chunk 级文档白名单过滤。

守三条边界：
1. 白名单过滤发生在候选截断之前（被禁文档不能占满 topK 池）；
2. 缓存键包含白名单（同一 query 不能把 A 班结果复用给 B 班）；
3. 空白名单 fail-closed（不能退化成全课程检索）。
"""
import pytest
from fastapi.testclient import TestClient

from aicourse_ai.capabilities.retrieval.document_graph import app as _dg_app  # noqa: F401 - 先装配 app，routes.app 才有值
from aicourse_ai.capabilities.retrieval.document_graph import api as api_server
from aicourse_ai.capabilities.retrieval.knowledge_base import api as knowledge_api
from aicourse_ai.capabilities.retrieval.knowledge_base import service as ke


def _runtime():
    chunks = [
        {"doc_id": 1, "doc_name": "A班讲义.pdf", "chunk_no": 0, "text": "A 班可见内容"},
        {"doc_id": 2, "doc_name": "B班讲义.pdf", "chunk_no": 0, "text": "B 班内部内容"},
        {"doc_id": 3, "doc_name": "[资源] A班讲义.pdf", "chunk_no": 1, "text": "A 班带前缀内容"},
    ]
    return {
        "signature": "test-signature",
        "chunks": chunks,
        "corpus_tokens": [[], [], []],
        "bm25": None,
        "index": None,
    }


@pytest.fixture
def fake_search(monkeypatch):
    """把 search 的外部依赖换成确定性桩，只验证权限过滤链路。"""
    runtime = _runtime()
    monkeypatch.setattr(ke, "engine_available", lambda: True)
    monkeypatch.setattr(ke, "_load_store", lambda: None)
    monkeypatch.setattr(ke, "_INDEX_META", {4178: {"indexed_chunks": 3}})
    monkeypatch.setattr(ke, "_load_course_runtime", lambda course_id: runtime)
    monkeypatch.setattr(ke, "_hyde_generate", lambda query: "")
    monkeypatch.setattr(ke, "rerank_candidates", lambda query, candidates, top_k: candidates[:top_k])
    monkeypatch.setattr(ke, "_SEARCH_CACHE_TTL", 60.0)
    # 模拟 BM25 排名：B 班排第一，A 班第二/第三。若先截断再过滤，A 班会被挤出。
    monkeypatch.setattr(
        ke, "bm25_rank",
        lambda corpus, query, pool, bm25=None, allowed_indices=None: [
            (i, 3.0 - i) for i in (1, 0, 2)
            if allowed_indices is None or i in allowed_indices
        ][:pool],
    )
    with ke._SEARCH_CACHE_LOCK:
        ke._SEARCH_CACHE.clear()
    yield runtime
    with ke._SEARCH_CACHE_LOCK:
        ke._SEARCH_CACHE.clear()


def test_filter_before_topk_keeps_visible_document(fake_search):
    """B 班文档 BM25 第一，但 A 班白名单仍应拿到 A 班片段。"""
    results = ke.search("讲义", 4178, top_k=2, document_names=["A班讲义.pdf"])

    assert results
    assert all(item["document_name"] in {"A班讲义.pdf", "[资源] A班讲义.pdf"} for item in results)
    assert all("B班" not in item["document_name"] for item in results)


def test_cache_is_partitioned_by_document_allowlist(fake_search):
    """同一 query 先查 A 班再查 B 班，不能命中 A 班缓存。"""
    first = ke.search("讲义", 4178, top_k=2, document_names=["A班讲义.pdf"])
    second = ke.search("讲义", 4178, top_k=2, document_names=["B班讲义.pdf"])

    assert first
    assert second
    assert all(item["document_name"] != "B班讲义.pdf" for item in first)
    assert all(item["document_name"] == "B班讲义.pdf" for item in second)


def test_unfiltered_and_filtered_results_do_not_share_cache(fake_search):
    """教师视角（无白名单）不能把全量结果缓存给随后带白名单的学生请求。"""
    unfiltered = ke.search("讲义", 4178, top_k=3)
    filtered = ke.search("讲义", 4178, top_k=3, document_names=["B班讲义.pdf"])

    assert len(unfiltered) == 3
    assert len(filtered) == 1
    assert filtered[0]["document_name"] == "B班讲义.pdf"


def test_empty_allowlist_fails_closed(fake_search):
    """空列表表示没有可见文档，必须返回空而不是退化成全量检索。"""
    assert ke.search("讲义", 4178, top_k=3, document_names=[]) == []


def test_prefix_variant_matches_java_visible_name(fake_search):
    """Java 传带前缀展示名时，引擎 chunk 的裸名也应命中。"""
    results = ke.search("讲义", 4178, top_k=3, document_names=["[资源] A班讲义.pdf"])

    names = {item["document_name"] for item in results}
    assert {"A班讲义.pdf", "[资源] A班讲义.pdf"} <= names


def test_http_retrieve_forwards_document_names(monkeypatch):
    """HTTP 契约：document_names 必须透传到引擎；空列表也要透传而不是省略。"""
    captured = []

    monkeypatch.setattr(knowledge_api, "_engine_ready_for", lambda course_id: True)

    def fake_search(query, course_id, top_k, document_names=None):
        captured.append(document_names)
        return []

    monkeypatch.setattr(ke, "search", fake_search)

    with TestClient(api_server.app) as client:
        ok = client.post("/api/v1/rag/retrieve", json={
            "query": "讲义", "course_id": 4178, "top_k": 3,
            "document_names": ["[资源] A班讲义.pdf"],
        })
        empty = client.post("/api/v1/rag/retrieve", json={
            "query": "讲义", "course_id": 4178, "top_k": 3, "document_names": [],
        })

    assert ok.status_code == 200 and ok.json()["mode"] == "ENGINE"
    assert empty.status_code == 200 and empty.json()["mode"] == "ENGINE"
    assert captured == [["[资源] A班讲义.pdf"], []]

