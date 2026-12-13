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
            from ..kernel.ranking import get_cross_encoder

            _RERANKER = get_cross_encoder(graph_config.CROSS_ENCODER_MODEL)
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
    stored = []
    for doc in docs:
        metadata = getattr(doc, "metadata", None)
        if not isinstance(metadata, dict) or "_rerank_score" not in metadata:
            stored = None
            break
        stored.append(float(metadata["_rerank_score"]))
    if stored is not None:
        return stored
    model = reranker()
    if model is None:
        return None
    try:
        from ..kernel.ranking import score_with_model
        from ..kernel.source import text_of

        scores = score_with_model(model, query, [text_of(doc) for doc in docs])
        return None if scores is None else [float(s) for s in scores]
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


def rebuild_pipeline_from_disk(course_id: int) -> Optional[dict]:
    """服务重启后按持久化数据重建课程管道（多文档聚合成课程级管道）。"""
    doc_names = course_doc_names(course_id)
    if not doc_names:
        return None
    try:
        from ..kernel.embedding import EmbeddingSpec, get_embedder
        from ..kernel.index import HybridIndex
        import networkx as nx

        embeddings = get_embedder(EmbeddingSpec.ollama(
            graph_config.EMBEDDINGS_MODEL, graph_config.OLLAMA_BASE_URL))
        merged_index: Optional[HybridIndex] = None
        combined_kg = nx.Graph()
        for name in doc_names:
            faiss_db = persistence.load_faiss_index(name, embeddings)
            if faiss_db is not None:
                part = HybridIndex.from_langchain_faiss(
                    faiss_db, metric="l2", embed_model=graph_config.EMBEDDINGS_MODEL)
                if part is not None and part.size:
                    merged_index = part if merged_index is None else merged_index.merge(part)
            kg = persistence.load_global_graph(name)
            if kg is not None and kg.number_of_edges() > 0:
                combined_kg = nx.compose(combined_kg, kg)
        if merged_index is None or merged_index.size == 0:
            return None
        pipeline = {
            "index": merged_index,
            "knowledge_graph": combined_kg if combined_kg.number_of_edges() > 0 else None,
            "reranker": reranker(),
            "doc_names": doc_names,
            "chunks": merged_index.chunks,
        }
        print(
            f"[deepgraph] 课程 {course_id} 管道重建完成: {len(doc_names)} 文档 / "
            f"{merged_index.size} 块 / 图 {combined_kg.number_of_edges()} 边"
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
