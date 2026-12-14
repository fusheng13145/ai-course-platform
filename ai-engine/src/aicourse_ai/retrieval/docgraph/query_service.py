"""文档图谱的检索与问答用例。

路由只做参数校验；本模块负责组装检索上下文、图谱上下文、重排分数与回答信封。
"""

from __future__ import annotations

from typing import List

from . import config as graph_config
from . import pipeline_cache
from . import generation as generation_layer
from .graph_repository import neo4j_db
from .naming import course_doc_name, course_id_from_doc, source_name_for
from .pipeline.retrieval import retrieve_documents
from ..rate_limit import _degrade
from .state_sync import apply_request_flags, sync_state
from .state import STATE


_DISPLAY_PREFIXES = ("[资源] ", "[章节] ", "[课程简介] ")


def _strip_display_prefix(name: str) -> str:
    """Java 权限层给的是展示名（`[资源] 文件.pdf`）；文档图索引存的是原始文件名。"""
    for prefix in _DISPLAY_PREFIXES:
        if name.startswith(prefix):
            return name[len(prefix):].strip()
    return name


def _request_document_names(req, course_id) -> list[str] | None:
    """请求里的 `document_names` → 管道内部文档名。

    `None` 表示不收窄；空列表保持为空（fail-closed）。展示名前缀先剥掉，未带
    课程前缀的裸名再按 `course_doc_name` 映射一次。旧单数 `document_name` 只作
    问答的来源标签，不升级成权限白名单，避免改变既有客户端语义。
    """
    raw = getattr(req, "document_names", None)
    if raw is None:
        return None
    names = []
    for name in raw:
        if not isinstance(name, str):
            continue
        value = _strip_display_prefix(name.strip())
        if not value:
            continue
        if course_id and course_id_from_doc(value) is None:
            value = course_doc_name(course_id, value)
        names.append(value)
    return names


def _graph_doc_names(pipeline: dict, document_names: list[str] | None) -> list[str]:
    if document_names is not None:
        return document_names
    return list(pipeline.get("doc_names") or [])


def retrieve_impl(req, pipeline: dict) -> dict:
    sync_state(req.course_id, pipeline)
    apply_request_flags({
        "enable_hyde": req.enable_hyde,
        "enable_graph_rag": req.enable_graph_rag,
        "enable_reranking": req.enable_reranking,
        "max_contexts": req.top_k,
    })
    document_names = _request_document_names(req, req.course_id)
    docs = retrieve_documents(
        req.query,
        graph_config.OLLAMA_API_URL,
        graph_config.MODEL,
        "",
        flags=STATE,
        pipeline=pipeline,
        document_names=document_names,
    )
    scores = pipeline_cache.rerank_scores(req.query, docs)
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
            entities = generation_layer.extract_entities_from_prompt(req.query)
            if entities:
                for name in _graph_doc_names(pipeline, document_names):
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
    sync_state(req.course_id, pipeline)
    apply_request_flags({
        "enable_hyde": req.enable_hyde,
        "enable_graph_rag": req.enable_graph_rag,
        "enable_reranking": req.enable_reranking,
    })
    document_names = _request_document_names(req, req.course_id)
    if document_names == []:
        return _degrade("document_names 为空：没有可见文档，拒绝在无上下文条件下生成")
    source_doc = ""
    if document_names:
        source_doc = document_names[0]
    elif req.document_name:
        source_doc = course_doc_name(req.course_id, req.document_name) if req.course_id else req.document_name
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
            document_names=document_names,
        )
    if req.answer_mode in ("向量检索 + 知识图谱", "仅知识图谱"):
        try:
            entities = generation_layer.extract_entities_from_prompt(req.question)
            if entities:
                for name in _graph_doc_names(pipeline, document_names):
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

    answer, llm_prompt = generation_layer.generate_llm_response(req.question, context)
    sources = []
    scores = pipeline_cache.rerank_scores(req.question, vector_docs)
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
