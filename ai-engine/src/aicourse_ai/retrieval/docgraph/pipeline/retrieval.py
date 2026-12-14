"""混合检索流水线（本项目自有实现）

`retrieve_documents(query, ollama_api_url, model, chat_history="", flags=None, pipeline=None)`

四段式召回，对应申报书「向量化 → 语义召回 → 图查询 → 生成融合」的前半段：

1. **HyDE（可选）**：让生成模型先写一段假设答案，用它的向量去检索，缓解
   "提问短、文档长"的语义错配；模型不可用时直接用原问题，绝不吞异常。
2. **混合召回**：BM25（关键词）+ FAISS（向量）双路，权重 0.4 / 0.6。
3. **图召回**：`retrieve_from_graph` 按实体重合度补关系文本。
4. **重排（可选）**：CrossEncoder 打分后重排；未加载模型时保持召回顺序。

开关与上下文条数由调用方以 `flags` 传入（来自 `runtime_state.STATE`），
本模块不读任何全局会话状态，也不 import Streamlit。
"""

from __future__ import annotations

import os
from typing import Any, Dict, List, Optional

import requests

from ...kernel.source import normalize_document_names
from .graph_builder import retrieve_from_graph

_HYDE_PROMPT = (
    "请针对下面的问题写一段 120 字以内的专业性回答草稿，用于检索相似资料，"
    "只输出草稿正文。\n\n问题：{query}"
)


def _state(flags: Optional[Dict[str, Any]]) -> Dict[str, Any]:
    if flags is not None:
        return flags
    from .. import runtime

    return runtime_state.STATE


def _hyde(query: str, ollama_api_url: str, model: str) -> str:
    try:
        response = requests.post(
            ollama_api_url,
            json={
                "model": model,
                "prompt": _HYDE_PROMPT.format(query=query),
                "stream": False,
                "options": {"temperature": 0.3},
            },
            timeout=20,
        )
        response.raise_for_status()
        draft = str((response.json() or {}).get("response") or "").strip()
        return draft or query
    except Exception as exc:
        print(f"[deepgraph] HyDE 生成失败，改用原问题: {type(exc).__name__}: {exc}")
        return query


def _dedupe(docs: List[Any]) -> List[Any]:
    seen: List[str] = []
    out: List[Any] = []
    for doc in docs:
        content = (getattr(doc, "page_content", "") or "").strip()
        if not content or content in seen:
            continue
        seen.append(content)
        out.append(doc)
    return out


def _rerank(query: str, docs: List[Any], reranker: Any) -> List[Any]:
    if not docs or reranker is None:
        return docs
    try:
        pairs = [[query, getattr(doc, "page_content", "") or ""] for doc in docs]
        scores = reranker.predict(pairs)
        ranked = sorted(zip(docs, scores), key=lambda item: -float(item[1]))
        for doc, score in ranked:
            metadata = getattr(doc, "metadata", None)
            if isinstance(metadata, dict):
                metadata["_rerank_score"] = float(score)
        return [doc for doc, _score in ranked]
    except Exception as exc:
        print(f"[deepgraph] 重排失败，保持召回顺序: {type(exc).__name__}: {exc}")
        return docs


def _doc_name(doc: Any) -> str:
    """片段来源文档名（只认 metadata，缺失即空串，不用首文档兜底）。"""
    metadata = getattr(doc, "metadata", None) or {}
    if not isinstance(metadata, dict):
        return ""
    for key in ("source", "file_name", "document_name"):
        value = metadata.get(key)
        if value:
            return os.path.basename(str(value).replace("\\", "/"))
    return ""


def _filter_documents(docs: List[Any], document_names: Optional[List[str]]) -> List[Any]:
    """白名单后置过滤：覆盖内核、旧 ensemble 与图谱三条来源，空列表 fail-closed。"""
    accepted = normalize_document_names(document_names)
    if accepted is None:
        return docs
    return [doc for doc in docs if _doc_name(doc) in accepted]


def _kernel_documents(active: Dict[str, Any], search_query: str, top_k: int,
                      document_names: Optional[List[str]] = None) -> Optional[List[Any]]:
    """统一内核检索路径；返回 None 表示该管道没有内核索引（走旧兼容路径）。"""
    index = active.get("index")
    if index is None:
        return None
    query_vector = None
    if getattr(index, "vectors", None) is not None:
        try:
            from .. import config as graph_config
            from ...kernel.embedding import EmbeddingSpec, get_embedder

            embedder = get_embedder(EmbeddingSpec.ollama(
                graph_config.EMBEDDINGS_MODEL, graph_config.OLLAMA_BASE_URL))
            query_vector = embedder.embed_query(search_query)
        except Exception as exc:
            print(f"[deepgraph] 查询向量化失败，降级为 BM25: {type(exc).__name__}: {exc}")
            query_vector = None
    try:
        from langchain_core.documents import Document
        from ...kernel.search import SearchConfig, search_index
    except Exception as exc:
        print(f"[deepgraph] 内核检索依赖不可用: {exc}")
        return None

    hits = search_index(
        index, search_query, query_vector=query_vector,
        document_names=document_names,
        config=SearchConfig(
            top_k=max(top_k * 4, 20),
            fusion_weights=(0.4, 0.6),
            retrieval_label="VECTOR",
            rerank=False,
        ),
    )
    documents = []
    for hit in hits:
        metadata = dict(hit.chunk.metadata or {})
        metadata.setdefault("source", hit.chunk.doc_name)
        metadata["_fused_score"] = hit.score
        documents.append(Document(page_content=hit.chunk.text, metadata=metadata))
    return documents


def retrieve_documents(
    query: str,
    ollama_api_url: str = "",
    model: str = "",
    chat_history: str = "",
    flags: Optional[Dict[str, Any]] = None,
    pipeline: Optional[Dict[str, Any]] = None,
    document_names: Optional[List[str]] = None,
) -> List[Any]:
    state = _state(flags)
    active = pipeline if pipeline is not None else state.get("retrieval_pipeline")
    if not isinstance(active, dict):
        return []
    try:
        top_k = max(1, min(int(state.get("max_contexts", 3) or 3), 10))
    except Exception:
        top_k = 3

    search_query = query
    if state.get("enable_hyde") and ollama_api_url:
        search_query = _hyde(query, ollama_api_url, model)

    docs: List[Any] = []
    kernel_docs = _kernel_documents(active, search_query, top_k, document_names)
    if kernel_docs is not None:
        docs.extend(kernel_docs)
    else:
        # 兼容旧形态管道（仅含 LangChain ensemble）；新管道一律持有内核索引。
        ensemble = active.get("ensemble")
        if ensemble is not None:
            try:
                docs.extend(list(ensemble.invoke(search_query)))
            except Exception as exc:
                print(f"[deepgraph] 混合召回失败: {type(exc).__name__}: {exc}")

    if state.get("enable_graph_rag"):
        graph_docs = retrieve_from_graph(query, active.get("knowledge_graph"), top_k=top_k)
        docs.extend(graph_docs)

    docs = _filter_documents(_dedupe(docs), document_names)
    if state.get("enable_reranking") and active.get("reranker") is not None:
        docs = _rerank(query, docs, active.get("reranker"))
    return docs[: max(top_k, 3)]
