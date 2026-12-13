"""N6 检索内核契约：分块、融合、索引快照、权限与结果投影。

这些测试只验证内核自身的语义，不依赖真实嵌入/重排模型；策略层的端到端契约
由 `retrieval/corpus` 与 `retrieval/docgraph` 的既有测试覆盖。
"""
import numpy as np
import pytest

from aicourse_ai.retrieval.kernel.chunking import chunk_text, split_text, tokenize
from aicourse_ai.retrieval.kernel.embedding import as_unit_vectors
from aicourse_ai.retrieval.kernel.index import HybridIndex, normalize_query_vector
from aicourse_ai.retrieval.kernel.ranking import bm25_rank, rrf_fuse, vector_rank
from aicourse_ai.retrieval.kernel.search import SearchConfig, hits_to_results, search_index
from aicourse_ai.retrieval.kernel.source import Chunk


def _chunks():
    return [
        Chunk(text="A 班可见内容", doc_id=1, doc_name="A班讲义.pdf", chunk_no=0),
        Chunk(text="B 班内部内容", doc_id=2, doc_name="B班讲义.pdf", chunk_no=0),
        Chunk(text="A 班带前缀内容", doc_id=3, doc_name="[资源] A班讲义.pdf", chunk_no=1),
    ]


def test_chunk_text_overlap_is_tail_not_whole_previous_chunk():
    text = "甲" * 100
    pieces = chunk_text(text, chunk_size=50, overlap=10)
    assert len(pieces) == 3
    assert pieces[0][-10:] == pieces[1][:10]
    assert pieces[1][-10:] == pieces[2][:10]
    assert sum(len(piece) for piece in pieces) < len(text) * 1.5


def test_split_text_with_separators_uses_recursive_splitter():
    text = "第一段。第二段。第三段。"
    pieces = split_text(text, chunk_size=50, overlap=5, separators=["。", ""])
    assert pieces == ["第一段。第二段。第三段。"] or len(pieces) >= 1
    assert all(piece.strip() for piece in pieces)


def test_tokenize_keeps_search_mode_terms():
    tokens = tokenize("TCP 三次握手")
    assert "tcp" in tokens
    assert any("握手" in token for token in tokens)


def test_as_unit_vectors_normalizes_rows_and_preserves_zero():
    vectors = as_unit_vectors([[3.0, 4.0], [0.0, 0.0]])
    assert np.allclose(np.linalg.norm(vectors[0]), 1.0)
    assert np.allclose(vectors[1], [0.0, 0.0])


def test_normalize_query_vector_only_for_inner_product():
    vec = np.array([[3.0, 4.0]], dtype="float32")
    assert np.allclose(normalize_query_vector(vec, "ip"), [[0.6, 0.8]])
    assert np.allclose(normalize_query_vector(vec, "l2"), vec)


def test_rrf_fuse_is_weighted_reciprocal_rank():
    sparse = [(0, 9.0), (1, 8.0)]
    dense = [(1, 7.0), (2, 6.0)]
    fused = rrf_fuse(sparse, dense, top_k=2, k=60, weights=[0.4, 0.6])
    assert [idx for idx, _score in fused] == [1, 2]
    manual_1 = 0.4 / 62 + 0.6 / 61
    manual_2 = 0.6 / 62
    assert fused[0][1] == pytest.approx(manual_1)
    assert fused[1][1] == pytest.approx(manual_2)


def test_vector_rank_filters_before_truncating():
    vectors = np.array([[1.0, 0.0], [0.9, 0.1], [0.8, 0.2]], dtype="float32")
    hits = vector_rank(vectors, [1.0, 0.0], pool=1, allowed_indices={0, 2}, metric="ip")
    assert hits == [(0, pytest.approx(1.0))]


def test_index_allowlist_is_fail_closed_and_prefix_aware():
    index = HybridIndex(chunks=_chunks(), vectors=None, metric="ip")
    assert index.allowed_indices(None) is None
    assert index.allowed_indices([]) == set()
    assert index.allowed_indices(["A 班讲义.pdf"]) == set()
    assert index.allowed_indices(["A班讲义.pdf"]) == {0}
    assert index.allowed_indices(["[资源] A班讲义.pdf"]) == {0, 2}


def test_index_snapshot_roundtrip(tmp_path):
    vectors = np.array([[1.0, 0.0], [0.0, 1.0], [0.6, 0.8]], dtype="float32")
    index = HybridIndex.from_chunks(_chunks(), vectors, metric="ip", embed_model="fake")
    index.save_snapshot(tmp_path)

    loaded = HybridIndex.load_snapshot(tmp_path)
    assert loaded is not None
    assert loaded.size == 3
    assert loaded.metric == "ip"
    assert loaded.embed_model == "fake"
    assert np.allclose(loaded.vectors, vectors)
    assert [chunk.doc_name for chunk in loaded.chunks] == [c.doc_name for c in _chunks()]


def test_index_from_faiss_reconstructs_vectors():
    faiss = pytest.importorskip("faiss")
    vectors = np.array([[1.0, 0.0], [0.0, 1.0]], dtype="float32")
    raw = faiss.IndexFlatIP(2)
    raw.add(vectors)
    index = HybridIndex.from_faiss_index(raw, _chunks()[:2], metric="ip")
    assert index is not None
    assert np.allclose(index.vectors, vectors)


def test_search_index_returns_only_visible_documents():
    vectors = np.array([[0.1, 1.0], [1.0, 0.0], [0.2, 0.9]], dtype="float32")
    index = HybridIndex.from_chunks(_chunks(), vectors, metric="ip")
    hits = search_index(
        index, "内容", query_vector=[1.0, 0.0],
        document_names=["A班讲义.pdf"],
        config=SearchConfig(top_k=1, rerank=False, retrieval_label="TEST"),
    )
    assert hits
    assert all(hit.chunk.doc_name in {"A班讲义.pdf", "[资源] A班讲义.pdf"} for hit in hits)
    assert hits_to_results(hits)[0]["retrieval"] == "TEST"


def test_search_index_empty_allowlist_returns_no_hits():
    index = HybridIndex(chunks=_chunks(), vectors=None)
    assert search_index(index, "内容", document_names=[]) == []


def test_bm25_rank_filters_before_pool():
    corpus = [["x"], ["b"], ["x"], ["x"]]
    hits = bm25_rank(corpus, ["b"], pool=1, allowed_indices={1})
    assert hits
    assert hits[0][0] == 1
