"""文档图谱实体/关系 → 课程知识图谱（EngineHub KG）的增量桥接。"""
from __future__ import annotations

import os
from typing import Optional

import requests

_KG_BASE_URL = (os.getenv("KG_BASE_URL") or "http://localhost:8600").rstrip("/")


def kg_sync_enabled() -> bool:
    """调用时读取（可测试性）：DG_KG_SYNC=0 可整体关闭桥接。"""
    return os.getenv("DG_KG_SYNC", "1") != "0"


def _kg_course_state(course_id: int) -> tuple:
    """读取课程图谱现状：返回 (name->id 映射, 已存在三元组集合, 是否可达)。

    空图（新课程）是**可达且正常**的状态，必须与读取失败区分：阶段 5 真实链路
    首次入库时课程图谱尚无任何节点，旧实现把空状态误判成 kg_unreachable，
    导致桥接永远不建首个节点。失败时第三项为 False，调用方据此整体跳过。
    """
    try:
        resp = requests.get(f"{_KG_BASE_URL}/api/v1/graph/course/{course_id}", timeout=10)
        resp.raise_for_status()
        body = resp.json()
        name2id = {n["name"]: n["id"] for n in body.get("nodes", []) if n.get("name")}
        existing = {
            (e["source_id"], e["target_id"], e["relation_type"])
            for e in body.get("edges", [])
            if e.get("source_id") is not None and e.get("target_id") is not None
        }
        return name2id, existing, True
    except Exception as exc:
        print(f"[deepgraph] 读取 kg_service 课程图谱失败（桥接跳过）: {exc}")
        return {}, set(), False


def _kg_ensure_node(course_id: int, name: str, name2id: dict, content: str = "",
                    type_: str = "CONCEPT") -> Optional[int]:
    """按名幂等创建节点，返回节点 id；创建失败返回 None。"""
    if name in name2id:
        return name2id[name]
    try:
        resp = requests.post(
            f"{_KG_BASE_URL}/api/v1/graph/nodes",
            json={"course_id": course_id, "name": name[:120],
                  "content": (content or "")[:500], "type": type_},
            timeout=10,
        )
        resp.raise_for_status()
        node_id = resp.json().get("id")
        if node_id is not None:
            name2id[name] = node_id
        return node_id
    except Exception as exc:
        print(f"[deepgraph] kg_service 建节点失败（name={name[:40]}）: {exc}")
        return None


def _kg_add_relation(course_id: int, source_id: int, target_id: int,
                     relation_type: str, existing: set) -> bool:
    """追加关系（kg_service 按 (源,目标,类型) MERGE 幂等；此处再做一层本地判重）。"""
    triple = (source_id, target_id, relation_type)
    if triple in existing:
        return False
    try:
        resp = requests.post(
            f"{_KG_BASE_URL}/api/v1/graph/relations",
            json={"source_id": source_id, "target_id": target_id,
                  "relation_type": relation_type[:60]},
            timeout=10,
        )
        resp.raise_for_status()
        existing.add(triple)
        return True
    except Exception as exc:
        print(f"[deepgraph] kg_service 建关系失败（{source_id}->{target_id}:{relation_type}）: {exc}")
        return False


def _edge_evidence(data: dict) -> str:
    """取关系溯源文本的首段（source_chunks 溯源结构），无则空。"""
    chunks = (data or {}).get("source_chunks") or []
    for item in chunks:
        text = (item or {}).get("text") or ""
        if text.strip():
            return text.strip()
    return ""


def sync_chapter_graph_to_course_kg(course_id: int, kg, source_doc: str) -> dict:
    """把章节/全局图谱的实体关系并入课程知识图谱（EngineHub KG 能力）。

    kg 为 NetworkX 图（build_chapter_knowledge_graph 产物，边带 label
    与 source_chunks 溯源）。返回 {added_nodes, added_relations, skipped} 供契约断言。
    """
    if not kg_sync_enabled() or course_id is None or kg is None or kg.number_of_edges() == 0:
        return {"added_nodes": 0, "added_relations": 0, "skipped": "disabled_or_empty"}
    name2id, existing, reachable = _kg_course_state(course_id)
    if not reachable:
        # 课程图谱读取失败时不再盲目建点，避免半同步
        return {"added_nodes": 0, "added_relations": 0, "skipped": "kg_unreachable"}
    known_before = set(name2id.keys())
    added_relations = 0
    for u, v, data in kg.edges(data=True):
        relation = (data or {}).get("label") or "相关"
        evidence = _edge_evidence(data)
        sid = _kg_ensure_node(course_id, str(u), name2id, content=evidence)
        tid = _kg_ensure_node(course_id, str(v), name2id, content=evidence)
        if sid is None or tid is None or sid == tid:
            continue
        if _kg_add_relation(course_id, sid, tid, str(relation), existing):
            added_relations += 1
    added_nodes = len(set(name2id.keys()) - known_before)
    return {"added_nodes": added_nodes, "added_relations": added_relations,
            "source_doc": source_doc}


def sync_hierarchical_tree_to_course_kg(course_id: int, tree: dict, source_doc: str) -> dict:
    """把层次大纲树（章→节，build_hierarchical_graph 产物）并入课程图谱。

    树边统一以 relation_type=「包含章节」落库，节点 type=CHAPTER，供平台知识图谱
    页呈现教材的章级骨架（与前端「层次知识图谱」视图使用同一数据来源）。
    """
    if not kg_sync_enabled() or course_id is None or not tree:
        return {"added_nodes": 0, "added_relations": 0, "skipped": "disabled_or_empty"}
    name2id, existing, reachable = _kg_course_state(course_id)
    if not reachable:
        return {"added_nodes": 0, "added_relations": 0, "skipped": "kg_unreachable"}

    known_before = set(name2id.keys())
    added_relations = 0

    def walk(node: dict, parent_id: Optional[int]) -> None:
        nonlocal added_relations
        name = (node or {}).get("name")
        if not name:
            return
        node_id = _kg_ensure_node(course_id, str(name), name2id, type_="CHAPTER")
        if node_id is None:
            return
        if parent_id is not None and parent_id != node_id:
            if _kg_add_relation(course_id, node_id, parent_id, "包含章节", existing):
                added_relations += 1
        for child in (node or {}).get("children") or []:
            walk(child, node_id)

    walk(tree, None)
    return {"added_nodes": len(set(name2id.keys()) - known_before),
            "added_relations": added_relations, "source_doc": source_doc}
