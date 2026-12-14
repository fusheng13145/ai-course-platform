"""
知识图谱存储后端（Neo4j 真实引擎 / 内存基线 双实现）
====================================================
为 `aicourse_ai.knowledge_graph.api` 的契约端点提供两种后端：

- Neo4j 后端：持久化真实图数据库（:Kp 节点 + [:RELATES] 关系），路径规划用
  Cypher shortestPath，多跳关系用变长路径；仅操作 :Kp 标签，不影响库内其他图数据。
- 内存后端：与历史「契约基线」行为一致（重启清空），用于 CI（未安装 neo4j 驱动）、
  契约测试隔离与 Neo4j 不可达时的降级。

后端选择（KG_BACKEND）：
  memory            强制内存
  neo4j             强制 Neo4j（连接失败直接报错）
  未设置/auto       尝试 Neo4j（需驱动可导入且 NEO4J_URI/KG_NEO4J_URI 可达），否则内存

环境变量：
  KG_BACKEND, NEO4J_URI（或 KG_NEO4J_URI）, NEO4J_USERNAME, NEO4J_PASSWORD
"""
from __future__ import annotations

import os
import threading
from collections import deque
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

_LOCK = threading.RLock()

try:
    from neo4j import GraphDatabase as _GraphDatabase
except Exception:  # CI 轻量环境无驱动
    _GraphDatabase = None


def _uri() -> str:
    return (os.getenv("KG_NEO4J_URI") or os.getenv("NEO4J_URI") or "").strip()


# 学习路径只认“先后顺序”关系；章节/归属/包含边永不参与。
_LEARNING_RELATION_TYPES = {"PREREQUISITE", "FOLLOW_UP"}
# 没有先修路径时，只允许 RELATED 作为参考路径，并在响应中明确标注。
_REFERENCE_RELATION_TYPES = {"RELATED"}

_RELATION_ALIASES = {
    "PREREQUISITE": "PREREQUISITE", "PREREQ": "PREREQUISITE", "PRE": "PREREQUISITE",
    "前置": "PREREQUISITE", "前置知识": "PREREQUISITE",
    "FOLLOW_UP": "FOLLOW_UP", "FOLLOWUP": "FOLLOW_UP", "SUCCESSOR": "FOLLOW_UP",
    "后续": "FOLLOW_UP", "后续知识": "FOLLOW_UP",
    "RELATED": "RELATED", "RELATION": "RELATED", "RELATED_TO": "RELATED", "相关": "RELATED",
}


def _relation_code(raw: Any) -> str:
    """把历史小写/中文/别名归一为路径判断使用的领域编码。"""
    text = str(raw or "").strip().upper().replace("-", "_").replace(" ", "_")
    return _RELATION_ALIASES.get(text, text)


def _bfs_path(adj: Dict[int, List[int]], source_id: int, target_id: int):
    """返回 (path, hops)；只求最短跳数，不做 max_hops 剪枝。"""
    if source_id == target_id:
        return [source_id], 0
    if source_id not in adj:
        return [], 0
    dist: Dict[int, int] = {source_id: 0}
    prev: Dict[int, Optional[int]] = {source_id: None}
    q = deque([source_id])
    while q:
        cur = q.popleft()
        for nxt in adj.get(cur, []):
            if nxt not in dist:
                dist[nxt] = dist[cur] + 1
                prev[nxt] = cur
                q.append(nxt)
    if target_id not in dist:
        return [], 0
    path: List[int] = []
    step: Optional[int] = target_id
    while step is not None:
        path.append(step)
        step = prev.get(step)
    path.reverse()
    return path, dist[target_id]


