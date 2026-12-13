"""文档图谱的检索与问答用例。

路由只做参数校验；本模块负责组装检索上下文、图谱上下文、重排分数与回答信封。
"""

from __future__ import annotations

from typing import List

from . import config as graph_config
from . import pipeline_runtime
from . import service as graph_service
from .graph_repository import neo4j_db
from .naming import course_doc_name, source_name_for
from .pipeline.retrieval import retrieve_documents
from ..rate_limit import _degrade
from .session_state import _apply_flags, _sync_session_state
from .runtime import STATE


def retrieve_impl(req, pipeline: dict) -> dict:
    _sync_session_state(req.course_id, pipeline)
    _apply_flags({
        "enable_hyde": req.enable_hyde,
        "enable_graph_rag": req.enable_graph_rag,
        "enable_reranking": req.enable_reranking,
        "max_contexts": req.top_k,
    })
    docs = retrieve_documents(
        req.query,
        graph_config.OLLAMA_API_URL,
        graph_config.MODEL,
        "",
        flags=STATE,
        pipeline=pipeline,
    )
    scores = pipeline_runtime.rerank_scores(req.query, docs)
    results = []
    for i, doc in enumerate(docs):
        page = getattr(doc, "page_content", "") or ""
        if not page:
            continue
        results.append({
            "document_id": None,
            "document_name": source_name_for(doc, pipeline),
            "relevance_score": scores[i] if scores is not None else None,
            "rank": i + 1,
            "snippet": page[:800],
            "retrieval": "VECTOR",
        })
    graph_lines: List[str] = []
    if STATE.get("enable_graph_rag", True):
        try:
            entities = graph_service.extract_entities_from_prompt(req.query)
            if entities:
                for name in (pipeline.get("doc_names") or []):
                    ctx = neo4j_db.query_graph_context(entities, name)
                    if ctx:
                        graph_lines.extend([ln for ln in ctx.split("\n") if ln.strip()])
        except Exception as exc:
            print(f"[deepgraph] 图谱上下文获取失败（跳过）: {exc}")
    return {
        "results": results,
        "graph_context": "\n".join(graph_lines[:40]),
        "mode": "ENGINE",
        "code": 200,
    }


def qa_impl(req, pipeline: dict) -> dict:
    _sync_session_state(req.course_id, pipeline)
    _apply_flags({
        "enable_hyde": req.enable_hyde,
        "enable_graph_rag": req.enable_graph_rag,
        "enable_reranking": req.enable_reranking,
    })
    source_doc = ""
    if req.document_name:
        source_doc = course_doc_name(req.course_id, req.document_name)
    else:
        doc_names = pipeline.get("doc_names") or []
        source_doc = doc_names[-1] if doc_names else ""
    STATE["current_source"] = source_doc

    vector_docs: list = []
    graph_lines: List[str] = []
    if req.answer_mode in ("向量检索 + 知识图谱", "仅向量检索"):
        vector_docs = retrieve_documents(
            req.question,
            graph_config.OLLAMA_API_URL,
            graph_config.MODEL,
            "\n".join(str(m.get("content", "")) for m in req.chat_history[-5:]),
            flags=STATE,
            pipeline=pipeline,
        )
    if req.answer_mode in ("向量检索 + 知识图谱", "仅知识图谱"):
        try:
            entities = graph_service.extract_entities_from_prompt(req.question)
            if entities:
                for name in (pipeline.get("doc_names") or []):
                    ctx = neo4j_db.query_graph_context(entities, name)
                    if ctx:
                        graph_lines.extend([ln for ln in ctx.split("\n") if ln.strip()])
        except Exception as exc:
            print(f"[deepgraph] 图谱上下文获取失败（跳过）: {exc}")

    vector_context = "\n".join(
        f"> 来源 {i + 1}: {getattr(d, 'page_content', '')}" for i, d in enumerate(vector_docs)
    )
    parts = []
    if vector_context:
        parts.append(f"【向量检索上下文】\n{vector_context}")
    if graph_lines:
        parts.append("【图谱关系上下文】\n" + "\n".join(graph_lines[:40]))
    context = "\n\n".join(parts)

    answer, llm_prompt = graph_service.generate_llm_response(req.question, context)
    sources = []
    scores = pipeline_runtime.rerank_scores(req.question, vector_docs)
    for i, doc in enumerate(vector_docs):
        page = getattr(doc, "page_content", "") or ""
        if page:
            sources.append({
                "document_id": None,
                "document_name": source_name_for(doc, pipeline) or source_doc,
                "relevance_score": scores[i] if scores is not None else None,
                "rank": i + 1,
                "snippet": page[:800],
            })
    if not answer:
        return _degrade("生成模型返回空回答（请检查 LLM_PROVIDER / DEEPSEEK_API_KEY / Ollama）")
    return {
        "answer": answer,
        "llm_prompt": llm_prompt,
        "sources": sources,
        "source_doc": source_doc,
        "answer_mode": req.answer_mode,
        "mode": "ENGINE",
        "code": 200,
    }
