"""
知识图谱微服务（端口 8001）
================================================
对应 Java 端 `com.aicourse.integration` 下游契约（权威单一事实来源见 docs/项目手册.md 第八部分）。
Java 端 `knowledge-graph.enabled=true` 时经 `HttpKnowledgeGraphProvider` 调用本服务的
`/api/v1/graph/*` 契约（path/plan、ingest、subgraph），端点路径与响应字段不得破坏
`test_kg_contract.py` 护栏。

存储后端见 `kg_store.py`：
- Neo4j 真实引擎（:Kp 节点 + [:RELATES] 关系，Cypher shortestPath 多跳路径规划），
  通过 KG_BACKEND=neo4j 或 auto 模式（配置 NEO4J_URI 且可连通时自动启用）开启；
- 内存基线（CI / Neo4j 不可达时），重启清空，行为与历史契约基线一致。

启动（Neo4j 模式示例）：
    pip install -r requirements.txt
    KG_BACKEND=neo4j NEO4J_URI=bolt://localhost:7687 uvicorn kg_service:app --host 0.0.0.0 --port 8001
"""

import os
from typing import Any, Dict, List, Optional

from fastapi import FastAPI, HTTPException, Query, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

try:
    import kg_store
except ImportError:  # 以 python-services 为工作目录、按子包方式启动时
    from . import kg_store

app = FastAPI(title="AI Course Knowledge Graph Service", version="1.1.0")

# ---------------- 服务间内部认证（可选，2026-11-07 验收整改批） ----------------
# INTERNAL_API_KEY 非空时，所有业务端点要求请求头 X-Internal-Key 与之一致，否则 401；
# 为空（默认）时不校验——本机裸跑与既有 CI 契约测试保持直连。
# 豁免路径：*/health（容器/compose 健康探针与编排器不携带业务密钥）。
INTERNAL_KEY_HEADER = "X-Internal-Key"


@app.middleware("http")
async def _internal_auth_guard(request: Request, call_next):
    expected = (os.getenv("INTERNAL_API_KEY") or "").strip()
    if expected and not request.url.path.endswith("/health"):
        if request.headers.get(INTERNAL_KEY_HEADER) != expected:
            return JSONResponse(
                status_code=401,
                content={"code": 401, "message": "缺少或错误的 X-Internal-Key（服务间内部认证）"},
            )
    return await call_next(request)


# ---------------- 全局兜底：未捕获异常按 503 降级契约返回（2026-11-19） ----------------
# 与 rag/ft 服务对齐（rag_service.py 同款语义）：任何未捕获异常返回 code=503/mode=UNAVAILABLE，
# Java 端 HttpKnowledgeGraphProvider 按 isUnavailable 契约对 503 不重试、直接回退本地 BFS；
# 裸 500 则会触发 Java 侧满额重试等待。HTTPException（404）与 422 校验错误由 FastAPI 自身处理，
# 不进本兜底。
@app.exception_handler(Exception)
async def _unhandled_exception_handler(request: Request, exc: Exception):
    return JSONResponse(
        status_code=503,
        content={"code": 503, "mode": "UNAVAILABLE",
                 "message": "知识图谱服务内部错误，已按降级契约返回"},
    )


# ---------------- 请求体模型 ----------------
class NodeIn(BaseModel):
    course_id: int = Field(ge=1)
    name: str = Field(min_length=1, max_length=255)
    content: str = ""
    type: str = "CONCEPT"
    # 可选显式 ID：用于与 Java 侧 MySQL 知识点 ID 对齐的图同步；缺省时服务端自增
    id: Optional[int] = Field(default=None, ge=1)


class RelationIn(BaseModel):
    source_id: int = Field(ge=1)
    target_id: int = Field(ge=1)
    relation_type: str = Field(min_length=1, max_length=255)


class PathPlanIn(BaseModel):
    source_id: int = Field(ge=1)
    target_id: int = Field(ge=1)
    # 上限 12：与前端「最大跳数」输入上限(8)对齐并留余量——课程图谱的学习链
    # 普遍可达 9~10 跳（如「计算机网络的定义与组成」→「TCP拥塞控制」），
    # 旧上限 5 会让超过 5 跳的点对一律查空，Java 端被迫降级为本地 BFS（mode=LOCAL）。
    max_hops: int = Field(2, ge=1, le=12)


