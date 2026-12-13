"""知识图谱 HTTP 路由（``APIRouter``）。

路径、方法、状态码、响应字段与旧 ``python-services/kg_service/kg_service.py`` 完全一致。
本模块只定义路由，不在 import 时创建 FastAPI 应用；应用装配见 ``app.py``。
"""
from __future__ import annotations

import os
from typing import Any, Dict

from fastapi import APIRouter, HTTPException, Query

from . import repository as kg_store
from .schemas import (
    IngestIn,
    NodeIn,
    PathPlanIn,
    RelationIn,
    SubGraphIn,
)

router = APIRouter()


@router.get("/api/v1/graph/health")
def health() -> Dict[str, Any]:
    return {"status": "ok", "backend": kg_store.backend_name(),
            "namespace": os.getenv("PROJECT_NAMESPACE", "aicourse-platform")}


@router.get("/api/v1/graph/course/{course_id}")
def course_graph(course_id: int) -> Dict[str, Any]:
    store = kg_store.get_store()
    ns = store.course_nodes(course_id)
    ids = {n["id"] for n in ns}
    es = store.edges_from(ids)
    return {"nodes": ns, "edges": es}


@router.get("/api/v1/graph/nodes/{node_id}")
def get_node(node_id: int) -> Dict[str, Any]:
    node = kg_store.get_store().get_node(node_id)
    if node is None:
        raise HTTPException(status_code=404, detail="node not found")
    return node


@router.get("/api/v1/graph/nodes/{node_id}/relations")
def node_relations(node_id: int, depth: int = Query(1, ge=1, le=5)) -> Dict[str, Any]:
    store = kg_store.get_store()
    return {"node": store.get_node(node_id) or {"id": node_id},
            "relations": store.relations_of(node_id, depth)}


@router.post("/api/v1/graph/nodes")
def create_node(body: NodeIn) -> Dict[str, Any]:
    return kg_store.get_store().create_node(
        body.course_id, body.name, body.content, body.type, body.id)


@router.post("/api/v1/graph/relations")
def create_relation(body: RelationIn) -> Dict[str, Any]:
    return kg_store.get_store().create_relation(
        body.source_id, body.target_id, body.relation_type)


@router.post("/api/v1/graph/path/plan")
def path_plan(body: PathPlanIn) -> Dict[str, Any]:
    """最短跳数路径规划（无向，受 max_hops 限制）。

    返回结构与 §11.3 一致：{"path":[...], "edges":[...], "hops":n}。
    找不到路径时返回空 path，Java 端据此回退消费侧本地 BFS。
    """
    return kg_store.get_store().path_plan(body.source_id, body.target_id, body.max_hops)


@router.post("/api/v1/graph/ingest")
def ingest(body: IngestIn) -> Dict[str, Any]:
    """图谱摄取：按 Java 侧推送的课程全量快照幂等写入图引擎。

    快照以 MySQL 为唯一事实来源：节点按 id MERGE（补齐缺失、更新属性），
    本课程出边按快照重建，快照外的陈旧节点连同其边一并清理。
    只触碰 `course_id` 指定的课程，不影响库内其他课程/其他图。
    """
    store = kg_store.get_store()
    if not body.nodes and not body.relations:
        # 旧契约调用（仅 course_id）：只回读，不写入
        return {"status": "ok", "course_id": body.course_id,
                "synced_nodes": len(store.course_nodes(body.course_id)),
                "upserted_nodes": 0, "upserted_relations": 0, "pruned_nodes": 0}
    stats = store.upsert_snapshot(
        body.course_id,
        [n.model_dump() for n in body.nodes],
        [r.model_dump() for r in body.relations],
    )
    return {"status": "ok", "course_id": body.course_id,
            "synced_nodes": len(store.course_nodes(body.course_id)), **stats}


@router.post("/api/v1/graph/subgraph")
def subgraph(body: SubGraphIn) -> Dict[str, Any]:
    store = kg_store.get_store()
    ns = store.course_nodes(body.course_id)
    ids = {n["id"] for n in ns}
    es = store.edges_from(ids)
    return {
        "status": "ok",
        "course_id": body.course_id,
        "max_hops": body.max_hops,
        "nodes": ns,
        "edges": es,
    }


@router.delete("/api/v1/graph/nodes/{node_id}")
def delete_node(node_id: int) -> Dict[str, bool]:
    kg_store.get_store().delete_node(node_id)
    return {"success": True}


@router.delete("/api/v1/graph/relations/{relation_id}")
def delete_relation(relation_id: int) -> Dict[str, bool]:
    kg_store.get_store().delete_relation(relation_id)
    return {"success": True}
