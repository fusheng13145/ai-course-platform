"""文档图谱的进程内管道运行时。

职责边界：只管理「课程 -> 检索管道」的缓存、惰性重排器与从磁盘重建，
不处理 HTTP、参数校验或响应组装。路由通过本模块取管道，入库用例在写入后
调用 ``remember``/``forget`` 让缓存与磁盘保持一致。
"""

from __future__ import annotations

import threading
import traceback
from typing import Dict, List, Optional

from . import config as graph_config
from .naming import doc_prefix
from .pipeline import persistence
from .runtime import STATE

PIPELINES: Dict[int, dict] = {}
PIPELINE_LOCK = threading.RLock()
_RERANKER = None
_RERANKER_LOCK = threading.Lock()


def reranker():
    """惰性加载 CrossEncoder；失败返回 None，由检索管线自动跳过重排。"""
    global _RERANKER
    if _RERANKER is not None:
        return _RERANKER
    with _RERANKER_LOCK:
        if _RERANKER is not None:
            return _RERANKER
        try:
            from sentence_transformers import CrossEncoder

            _RERANKER = CrossEncoder(graph_config.CROSS_ENCODER_MODEL)
        except Exception as exc:
            print(f"[deepgraph] CrossEncoder 加载失败（重排将自动跳过）: {exc}")
            _RERANKER = None
    return _RERANKER


def reranker_loaded() -> bool:
    return _RERANKER is not None


def rerank_scores(query: str, docs: list) -> Optional[List[float]]:
    """返回与 docs 对齐的真实 CrossEncoder 分数；不可用时 None，不伪造序号分。"""
    if not docs or not STATE.get("enable_reranking", True):
        return None
    model = reranker()
    if model is None:
        return None
    try:
        pairs = [[query, getattr(d, "page_content", "") or ""] for d in docs]
        scores = model.predict(pairs)
        return [float(s) for s in scores]
    except Exception as exc:
        print(f"[deepgraph] 重排分数计算失败，按缺失透出: {type(exc).__name__}: {exc}")
        return None


def course_doc_names(course_id: int) -> List[str]:
    try:
        metadata = persistence.load_metadata()
        prefix = doc_prefix(course_id)
        names = [n for n in metadata.get("doc_names", []) if n.startswith(prefix)]
        return [n for n in names if persistence.get_saved_document_path(n)]
    except Exception:
        return []


def chunks_from_faiss(faiss_db) -> list:
    try:
        docs = []
        for internal_id in list(faiss_db.index_to_docstore_id.values()):
            doc = faiss_db.docstore.search(internal_id)
            if doc is not None and getattr(doc, "page_content", ""):
                docs.append(doc)
        return docs
    except Exception as exc:
        print(f"[deepgraph] FAISS docstore 读回失败: {exc}")
        return []


def rebuild_pipeline_from_disk(course_id: int) -> Optional[dict]:
    """服务重启后按持久化数据重建课程管道（多文档聚合成课程级管道）。"""
    doc_names = course_doc_names(course_id)
    if not doc_names:
        return None
    try:
        from langchain_ollama import OllamaEmbeddings
        from langchain_community.retrievers import BM25Retriever
        from langchain_community.vectorstores import FAISS
        from langchain_classic.retrievers import EnsembleRetriever
        import networkx as nx

        embeddings = OllamaEmbeddings(
            model=graph_config.EMBEDDINGS_MODEL, base_url=graph_config.OLLAMA_BASE_URL
        )
        merged_faiss: Optional[FAISS] = None
        chunk_docs: list = []
        combined_kg = nx.Graph()
        for name in doc_names:
            faiss_db = persistence.load_faiss_index(name, embeddings)
            if faiss_db is not None:
                chunk_docs.extend(chunks_from_faiss(faiss_db))
                if merged_faiss is None:
                    merged_faiss = faiss_db
                else:
                    merged_faiss.merge_from(faiss_db)
            kg = persistence.load_global_graph(name)
            if kg is not None and kg.number_of_edges() > 0:
                combined_kg = nx.compose(combined_kg, kg)
        if merged_faiss is None or not chunk_docs:
            return None
        bm25 = BM25Retriever.from_documents(chunk_docs)
        bm25.k = 5
        ensemble = EnsembleRetriever(
            retrievers=[bm25, merged_faiss.as_retriever(search_kwargs={"k": 5})],
            weights=[0.4, 0.6],
        )
        pipeline = {
            "ensemble": ensemble,
            "knowledge_graph": combined_kg if combined_kg.number_of_edges() > 0 else None,
            "reranker": reranker(),
            "doc_names": doc_names,
            "chunks": chunk_docs,
        }
        print(
            f"[deepgraph] 课程 {course_id} 管道重建完成: {len(doc_names)} 文档 / "
            f"{len(chunk_docs)} 块 / 图 {combined_kg.number_of_edges()} 边"
        )
        return pipeline
    except Exception as exc:
        print(f"[deepgraph] 课程 {course_id} 管道重建失败: {exc}")
        traceback.print_exc()
        return None


def pipeline_for(course_id: Optional[int]) -> Optional[dict]:
    if course_id is None:
        return None
    with PIPELINE_LOCK:
        pipeline = PIPELINES.get(course_id)
        if pipeline is None:
            pipeline = rebuild_pipeline_from_disk(course_id)
            if pipeline is not None:
                PIPELINES[course_id] = pipeline
        return pipeline


def remember(course_id: int, pipeline: dict) -> None:
    with PIPELINE_LOCK:
        PIPELINES[course_id] = pipeline


def forget(course_id: int) -> None:
    with PIPELINE_LOCK:
        PIPELINES.pop(course_id, None)