class IngestNodeIn(BaseModel):
    """快照节点：id 与 Java 侧 MySQL 知识点主键一致，入库按 id MERGE。"""
    id: int = Field(ge=1)
    course_id: Optional[int] = Field(default=None, ge=1)
    name: str = Field(min_length=1, max_length=255)
    content: str = ""
    type: str = "CONCEPT"


class IngestRelationIn(BaseModel):
    """快照关系：id 与 Java 侧 MySQL 知识点关系主键一致。"""
    id: int = Field(ge=1)
    source_id: int = Field(ge=1)
    target_id: int = Field(ge=1)
    relation_type: str = Field(min_length=1, max_length=255)


class IngestIn(BaseModel):
    course_id: int = Field(ge=1)
    # 兼容旧调用：不带 nodes/relations 时退化为只回读已同步数量，不写入
    nodes: List[IngestNodeIn] = Field(default_factory=list)
    relations: List[IngestRelationIn] = Field(default_factory=list)


class SubGraphIn(BaseModel):
    course_id: int = Field(ge=1)
    # 与 PathPlanIn 同口径放宽至 12（见其注释）
    max_hops: int = Field(2, ge=1, le=12)


# ---------------- 端点 ----------------
@app.get("/api/v1/graph/health")
def health() -> Dict[str, Any]:
    return {"status": "ok", "backend": kg_store.backend_name(),
            "namespace": os.getenv("PROJECT_NAMESPACE", "aicourse-platform")}


@app.get("/api/v1/graph/course/{course_id}")
def course_graph(course_id: int) -> Dict[str, Any]:
    store = kg_store.get_store()
    ns = store.course_nodes(course_id)
    ids = {n["id"] for n in ns}
    es = store.edges_from(ids)
    return {"nodes": ns, "edges": es}


@app.get("/api/v1/graph/nodes/{node_id}")
def get_node(node_id: int) -> Dict[str, Any]:
    node = kg_store.get_store().get_node(node_id)
    if node is None:
        raise HTTPException(status_code=404, detail="node not found")
    return node


@app.get("/api/v1/graph/nodes/{node_id}/relations")
def node_relations(node_id: int, depth: int = Query(1, ge=1, le=5)) -> Dict[str, Any]:
    store = kg_store.get_store()
    return {"node": store.get_node(node_id) or {"id": node_id},
            "relations": store.relations_of(node_id, depth)}


@app.post("/api/v1/graph/nodes")
def create_node(body: NodeIn) -> Dict[str, Any]:
    return kg_store.get_store().create_node(
        body.course_id, body.name, body.content, body.type, body.id)


@app.post("/api/v1/graph/relations")
def create_relation(body: RelationIn) -> Dict[str, Any]:
    return kg_store.get_store().create_relation(
        body.source_id, body.target_id, body.relation_type)


@app.post("/api/v1/graph/path/plan")
def path_plan(body: PathPlanIn) -> Dict[str, Any]:
    """最短跳数路径规划（无向，受 max_hops 限制）。

    返回结构与 §11.3 一致：{"path":[...], "edges":[...], "hops":n}。
    找不到路径时返回空 path，Java 端据此回退消费侧本地 BFS。
    """
    return kg_store.get_store().path_plan(body.source_id, body.target_id, body.max_hops)


@app.post("/api/v1/graph/ingest")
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


@app.post("/api/v1/graph/subgraph")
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


@app.delete("/api/v1/graph/nodes/{node_id}")
def delete_node(node_id: int) -> Dict[str, bool]:
    kg_store.get_store().delete_node(node_id)
    return {"success": True}


@app.delete("/api/v1/graph/relations/{relation_id}")
def delete_relation(relation_id: int) -> Dict[str, bool]:
    kg_store.get_store().delete_relation(relation_id)
    return {"success": True}


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host="0.0.0.0", port=8001)