class MemoryStore:
    name = "memory"

    def __init__(self) -> None:
        self.nodes: Dict[int, Dict[str, Any]] = {}
        self.relations: List[Dict[str, Any]] = []
        self._node_seq = 1
        self._rel_seq = 1

    def reset(self) -> None:
        self.__init__()

    def create_node(self, course_id: int, name: str, content: str, type_: str,
                    node_id: Optional[int] = None) -> dict:
        with _LOCK:
            if node_id is None:
                node_id = self._node_seq
                self._node_seq = max(self._node_seq, node_id) + 1
            else:
                # 缺陷4：显式 id 命中已有节点即"覆盖"，须同步清理该节点的陈旧边，
                # 否则会遗留指向旧内容的悬空关系（delete_node 也是同样的清边语义）。
                if node_id in self.nodes:
                    self.relations = [r for r in self.relations
                                      if r["source_id"] != node_id
                                      and r["target_id"] != node_id]
                self._node_seq = max(self._node_seq, node_id + 1)
            node = {"id": node_id, "name": name, "type": type_,
                    "content": content, "course_id": course_id,
                    "created_at": _now()}
            self.nodes[node_id] = node
            return dict(node)

    def get_node(self, node_id: int) -> Optional[dict]:
        n = self.nodes.get(node_id)
        return dict(n) if n else None

    def delete_node(self, node_id: int) -> bool:
        with _LOCK:
            existed = self.nodes.pop(node_id, None) is not None
            self.relations = [r for r in self.relations
                              if r["source_id"] != node_id and r["target_id"] != node_id]
            return existed

    def create_relation(self, source_id: int, target_id: int, relation_type: str) -> dict:
        with _LOCK:
            rid = self._rel_seq
            self._rel_seq += 1
            rel = {"id": rid, "source_id": source_id, "target_id": target_id,
                   "relation_type": relation_type}
            self.relations.append(rel)
            return dict(rel)

    def delete_relation(self, relation_id: int) -> bool:
        with _LOCK:
            before = len(self.relations)
            self.relations = [r for r in self.relations if r["id"] != relation_id]
            return len(self.relations) < before

    def relations_of(self, node_id: int, depth: int) -> List[dict]:
        adj = {}
        for r in self.relations:
            adj.setdefault(r["source_id"], []).append(r)
        out: List[dict] = []
        seen = {node_id}
        frontier = [node_id]
        for d in range(1, max(1, depth) + 1):
            nxt: List[int] = []
            for cur in frontier:
                for r in adj.get(cur, []):
                    if r["target_id"] in seen:
                        continue
                    seen.add(r["target_id"])
                    out.append({"node": self.get_node(r["target_id"]) or {"id": r["target_id"]},
                                "relation_type": r["relation_type"], "depth": d})
                    nxt.append(r["target_id"])
            frontier = nxt
            if not frontier:
                break
        return out

    def course_nodes(self, course_id: int) -> List[dict]:
        return [dict(n) for n in self.nodes.values() if n.get("course_id") == course_id]

    def upsert_snapshot(self, course_id: int, nodes: List[dict],
                        relations: List[dict]) -> Dict[str, int]:
        """按课程全量快照幂等对齐：节点 MERGE、出边重建、清理快照外的陈旧节点。

        语义与 Neo4j 后端保持一致，保证同一份快照在两种后端下产生同样的图结构。
        """
        with _LOCK:
            ids = {int(n["id"]) for n in nodes}
            for n in nodes:
                nid = int(n["id"])
                prev = self.nodes.get(nid) or {}
                self.nodes[nid] = {
                    "id": nid,
                    "name": n.get("name") or "",
                    "type": n.get("type") or "CONCEPT",
                    "content": n.get("content") or "",
                    "course_id": int(n.get("course_id") or course_id),
                    "created_at": prev.get("created_at") or _now(),
                }
                self._node_seq = max(self._node_seq, nid + 1)
            stale = [nid for nid, n in self.nodes.items()
                     if n.get("course_id") == course_id and nid not in ids]
            for nid in stale:
                self.nodes.pop(nid, None)
            # 快照即真相：先移除本课程节点的出边，再按快照重建
            self.relations = [r for r in self.relations if r["source_id"] not in ids]
            created = 0
            for r in relations:
                sid, tid = int(r["source_id"]), int(r["target_id"])
                if sid not in self.nodes or tid not in self.nodes:
                    continue
                rid = int(r["id"])
                self._rel_seq = max(self._rel_seq, rid + 1)
                self.relations.append({"id": rid, "source_id": sid, "target_id": tid,
                                       "relation_type": r["relation_type"]})
                created += 1
            # 清理陈旧节点删除后遗留的悬空边
            self.relations = [r for r in self.relations
                              if r["source_id"] in self.nodes and r["target_id"] in self.nodes]
            return {"upserted_nodes": len(nodes), "upserted_relations": created,
                    "pruned_nodes": len(stale)}

    def edges_from(self, ids: set) -> List[dict]:
        return [dict(r) for r in self.relations if r["source_id"] in ids]

    def path_plan(self, source_id: int, target_id: int, max_hops: int) -> dict:
        """先修/后继有向最短路；无先修路径时退回 RELATED 参考路径。

        章节、归属、包含边即使跳数更少也不参与，避免“图上的最短路”被误当成
        “学习路径”。参考路径会在 note 中明确标注，不冒充先修顺序。
        """
        limit = max(1, min(int(max_hops or 2), 12))

        def build_adj(allowed: set, directed: bool) -> Dict[int, List[int]]:
            adj: Dict[int, List[int]] = {}
            for r in self.relations:
                code = _relation_code(r.get("relation_type"))
                if code not in allowed:
                    continue
                s, t = r["source_id"], r["target_id"]
                adj.setdefault(s, []).append(t)
                if not directed:
                    adj.setdefault(t, []).append(s)
            return adj

        def edges_for(path: List[int], allowed: set, directed: bool) -> List[dict]:
            edges: List[dict] = []
            for a, b in zip(path, path[1:]):
                for r in self.relations:
                    code = _relation_code(r.get("relation_type"))
                    if code not in allowed:
                        continue
                    forward = r["source_id"] == a and r["target_id"] == b
                    backward = not directed and r["source_id"] == b and r["target_id"] == a
                    if forward or backward:
                        edges.append({"source_id": a, "target_id": b,
                                      "relation_type": r["relation_type"]})
                        break
            return edges

        # 第一优先级：先修/后继有向路径。
        strict_path, strict_hops = _bfs_path(
            build_adj(_LEARNING_RELATION_TYPES, True), source_id, target_id)
        if strict_path:
            if strict_hops > limit:
                return {"path": [], "edges": [], "hops": 0, "relation_mode": "PREREQUISITE",
                        "note": f"先修路径需 {strict_hops} 跳，超过所设上限 {limit} 跳"}
            return {"path": strict_path,
                    "edges": edges_for(strict_path, _LEARNING_RELATION_TYPES, True),
                    "hops": strict_hops, "relation_mode": "PREREQUISITE",
                    "note": "按先修/后继关系规划（不经过章节/归属边）"}

        # 第二优先级：只允许 RELATED，且明确是参考路径。
        ref_path, ref_hops = _bfs_path(
            build_adj(_REFERENCE_RELATION_TYPES, False), source_id, target_id)
        if ref_path:
            if ref_hops > limit:
                return {"path": [], "edges": [], "hops": 0, "relation_mode": "RELATED",
                        "note": f"相关参考路径需 {ref_hops} 跳，超过所设上限 {limit} 跳"}
            return {"path": ref_path,
                    "edges": edges_for(ref_path, _REFERENCE_RELATION_TYPES, False),
                    "hops": ref_hops, "relation_mode": "RELATED",
                    "note": "未找到先修路径，已按相关关系给出参考路径；该路径不代表学习先后顺序"}

        return {"path": [], "edges": [], "hops": 0, "relation_mode": "NONE",
                "note": "先修/后继关系与相关关系中均未找到可达路径"}


