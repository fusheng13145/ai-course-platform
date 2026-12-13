"""文档图谱入库用例。

把「上传字节 -> 解析/切块/建索引/建图 -> 更新缓存 -> 同步课程图谱」这段流程
从 HTTP 路由中拆出。路由只负责传输校验与错误信封；本模块负责步骤编排。
"""

from __future__ import annotations

import json
import os
import traceback
from typing import Tuple

from . import config as graph_config
from . import pipeline_runtime
from .kg_bridge import sync_chapter_graph_to_course_kg, sync_hierarchical_tree_to_course_kg
from .naming import UploadedShim, course_doc_name
from .pipeline.ingestion import process_documents
from ..rate_limit import _degrade
from .session_state import _SESSION_LOCK, _sync_session_state
from .runtime import STATE


def ingest_document(
    course_id: int,
    document_name: str,
    content_bytes: bytes,
    build_hierarchical: bool,
    build_global: bool,
    build_chapter: bool,
) -> dict:
    doc_name = course_doc_name(course_id, document_name)
    shim = UploadedShim(doc_name, content_bytes)
    reranker = pipeline_runtime.reranker()
    pipeline, chapters = process_documents(
        [shim],
        reranker,
        graph_config.EMBEDDINGS_MODEL,
        graph_config.OLLAMA_BASE_URL,
        build_hierarchical,
        build_global,
        build_chapter,
    )
    if pipeline is None:
        return _degrade(
            f"文档「{document_name}」未能构建检索管道（请确认 Ollama 已启动且已拉取 "
            f"{graph_config.EMBEDDINGS_MODEL} 嵌入模型）"
        )

    # 统一从磁盘重建课程级管道，保证“刚入库”和“服务重启”走同一段装配代码。
    course_pipeline = pipeline_runtime.rebuild_pipeline_from_disk(course_id)
    if course_pipeline is None:
        course_pipeline = pipeline
        course_pipeline["doc_names"] = [doc_name]
        course_pipeline["reranker"] = reranker
    pipeline_runtime.remember(course_id, course_pipeline)
    try:
        STATE["current_source"] = doc_name
    except Exception:
        pass
    _sync_session_state(course_id, course_pipeline)

    kg = course_pipeline.get("knowledge_graph")
    hierarchical_sync = {"skipped": "not_built"}
    if build_hierarchical:
        tree_path = os.path.join("graph_data", f"{doc_name}_hierarchical.json")
        if os.path.exists(tree_path):
            try:
                with open(tree_path, "r", encoding="utf-8") as f:
                    tree = json.load(f)
                hierarchical_sync = sync_hierarchical_tree_to_course_kg(course_id, tree, doc_name)
            except Exception as exc:
                print(f"[deepgraph] 层次树读取失败（桥接跳过）: {exc}")
                hierarchical_sync = {"skipped": f"tree_read_failed: {exc}"}
    if kg and kg.number_of_edges() > 0:
        hierarchical_sync["global_graph"] = sync_chapter_graph_to_course_kg(
            course_id, kg, doc_name
        )

    chapter_map = chapters.get(doc_name, {}) if isinstance(chapters, dict) else {}
    if not isinstance(chapter_map, dict):
        chapter_map = {}
    return {
        "success": True,
        "course_id": course_id,
        "document_name": document_name,
        "stored_as": doc_name,
        "chapters": len(chapter_map),
        "chapter_names": list(chapter_map.keys())[:20],
        "chunk_count": len(course_pipeline.get("chunks") or []),
        "has_graph": bool(kg and kg.number_of_edges() > 0),
        "graph_edges": (kg.number_of_edges() if kg else 0),
        "course_graph_sync": hierarchical_sync,
        "course_documents": course_pipeline.get("doc_names") or [doc_name],
        "mode": "ENGINE",
        "code": 200,
    }


def ingest_document_serialized(
    course_id: int,
    document_name: str,
    content_bytes: bytes,
    build_hierarchical: bool,
    build_global: bool,
    build_chapter: bool,
) -> dict:
    with _SESSION_LOCK:
        return ingest_document(
            course_id,
            document_name,
            content_bytes,
            build_hierarchical,
            build_global,
            build_chapter,
        )
