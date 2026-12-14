"""GraphRAG 增强：从知识图谱取与问题相关的节点与 1 跳关系。

图不可达 / 无命中 / 开关关闭时返回空列表且不抛异常；检索与生成按原路径继续。
"""
from __future__ import annotations

import logging
import os
import re

from . import llm as backend

logger = logging.getLogger(__name__)


def graph_enabled() -> bool:
    """主路径图谱开关：缺省开启；显式 false/0/no/off 才关闭（与启动器同口径）。"""
    flag = os.getenv("RAG_GRAPH_ENABLED", "true").strip().lower()
    return flag not in ("false", "0", "no", "off")


def graph_sources(course_id: int, question: str, limit: int = 5) -> list:
    """从 KG 取该课程的图证据，返回与检索结果同形的字典列表。

    - 图不可达／超时／无命中：返回空列表且**不抛异常**。
    - 只在问题与节点名／内容有实际命中时才取，避免把整门课的知识点硬塞进上下文。
    - 每个命中节点带出 1 跳关系，构成多跳（节点→关系→邻居）证据，snippet 里显式写出边。
    """
    if not graph_enabled():
        return []
    import httpx

    base = os.getenv("KG_BASE_URL", "http://localhost:8600").strip().rstrip("/")
    try:
        resp = httpx.get(f"{base}/api/v1/graph/course/{course_id}", timeout=2.0,
                         trust_env=backend.trust_env_for(base))
        resp.raise_for_status()
        nodes = resp.json().get("nodes") or []
        edges = resp.json().get("edges") or []
    except Exception as exc:
        logger.warning("知识图谱不可用，按纯检索继续：%s: %s", type(exc).__name__, exc)
        return []
    if not nodes:
        return []

    tokens = _keywords(question)
    if not tokens:
        return []
    name_by_id = {n.get("id"): n.get("name") or "" for n in nodes}
    scored = []
    for node in nodes:
        haystack = f"{node.get('name') or ''} {node.get('content') or ''}".lower()
        hits = sum(1 for t in tokens if t in haystack)
        if hits:
            scored.append((hits, node))
    scored.sort(key=lambda x: (-x[0], str(x[1].get("name") or "")))

    selected = [n for _, n in scored[:limit]]
    selected_ids = {n.get("id") for n in selected}
    out = []
    for node in selected:
        relations = []
        for edge in edges:
            if edge.get("source_id") == node.get("id") and edge.get("target_id") in name_by_id:
                target = edge.get("target_id")
                relations.append(f"{node.get('name')} -[{edge.get('relation_type')}]-> {name_by_id.get(target)}")
                if target in selected_ids:
                    # 1 跳邻居也命中时补一句反向说明，保证 snippet 自身可读
                    relations.append(f"{name_by_id.get(target)} ← {node.get('name')}")
            elif edge.get("target_id") == node.get("id") and edge.get("source_id") in name_by_id:
                relations.append(f"{name_by_id.get(edge.get('source_id'))} -[{edge.get('relation_type')}]-> {node.get('name')}")
        snippet = (node.get("content") or "").strip()
        if relations:
            snippet = (snippet + "；" if snippet else "") + "图谱关系：" + "；".join(dict.fromkeys(relations))
        if not snippet:
            continue
        out.append({
            "document_id": None,
            "document_name": f"知识图谱：{node.get('name') or ''}",
            "relevance_score": None,
            "snippet": snippet[:500],
        })
    return out


def _keywords(text: str) -> set:
    """极简关键词提取：ASCII 词 + 中文二元组；不引入分词依赖。"""
    lower = (text or "").lower()
    tokens = {w for w in re.findall(r"[a-z0-9_]+", lower) if len(w) >= 2}
    cjk = re.sub(r"[^\u4e00-\u9fff]", "", lower)
    tokens.update(cjk[i:i + 2] for i in range(max(0, len(cjk) - 1)))
    return tokens