class Neo4jStore:
    """真实图数据库后端。仅使用 :Kp 节点与 :RELATES 关系，与库内其他演示图隔离。"""
    name = "neo4j"

    def __init__(self, uri: str, username: str, password: str,
                 database: Optional[str] = None) -> None:
        if _GraphDatabase is None:
            raise RuntimeError("neo4j 驱动未安装：pip install neo4j")
        self._database = (database or os.getenv("NEO4J_DATABASE") or "neo4j").strip() or "neo4j"
        self._drv = _GraphDatabase.driver(uri, auth=(username, password))
        with self._session() as s:
            s.run("CREATE INDEX kp_id IF NOT EXISTS FOR (n:Kp) ON (n.id)")
            s.run("CREATE INDEX kp_course IF NOT EXISTS FOR (n:Kp) ON (n.course_id)")
        self._id_lock = threading.Lock()

    def _session(self):
        """统一带上项目库名；社区版只有默认库 neo4j。"""
        return self._drv.session(database=self._database)

    def reset(self) -> None:
        # 仅清理本服务自己的数据，不触碰库内其他图
        with self._session() as s:
            s.run("MATCH (n:Kp) DETACH DELETE n")

    def close(self) -> None:
        self._drv.close()

    @staticmethod
    def _row_to_node(rec) -> dict:
        return {"id": rec["id"], "name": rec["name"], "type": rec["type"],
                "content": rec.get("content", ""), "course_id": rec["course_id"],
                "created_at": rec.get("created_at", _now())}

    def create_node(self, course_id: int, name: str, content: str, type_: str,
                    node_id: Optional[int] = None) -> dict:
        with _LOCK, self._id_lock:
            with self._session() as s:
                if node_id is None:
                    node_id = s.run(
                        "MATCH (n:Kp) RETURN coalesce(max(n.id), 0) + 1 AS nid").single()["nid"]
                tx = s.begin_transaction()
                node = {"id": node_id, "name": name, "type": type_,
                        "content": content, "course_id": course_id, "created_at": _now()}
                # 缺陷4：显式 id 覆盖已有节点时，DETACH DELETE 会连同其陈旧边一并清除，
                # 再 CREATE 出干净节点，避免 MERGE+SET 遗留指向旧内容的悬空关系。
                # 对不存在的 id，DETACH DELETE 是无操作，新节点语义不受影响。
                tx.run("MATCH (n:Kp {id: $id}) DETACH DELETE n", id=node_id)
                tx.run("CREATE (n:Kp) SET n = $props", props=node)
                tx.commit()
                return dict(node)

    def get_node(self, node_id: int) -> Optional[dict]:
        with self._session() as s:
            rec = s.run("MATCH (n:Kp {id: $id}) RETURN n.id AS id, n.name AS name, n.type AS type,"
                        " n.content AS content, n.course_id AS course_id, n.created_at AS created_at",
                        id=node_id).single()
        return self._row_to_node(rec) if rec else None

    def delete_node(self, node_id: int) -> bool:
        with self._session() as s:
            res = s.run("MATCH (n:Kp {id: $id}) DETACH DELETE n RETURN count(n) AS c",
                        id=node_id).single()
        return (res["c"] if res else 0) > 0

    def create_relation(self, source_id: int, target_id: int, relation_type: str) -> dict:
        with _LOCK:
            with self._session() as s:
                rid = s.run("MATCH ()-[r:RELATES]->() RETURN coalesce(max(r.id), 0) + 1 AS rid").single()["rid"]
                s.run("""
                    MATCH (a:Kp {id: $s}), (b:Kp {id: $t})
                    MERGE (a)-[r:RELATES {relation_type: $rt}]->(b)
                    ON CREATE SET r.id = $rid
                """, s=source_id, t=target_id, rt=relation_type, rid=rid)
            return {"id": rid, "source_id": source_id, "target_id": target_id,
                    "relation_type": relation_type}

    def delete_relation(self, relation_id: int) -> bool:
        with self._session() as s:
            res = s.run("MATCH ()-[r:RELATES {id: $id}]->() DELETE r RETURN count(r) AS c",
                        id=relation_id).single()
        return (res["c"] if res else 0) > 0

    def relations_of(self, node_id: int, depth: int) -> List[dict]:
        d = max(1, min(int(depth or 1), 6))
        with self._session() as s:
            recs = s.run(f"""
                MATCH path = (a:Kp {{id: $id}})-[:RELATES*1..{d}]->(b:Kp)
                WITH b, relationships(path)[0].relation_type AS rt,
                     min(length(path)) AS depth
                RETURN b.id AS id, b.name AS name, b.type AS type,
                       b.content AS content, b.course_id AS course_id, rt, depth
                ORDER BY depth
            """, id=node_id)
            return [{"node": self._row_to_node(rec), "relation_type": rec["rt"],
                     "depth": rec["depth"]} for rec in recs]

    def course_nodes(self, course_id: int) -> List[dict]:
        with self._session() as s:
            recs = s.run("MATCH (n:Kp {course_id: $cid}) RETURN n.id AS id, n.name AS name,"
                         " n.type AS type, n.content AS content, n.course_id AS course_id,"
                         " n.created_at AS created_at ORDER BY n.id", cid=course_id)
            return [self._row_to_node(r) for r in recs]

    def upsert_snapshot(self, course_id: int, nodes: List[dict],
                        relations: List[dict]) -> Dict[str, int]:
        """按课程全量快照幂等对齐：节点 MERGE、出边重建、清理快照外的陈旧节点。

        只操作 :Kp / :RELATES，且所有写操作都以 course_id 为界，不触碰库内其他课程/其他图。
        """
        ids = [int(n["id"]) for n in nodes]
        payload = [{
            "id": int(n["id"]),
            "name": n.get("name") or "",
            "type": n.get("type") or "CONCEPT",
            "content": n.get("content") or "",
            "course_id": int(n.get("course_id") or course_id),
        } for n in nodes]
        with _LOCK, self._id_lock, self._session() as s:
            tx = s.begin_transaction()
            tx.run("""
                UNWIND $nodes AS n
                MERGE (k:Kp {id: n.id})
                ON CREATE SET k.created_at = $now
                SET k.name = n.name, k.type = n.type,
                    k.content = n.content, k.course_id = n.course_id
            """, nodes=payload, now=_now())
            # 快照即真相：本课程节点的出边整体重建
            tx.run("MATCH (a:Kp)-[r:RELATES]->() WHERE a.course_id = $cid DELETE r",
                   cid=course_id)
            stale = [rec["id"] for rec in tx.run(
                "MATCH (k:Kp {course_id: $cid}) WHERE NOT k.id IN $ids RETURN k.id AS id",
                cid=course_id, ids=ids)]
            if stale:
                tx.run("MATCH (k:Kp) WHERE k.id IN $ids DETACH DELETE k", ids=stale)
            created = tx.run("""
                UNWIND $relations AS rel
                MATCH (a:Kp {id: rel.source_id}), (b:Kp {id: rel.target_id})
                MERGE (a)-[r:RELATES {relation_type: rel.relation_type}]->(b)
                SET r.id = rel.id
                RETURN count(*) AS c
            """, relations=[{
                "id": int(r["id"]),
                "source_id": int(r["source_id"]),
                "target_id": int(r["target_id"]),
                "relation_type": r["relation_type"],
            } for r in relations]).single()["c"]
            tx.commit()
        return {"upserted_nodes": len(payload), "upserted_relations": int(created or 0),
                "pruned_nodes": len(stale)}

    def edges_from(self, ids: set) -> List[dict]:
        """课程节点出发的边（与基线语义一致：source_id ∈ 课程节点集合）。"""
        if not ids:
            return []
        with self._session() as s:
            recs = s.run("""
                MATCH (a:Kp)-[r:RELATES]->(b:Kp)
                WHERE a.id IN $ids
                RETURN r.id AS id, a.id AS source_id, b.id AS target_id,
                       r.relation_type AS relation_type
                ORDER BY id
            """, ids=list(ids))
            return [dict(rec) for rec in recs]

    def path_plan(self, source_id: int, target_id: int, max_hops: int) -> dict:
        limit = max(1, min(int(max_hops or 2), 12))
        if source_id == target_id:
            return {"path": [source_id], "edges": [], "hops": 0,
                    "relation_mode": "PREREQUISITE", "note": "起点与终点相同，无需规划"}

        strict = self._query_path(source_id, target_id, limit, ["PREREQUISITE", "FOLLOW_UP"])
        if strict:
            return {"path": strict["ids"], "edges": strict["edges"], "hops": strict["hops"],
                    "relation_mode": "PREREQUISITE",
                    "note": "按先修/后继关系规划（不经过章节/归属边）"}

        ref = self._query_path(source_id, target_id, limit, sorted(_REFERENCE_RELATION_TYPES))
        if ref:
            return {"path": ref["ids"], "edges": ref["edges"], "hops": ref["hops"],
                    "relation_mode": "RELATED",
                    "note": "未找到先修路径，已按相关关系给出参考路径；该路径不代表学习先后顺序"}

        return {"path": [], "edges": [], "hops": 0, "relation_mode": "NONE",
                "note": "先修/后继关系与相关关系中均未找到可达路径"}

    def _query_path(self, source_id: int, target_id: int, limit: int,
                    relation_types: List[str]) -> Optional[dict]:
        """在 :Kp 子图内找一条只含指定关系类型的最短路径。

        使用路径枚举 + ORDER BY length(p) 而不是 shortestPath：shortestPath 先选最短路，
        再被 WHERE 过滤时可能把“唯一合法的先修路径”漏掉。
        """
        with self._session() as s:
            rec = s.run(f"""
                MATCH p=(a:Kp {{id: $s}})-[:RELATES*1..{limit}]-(b:Kp {{id: $t}})
                WHERE all(r IN relationships(p) WHERE toUpper(r.relation_type) IN $types)
                RETURN [n IN nodes(p) | n.id] AS ids,
                       [r IN relationships(p) | {{
                           source_id: startNode(r).id,
                           target_id: endNode(r).id,
                           relation_type: r.relation_type}}] AS edges
                ORDER BY length(p) ASC
                LIMIT 1
            """, s=source_id, t=target_id, types=relation_types).single()
        if not rec or not rec.get("ids"):
            return None
        ids = list(rec["ids"])
        return {"ids": ids, "edges": list(rec.get("edges") or []),
                "hops": max(len(ids) - 1, 0)}


def _now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


_store: Optional[Any] = None
_store_lock = threading.Lock()


def get_store():
    global _store
    with _store_lock:
        if _store is not None:
            return _store
        backend = (os.getenv("KG_BACKEND") or "auto").strip().lower()
        if backend == "memory":
            _store = MemoryStore()
        elif backend == "neo4j":
            _store = Neo4jStore(_uri(), os.getenv("NEO4J_USERNAME", "neo4j"),
                                os.getenv("NEO4J_PASSWORD", ""))
        else:  # auto：能连则连，不能连退回内存（保证任何环境可启动）
            _store = MemoryStore()
            if _GraphDatabase is not None and _uri():
                try:
                    _store = Neo4jStore(_uri(), os.getenv("NEO4J_USERNAME", "neo4j"),
                                        os.getenv("NEO4J_PASSWORD", ""))
                except Exception:
                    _store = MemoryStore()
        return _store


def backend_name() -> str:
    return get_store().name


def reset_store() -> None:
    """清空当前后端中本服务的数据（测试隔离用；CI/测试请配 KG_BACKEND=memory）。"""
    with _store_lock:
        get_store().reset()
