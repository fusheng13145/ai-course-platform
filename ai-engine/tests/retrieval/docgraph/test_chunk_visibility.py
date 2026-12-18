"""SC-03d：引擎侧 chunk 级文档白名单过滤。

守三条边界：
1. 白名单过滤发生在候选截断之前（被禁文档不能占满 topK 池）；
2. 缓存键包含白名单（同一 query 不能把 A 班结果复用给 B 班）；
3. 空白名单 fail-closed（不能退化成全课程检索）。
"""
import pytest
from fastapi.testclient import TestClient

from aicourse_ai.retrieval.app import app as retrieval_app
from aicourse_ai.retrieval.docgraph import api as api_server
from aicourse_ai.retrieval.corpus import api as knowledge_api
from aicourse_ai.retrieval.corpus import hyde as corpus_hyde
from aicourse_ai.retrieval.corpus import index_runtime as corpus_index
from aicourse_ai.retrieval.corpus import search as corpus_search
from aicourse_ai.retrieval.corpus import service as ke
from aicourse_ai.retrieval.docgraph.pipeline.retrieval import retrieve_documents
from aicourse_ai.retrieval.docgraph.query_service import _request_document_names
from aicourse_ai.retrieval.docgraph.schemas import QaRequest, RetrieveRequest
from aicourse_ai.retrieval.kernel import index as kernel_index
from aicourse_ai.retrieval.kernel.index import HybridIndex
from aicourse_ai.retrieval.kernel.source import Chunk


def _runtime():
    # 片段长度需超过最小证据门槛（默认 60 字），否则会被占位过滤丢掉；
    # 这里用贴近真实的讲义段落，只保留用于区分班级的关键词。
    a_pad = "本节讲 TCP 三次握手与拥塞控制的关系，并给出抓包实验步骤。" * 2
    b_pad = "本节讲 B 班专属的课程设计说明与评分口径，篇幅与 A 班段落相当。" * 2
    chunks = [
        Chunk(doc_id=1, doc_name="A班讲义.pdf", chunk_no=0, text="A 班可见内容 " + a_pad),
        Chunk(doc_id=2, doc_name="B班讲义.pdf", chunk_no=0, text="B 班内部内容 " + b_pad),
        Chunk(doc_id=3, doc_name="[资源] A班讲义.pdf", chunk_no=1, text="A 班带前缀内容 " + a_pad),
    ]
    return {
        "signature": "test-signature",
        "index": HybridIndex(chunks=chunks),
    }


@pytest.fixture
def fake_search(monkeypatch):
    """把 search 的外部依赖换成确定性桩，只验证权限过滤链路。"""
    runtime = _runtime()
    monkeypatch.setattr(corpus_search.settings, "engine_available", lambda: True)
    monkeypatch.setattr(corpus_index, "INDEX_META", {4178: {"indexed_chunks": 3}})
    monkeypatch.setattr(corpus_index, "load_course_runtime", lambda course_id: runtime)
    monkeypatch.setattr(corpus_hyde, "generate", lambda query: "")
    monkeypatch.setattr(corpus_search.settings, "rerank_enabled", lambda: False)
    monkeypatch.setattr(corpus_search, "_CACHE_TTL", 60.0)
    # 模拟 BM25 排名：B 班排第一，A 班第二/第三。若先截断再过滤，A 班会被挤出。
    monkeypatch.setattr(
        kernel_index, "bm25_rank",
        lambda corpus, query, pool, bm25=None, allowed_indices=None: [
            (i, 3.0 - i) for i in (1, 0, 2)
            if allowed_indices is None or i in allowed_indices
        ][:pool],
    )
    with corpus_search._LOCK:
        corpus_search._CACHE.clear()
    yield runtime
    with corpus_search._LOCK:
        corpus_search._CACHE.clear()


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

    with TestClient(retrieval_app) as client:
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


def test_http_docgraph_retrieve_accepts_document_names(monkeypatch):
    """HTTP 契约：文档图谱检索也要接收白名单字段，而不是只有语料策略有。"""
    captured = []

    monkeypatch.setattr(api_server, "engine_available", lambda: True)
    monkeypatch.setattr(api_server.pipeline_cache, "pipeline_for",
                        lambda course_id: {"doc_names": ["course4178_A班讲义.txt"]})

    def fake_retrieve(req, pipeline):
        captured.append(req.document_names)
        return {"results": [], "mode": "ENGINE", "code": 200}

    monkeypatch.setattr(api_server.query_service, "retrieve_impl", fake_retrieve)

    with TestClient(retrieval_app) as client:
        ok = client.post("/api/v1/deepgraph/retrieve", json={
            "query": "三次握手", "course_id": 4178, "top_k": 3,
            "document_names": ["course4178_A班讲义.txt"],
        })

    assert ok.status_code == 200 and ok.json()["mode"] == "ENGINE"
    assert captured == [["course4178_A班讲义.txt"]]


def test_docgraph_kernel_retrieval_honors_document_allowlist():
    """文档图谱的内核路径也必须按白名单先过滤候选，不能只过滤最终 topK。"""
    chunks = [
        Chunk(doc_name="course4178_A班讲义.txt", text="A班专属术语 三次握手"),
        Chunk(doc_name="course4178_B班讲义.txt", text="B班公开术语 三次握手"),
        Chunk(doc_name="course4178_C班讲义.txt", text="C班公开术语 三次握手"),
    ]
    pipeline = {"index": HybridIndex(chunks=chunks)}
    flags = {"enable_hyde": False, "enable_graph_rag": False,
             "enable_reranking": False, "max_contexts": 2}

    docs = retrieve_documents("A班专属术语 三次握手", pipeline=pipeline, flags=flags,
                              document_names=["course4178_A班讲义.txt"])
    assert docs
    assert {d.metadata["source"] for d in docs} == {"course4178_A班讲义.txt"}


def test_docgraph_empty_allowlist_fails_closed():
    chunks = [Chunk(doc_name="course4178_A班讲义.txt", text="A班讲义 三次握手")]
    pipeline = {"index": HybridIndex(chunks=chunks)}
    flags = {"enable_hyde": False, "enable_graph_rag": False,
             "enable_reranking": False, "max_contexts": 2}

    assert retrieve_documents("三次握手", pipeline=pipeline, flags=flags, document_names=[]) == []


def test_docgraph_request_names_map_display_name_to_course_doc():
    req = RetrieveRequest(query="x", course_id=4178, document_names=["A班讲义.pdf"])
    assert _request_document_names(req, 4178) == ["course4178_A班讲义.pdf"]
    assert _request_document_names(RetrieveRequest(query="x", course_id=4178), 4178) is None


def test_docgraph_request_names_strip_java_display_prefix():
    """Java 权限层给的是 `[资源] 文件名`；文档图索引存的是原始文件名，必须先剥前缀。"""
    req = RetrieveRequest(query="x", course_id=4178, document_names=[
        "[资源] A班讲义.pdf",
        "[章节] 第1章 概述",
    ])
    assert _request_document_names(req, 4178) == [
        "course4178_A班讲义.pdf",
        "course4178_第1章 概述.txt",
    ]


def test_docgraph_legacy_single_document_name_is_not_a_whitelist():
    """旧单数 `document_name` 是来源标签，不能悄悄升级成权限过滤改变既有语义。"""
    req = QaRequest(question="x", course_id=4178, document_name="A班讲义.pdf")
    assert _request_document_names(req, 4178) is None

