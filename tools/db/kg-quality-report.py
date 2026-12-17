#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""知识图谱质量报告与导入前门禁（包级离线 + Neo4j 运行态对照）。

为什么需要它
------------
图谱“能导入”不等于“能教学”。孤立节点、悬空边、重复边、先修环、未挂章节的
知识点，单看数量都正常，铺到多课程后才会以“路径推荐错误、诊断失真、召回为空”
的形式暴露。本脚本把这些问题变成可复跑的结构化报告，作为 SC-01 的门禁与
K-02 图谱验收的证据。

检查口径
--------
- 输入是 ``tools/evaluation/source/computer-network-4178/`` 的四个文件：
  ``knowledge-points.json`` / ``relations.json`` / ``chapter-points.json`` /
  ``chapters.json``（其他课程用 ``--package`` 显式传入）；4178 生产快照是当前权威数据包。
- **P0 结构缺陷**：ID 非法/重复、端点缺失、自环、同三元组重复、先修环、空名称。
  任一项 >0 即判门禁失败（导入会丢边、覆盖节点或形成循环依赖）。
- **P1 教学可用性债**：叶子知识点未挂章节、``BELONGS_TO`` 指向非章节/模块、
  语义图孤立点、父节点缺失、章节映射悬空、课程 ID 混入、关系缺说明。
- **P2 清理线索**：跨类型重名、近似重名、章节级先修、未知节点类型、缺描述/强度。
- 报告只证明“包级结构与挂接状态”，**不证明教学语义正确**；关系方向、命名与
  先修合理性仍需教师抽检。

用法
----
    python tools/db/kg-quality-report.py
    python tools/db/kg-quality-report.py --package tools/course/fixtures/knowledge-graph/data-structures-4343
    python tools/db/kg-quality-report.py --neo4j            # 加运行态对照
    python tools/db/kg-quality-report.py --strict           # P1 也判失败

输出：``data/kg-audit/computer-network-<courseId>/quality-report.{md,json}``。
退出码：0 通过；1 门禁失败；2 输入错误。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import unicodedata
from collections import Counter, defaultdict
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Set, Tuple

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_PACKAGE = ROOT / "tools" / "evaluation" / "source" / "computer-network-4178"
DEFAULT_OUT_ROOT = ROOT / "data" / "kg-audit"

REQUIRED_FILES = (
    "knowledge-points.json",
    "relations.json",
    "chapter-points.json",
    "chapters.json",
)
NODE_TYPES = {"CHAPTER", "MODULE", "CONCEPT", "PRINCIPLE", "SKILL"}
LEAF_TYPES = {"CONCEPT", "PRINCIPLE", "SKILL"}
CHAPTER_LINK_TYPES = {"BELONGS_TO", "CONTAINS_CHAPTER"}
SEMANTIC_TYPES = {"PREREQUISITE", "RELATED", "CONTAINS"}
SEVERITIES = ("P0", "P1", "P2")


def _read_json(path: Path) -> Any:
    with path.open("r", encoding="utf-8") as f:
        return json.load(f)


def _as_int(value: Any) -> Optional[int]:
    if value is None or value == "":
        return None
    try:
        return int(value)
    except (TypeError, ValueError):
        return None


def _text(value: Any) -> str:
    return str(value or "").strip()


def _norm_name(name: str) -> str:
    """近似重名归一：全半角、大小写、空白与常见分隔符都不参与比较。"""
    s = unicodedata.normalize("NFKC", name or "").strip().casefold()
    return re.sub(r"[\s\-_/·:：,，。.()（）\[\]【】]+", "", s)


def _sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def _node_type(item: Dict[str, Any]) -> str:
    return _text(item.get("pointType") or item.get("point_type") or item.get("type")).upper()


def _rel_type(item: Dict[str, Any]) -> str:
    return _text(item.get("relationType") or item.get("relation_type") or item.get("type")).upper()


def _parent_id(item: Dict[str, Any]) -> Optional[int]:
    if "parentId" in item:
        return _as_int(item.get("parentId"))
    return _as_int(item.get("parent_id"))


def load_package(package_dir: Path) -> Dict[str, Any]:
    """读取并归一化数据包；字段缺失时保留 None，由检查项报告，不在这里吞掉。"""
    package_dir = package_dir.resolve()
    missing = [name for name in REQUIRED_FILES if not (package_dir / name).is_file()]
    if missing:
        raise FileNotFoundError(f"数据包缺少文件：{', '.join(missing)}（目录 {package_dir}）")

    raw_nodes = _read_json(package_dir / "knowledge-points.json")
    raw_relations = _read_json(package_dir / "relations.json")
    raw_chapter_points = _read_json(package_dir / "chapter-points.json")
    raw_chapters = _read_json(package_dir / "chapters.json")
    raw_course = _read_json(package_dir / "course.json") if (package_dir / "course.json").is_file() else {}

    if not isinstance(raw_nodes, list) or not isinstance(raw_relations, list):
        raise ValueError("knowledge-points.json / relations.json 必须是数组")
    if not isinstance(raw_chapter_points, list) or not isinstance(raw_chapters, list):
        raise ValueError("chapter-points.json / chapters.json 必须是数组")

    nodes = []
    for index, item in enumerate(raw_nodes):
        if not isinstance(item, dict):
            raise ValueError(f"knowledge-points.json 第 {index + 1} 项不是对象")
        nodes.append({
            "id": _as_int(item.get("id")),
            "name": _text(item.get("name")),
            "type": _node_type(item),
            "parent_id": _parent_id(item),
            "course_id": _as_int(item.get("courseId") if "courseId" in item else item.get("course_id")),
            "description": _text(item.get("description")),
            "raw_index": index,
        })

    relations = []
    for index, item in enumerate(raw_relations):
        if not isinstance(item, dict):
            raise ValueError(f"relations.json 第 {index + 1} 项不是对象")
        strength = item.get("strength")
        try:
            strength = float(strength) if strength is not None and strength != "" else None
        except (TypeError, ValueError):
            strength = None
        relations.append({
            "id": _as_int(item.get("id")),
            "source_id": _as_int(item.get("sourceId") if "sourceId" in item else item.get("source_id")),
            "target_id": _as_int(item.get("targetId") if "targetId" in item else item.get("target_id")),
            "type": _rel_type(item),
            "description": _text(item.get("description")),
            "strength": strength,
            "quarantined": bool(item.get("isQuarantined") or item.get("is_quarantined")),
            "raw_index": index,
        })

    chapter_points = []
    for index, item in enumerate(raw_chapter_points):
        if not isinstance(item, dict):
            raise ValueError(f"chapter-points.json 第 {index + 1} 项不是对象")
        chapter_points.append({
            "chapter_id": _as_int(item.get("chapterId") if "chapterId" in item else item.get("chapter_id")),
            "point_id": _as_int(
                item.get("knowledgePointId") if "knowledgePointId" in item else item.get("knowledge_point_id")
            ),
            "raw_index": index,
        })

    chapters = []
    for index, item in enumerate(raw_chapters):
        if not isinstance(item, dict):
            raise ValueError(f"chapters.json 第 {index + 1} 项不是对象")
        chapters.append({
            "id": _as_int(item.get("id")),
            "title": _text(item.get("title")),
            "parent_id": _parent_id(item),
            "raw_index": index,
        })

    course_id = _as_int(raw_course.get("id") if isinstance(raw_course, dict) else None)
    if course_id is None:
        for node in nodes:
            if node["course_id"] is not None:
                course_id = node["course_id"]
                break

    hashes = {name: _sha256(package_dir / name) for name in REQUIRED_FILES}
    if (package_dir / "course.json").is_file():
        hashes["course.json"] = _sha256(package_dir / "course.json")

    return {
        "package_dir": str(package_dir),
        "course_id": course_id,
        "course": raw_course if isinstance(raw_course, dict) else {},
        "nodes": nodes,
        "relations": relations,
        "chapter_points": chapter_points,
        "chapters": chapters,
        "hashes": hashes,
    }


def _issue(code: str, severity: str, title: str, items: Sequence[str], hint: str) -> Dict[str, Any]:
    items = list(items)
    return {
        "code": code,
        "severity": severity,
        "title": title,
        "count": len(items),
        "samples": items[:20],
        "hint": hint,
    }


def strongly_connected_components(adjacency: Dict[int, Set[int]], nodes: Iterable[int]) -> List[List[int]]:
    """Kosaraju 的迭代实现；避免递归深度随图谱规模增长而爆栈。"""
    visited: Set[int] = set()
    order: List[int] = []
    for start in nodes:
        if start in visited:
            continue
        visited.add(start)
        stack: List[Tuple[int, Any]] = [(start, iter(adjacency.get(start, ())))]
        while stack:
            node, child_iter = stack[-1]
            advanced = False
            for nxt in child_iter:
                if nxt not in visited:
                    visited.add(nxt)
                    stack.append((nxt, iter(adjacency.get(nxt, ()))))
                    advanced = True
                    break
            if not advanced:
                order.append(node)
                stack.pop()

    reverse: Dict[int, Set[int]] = defaultdict(set)
    for source, targets in adjacency.items():
        for target in targets:
            reverse[target].add(source)

    components: List[List[int]] = []
    seen: Set[int] = set()
    for start in reversed(order):
        if start in seen:
            continue
        seen.add(start)
        component: List[int] = []
        stack = [start]
        while stack:
            node = stack.pop()
            component.append(node)
            for nxt in reverse.get(node, ()):
                if nxt not in seen:
                    seen.add(nxt)
                    stack.append(nxt)
        components.append(component)
    return components


def analyze_package(package: Dict[str, Any]) -> Dict[str, Any]:
    nodes = package["nodes"]
    relations = package["relations"]
    chapter_points = package["chapter_points"]
    chapters = package["chapters"]

    node_groups: Dict[int, List[Dict[str, Any]]] = defaultdict(list)
    for node in nodes:
        if node["id"] is not None:
            node_groups[node["id"]].append(node)
    node_ids: Set[int] = set(node_groups)
    node_by_id: Dict[int, Dict[str, Any]] = {nid: group[0] for nid, group in node_groups.items()}

    rel_groups: Dict[int, List[Dict[str, Any]]] = defaultdict(list)
    for rel in relations:
        if rel["id"] is not None:
            rel_groups[rel["id"]].append(rel)

    issues: List[Dict[str, Any]] = []

    # ---------- P0：导入会直接坏图 ----------
    invalid_node_ids = [f"#{n['raw_index'] + 1} name={n['name'] or '<空>'}" for n in nodes if n["id"] is None]
    issues.append(_issue("NODE_ID_INVALID", "P0", "节点 ID 缺失或非整数", invalid_node_ids,
                         "修数据包；无 ID 的节点无法建立稳定引用"))

    duplicate_node_ids = [f"id={nid} x{len(group)}" for nid, group in node_groups.items() if len(group) > 1]
    issues.append(_issue("NODE_ID_DUPLICATE", "P0", "节点 ID 重复", duplicate_node_ids,
                         "同一 ID 会被 MERGE/SET 覆盖，保留一条并合并证据"))

    empty_node_names = [f"id={n['id']}" for n in nodes if not n["name"]]
    issues.append(_issue("NODE_NAME_EMPTY", "P0", "节点名称为空", empty_node_names,
                         "空名称无法被检索、挂接与人工验收"))

    invalid_rel_ids = [f"#{r['raw_index'] + 1}" for r in relations if r["id"] is None]
    issues.append(_issue("REL_ID_INVALID", "P0", "关系 ID 缺失或非整数", invalid_rel_ids,
                         "关系 ID 是审计与回滚的主键，不能为空"))

    duplicate_rel_ids = [f"id={rid} x{len(group)}" for rid, group in rel_groups.items() if len(group) > 1]
    issues.append(_issue("REL_ID_DUPLICATE", "P0", "关系 ID 重复", duplicate_rel_ids,
                         "导入时后一条会覆盖前一条，先查清是否为重复抽取"))

    missing_endpoints = [
        f"rel={r['id']} {r['source_id']}->{r['target_id']} [{r['type']}]"
        for r in relations
        if r["source_id"] not in node_ids or r["target_id"] not in node_ids
    ]
    issues.append(_issue("REL_ENDPOINT_MISSING", "P0", "关系端点不存在", missing_endpoints,
                         "导入会静默丢边；先补节点或删除悬空边"))

    self_loops = [f"rel={r['id']} id={r['source_id']} [{r['type']}]" for r in relations
                  if r["source_id"] is not None and r["source_id"] == r["target_id"]]
    issues.append(_issue("REL_SELF_LOOP", "P0", "关系自环", self_loops,
                         "自环会让路径与先修判断出现零跳循环，直接删除"))

    triple_groups: Dict[Tuple[Optional[int], Optional[int], str], List[Dict[str, Any]]] = defaultdict(list)
    for rel in relations:
        triple_groups[(rel["source_id"], rel["target_id"], rel["type"])].append(rel)
    duplicate_triples = [
        f"{key[0]}->{key[1]} [{key[2]}] x{len(group)}"
        for key, group in triple_groups.items() if len(group) > 1
    ]
    issues.append(_issue("REL_TRIPLE_DUPLICATE", "P0", "同源同目标同类型重复边", duplicate_triples,
                         "MERGE 会合并但语义上仍是重复证据；保留强度最高的一条"))

    prereq_adj: Dict[int, Set[int]] = defaultdict(set)
    for rel in relations:
        if rel["type"] == "PREREQUISITE" and not rel["quarantined"]:
            if rel["source_id"] in node_ids and rel["target_id"] in node_ids:
                prereq_adj[rel["source_id"]].add(rel["target_id"])
    prereq_cycles = []
    for component in strongly_connected_components(prereq_adj, prereq_adj.keys()):
        if len(component) > 1 or (len(component) == 1 and component[0] in prereq_adj.get(component[0], set())):
            names = [node_by_id[nid]["name"] or str(nid) for nid in component[:5]]
            prereq_cycles.append(f"{len(component)} 点环：{' -> '.join(names)}")
    issues.append(_issue("PREREQ_CYCLE", "P0", "先修关系成环", prereq_cycles,
                         "先修环会让学习路径与掌握度判断死锁；必须人工断环"))

    # ---------- P1：能导入，但教学使用会失真 ----------
    belongs_to_targets: Dict[int, Set[int]] = defaultdict(set)
    for rel in relations:
        if rel["type"] == "BELONGS_TO" and rel["source_id"] is not None and rel["target_id"] is not None:
            belongs_to_targets[rel["source_id"]].add(rel["target_id"])

    chapter_point_ids = {cp["point_id"] for cp in chapter_points if cp["point_id"] is not None}
    leaf_nodes = [n for n in nodes if n["type"] in LEAF_TYPES]
    unattached = [
        f"id={n['id']} {n['name']} ({n['type']})"
        for n in leaf_nodes
        if n["id"] not in chapter_point_ids and not belongs_to_targets.get(n["id"])
    ]
    issues.append(_issue("NODE_UNATTACHED", "P1", "知识点未挂接任何章节", unattached,
                         "学生课程地图与按章学情聚合都看不到这些点；补挂或下线"))

    bad_belongs = []
    for source, targets in belongs_to_targets.items():
        for target in targets:
            target_node = node_by_id.get(target)
            if target_node is not None and target_node["type"] not in {"CHAPTER", "MODULE"}:
                bad_belongs.append(
                    f"{node_by_id[source]['name']} -> {target_node['name']} ({target_node['type']})"
                )
    issues.append(_issue("BELONGS_TO_NON_CHAPTER", "P1", "BELONGS_TO 目标不是章节或模块", bad_belongs,
                         "归属边指向普通概念会让章节树与权限过滤失效；改为章节/模块"))

    semantic_degree: Counter = Counter()
    for rel in relations:
        if rel["type"] in SEMANTIC_TYPES:
            if rel["source_id"] is not None:
                semantic_degree[rel["source_id"]] += 1
            if rel["target_id"] is not None:
                semantic_degree[rel["target_id"]] += 1
    isolated = [
        f"id={n['id']} {n['name']} ({n['type']})"
        for n in leaf_nodes if semantic_degree.get(n["id"], 0) == 0
    ]
    issues.append(_issue("NODE_SEMANTIC_ISOLATED", "P1", "知识点在语义图中孤立", isolated,
                         "无先修/相关/包含边，路径推荐与错题溯源无法使用；补边或清理噪声词"))

    parent_missing = [
        f"id={n['id']} parent={n['parent_id']}"
        for n in nodes
        if n["parent_id"] not in (None, 0) and n["parent_id"] not in node_ids
    ]
    issues.append(_issue("PARENT_MISSING", "P1", "父节点不存在", parent_missing,
                         "章节/模块树会断链；先补父节点或置空"))

    chapter_ids = {c["id"] for c in chapters if c["id"] is not None}
    chapter_node_ids = {n["id"] for n in nodes if n["type"] == "CHAPTER"}
    dangling_chapter_points = []
    for cp in chapter_points:
        if cp["chapter_id"] not in chapter_ids and cp["chapter_id"] not in chapter_node_ids:
            dangling_chapter_points.append(f"chapter={cp['chapter_id']} point={cp['point_id']}（章节不存在）")
        if cp["point_id"] not in node_ids:
            dangling_chapter_points.append(f"chapter={cp['chapter_id']} point={cp['point_id']}（知识点不存在）")
    issues.append(_issue("CHAPTER_POINT_DANGLING", "P1", "章节—知识点映射悬空", dangling_chapter_points,
                         "平台章节挂接会指向空对象；导入前清理"))

    course_id = package.get("course_id")
    course_mismatch = [
        f"id={n['id']} course={n['course_id']}"
        for n in nodes
        if course_id is not None and n["course_id"] is not None and n["course_id"] != course_id
    ]
    issues.append(_issue("COURSE_ID_MISMATCH", "P1", "节点课程 ID 与包不一致", course_mismatch,
                         "跨课程混入会破坏 course_id 过滤；确认是否误拼包"))

    empty_rel_desc = [f"rel={r['id']} [{r['type']}]" for r in relations if not r["description"]]
    issues.append(_issue("REL_DESC_EMPTY", "P1", "关系缺说明/证据句", empty_rel_desc,
                         "教师无法判断关系依据；补证据句或降级为候选"))

    names_by_type: Dict[Tuple[str, str], List[str]] = defaultdict(list)
    for node in nodes:
        names_by_type[(node["name"], node["type"])].append(str(node["id"]))
    duplicate_same_type = [
        f"{name} ({type_}) ids={','.join(ids)}"
        for (name, type_), ids in names_by_type.items()
        if name and len(ids) > 1
    ]
    issues.append(_issue("NAME_DUPLICATE_SAME_TYPE", "P1", "同类型同名节点", duplicate_same_type,
                         "很可能是重复抽取；合并前先比对描述与挂接"))

    # ---------- P2：清理线索 ----------
    names_by_exact: Dict[str, List[Tuple[int, str]]] = defaultdict(list)
    for node in nodes:
        names_by_exact[node["name"]].append((node["id"], node["type"]))
    duplicate_cross_type = [
        f"{name}: " + ", ".join(f"{nid}({type_})" for nid, type_ in entries)
        for name, entries in names_by_exact.items()
        if name and len({type_ for _, type_ in entries}) > 1
    ]
    issues.append(_issue("NAME_DUPLICATE_CROSS_TYPE", "P2", "跨类型同名节点", duplicate_cross_type,
                         "可能是模块与章节同名，属正常结构；人工确认后再合并"))

    near_groups: Dict[str, Set[str]] = defaultdict(set)
    for node in nodes:
        if node["name"]:
            near_groups[_norm_name(node["name"])].add(node["name"])
    near_duplicates = [
        " / ".join(sorted(names)) for names in near_groups.values() if len(names) > 1
    ]
    issues.append(_issue("NAME_NEAR_DUPLICATE", "P2", "近似重名候选", near_duplicates,
                         "全半角/空格/标点差异；批量归一前先人工确认"))

    chapter_level_prereq = [
        f"rel={r['id']} {node_by_id[r['source_id']]['name']} -> {node_by_id[r['target_id']]['name']}"
        for r in relations
        if r["type"] == "PREREQUISITE"
        and node_by_id.get(r["source_id"], {}).get("type") == "CHAPTER"
        and node_by_id.get(r["target_id"], {}).get("type") == "CHAPTER"
    ]
    issues.append(_issue("CHAPTER_LEVEL_PREREQ", "P2", "章节级先修边", chapter_level_prereq,
                         "若确为章节顺序则保留；不要与知识点先修混算掌握度"))

    unknown_types = [f"id={n['id']} type={n['type'] or '<空>'}" for n in nodes if n["type"] not in NODE_TYPES]
    issues.append(_issue("NODE_TYPE_UNKNOWN", "P2", "未知节点类型", unknown_types,
                         "类型决定权限与展示；按枚举收口"))

    empty_node_desc = [f"id={n['id']}" for n in nodes if not n["description"]]
    issues.append(_issue("NODE_DESC_EMPTY", "P2", "节点缺描述", empty_node_desc,
                         "影响学生理解与检索质量；非阻断"))

    bad_strength = [
        f"rel={r['id']} strength={r['strength']}"
        for r in relations
        if r["strength"] is None or not (0.0 <= r["strength"] <= 1.0)
    ]
    issues.append(_issue("REL_STRENGTH_INVALID", "P2", "关系强度缺失或越界", bad_strength,
                         "强度用于排序与展示；缺失时按默认值处理"))

    issues = [issue for issue in issues if issue["count"] > 0]

    chapter_coverage = 0.0
    if chapter_ids:
        covered = {cp["chapter_id"] for cp in chapter_points if cp["chapter_id"] in chapter_ids}
        chapter_coverage = round(len(covered) / len(chapter_ids), 4)

    type_counts = Counter(node["type"] or "<空>" for node in nodes)
    relation_type_counts = Counter(rel["type"] or "<空>" for rel in relations)
    non_chapter_count = len(leaf_nodes)
    summary = {
        "P0": sum(1 for issue in issues if issue["severity"] == "P0"),
        "P1": sum(1 for issue in issues if issue["severity"] == "P1"),
        "P2": sum(1 for issue in issues if issue["severity"] == "P2"),
    }
    summary["gate"] = "FAIL" if summary["P0"] > 0 else "PASS"

    return {
        "generated_at": datetime.now().isoformat(timespec="seconds"),
        "package_dir": package["package_dir"],
        "course_id": package.get("course_id"),
        "package_hash": _package_hash(package["hashes"]),
        "hashes": package["hashes"],
        "counts": {
            "nodes": len(nodes),
            "relations": len(relations),
            "chapter_points": len(chapter_points),
            "chapters": len(chapters),
            "leaf_nodes": non_chapter_count,
        },
        "distributions": {
            "node_types": dict(sorted(type_counts.items())),
            "relation_types": dict(sorted(relation_type_counts.items())),
        },
        "metrics": {
            "unattached_leaf_nodes": len(unattached),
            "unattached_rate": round(len(unattached) / non_chapter_count, 4) if non_chapter_count else 0.0,
            "semantic_isolated_leaf_nodes": len(isolated),
            "isolated_rate": round(len(isolated) / non_chapter_count, 4) if non_chapter_count else 0.0,
            "chapter_coverage": chapter_coverage,
            "prereq_edges": sum(len(v) for v in prereq_adj.values()),
            "prereq_cycle_components": len(prereq_cycles),
            "duplicate_triple_extras": sum(len(group) - 1 for group in triple_groups.values() if len(group) > 1),
        },
        "issues": issues,
        "summary": summary,
    }


def _package_hash(hashes: Dict[str, str]) -> str:
    joined = "".join(f"{name}:{digest}" for name, digest in sorted(hashes.items()))
    return hashlib.sha256(joined.encode("utf-8")).hexdigest()[:16]


def check_neo4j(
    course_id: Optional[int],
    counts: Dict[str, int],
    distributions: Dict[str, Dict[str, int]],
    uri: Optional[str] = None,
    user: Optional[str] = None,
    password: Optional[str] = None,
) -> Dict[str, Any]:
    """运行态对照：只读 :Kp 标签与 RELATES 关系，按 course_id 收口。"""
    if course_id is None:
        return {"status": "skipped", "reason": "course_id 为空"}
    try:
        from neo4j import GraphDatabase  # type: ignore
    except Exception as exc:  # noqa: BLE001
        return {"status": "skipped", "reason": f"neo4j 驱动不可用：{exc}"}

    uri = uri or os.getenv("NEO4J_URI", "bolt://127.0.0.1:7687")
    user = user if user is not None else os.getenv("NEO4J_USER", "neo4j")
    password = password if password is not None else os.getenv("NEO4J_PASSWORD", "")
    auth = None if not password else (user, password)
    driver = None
    try:
        driver = GraphDatabase.driver(uri, auth=auth)
        with driver.session() as session:
            node_count = session.run(
                "MATCH (n:Kp {course_id: $cid}) RETURN count(n) AS c", cid=course_id
            ).single()["c"]
            rows = list(session.run(
                "MATCH (a:Kp {course_id: $cid})-[r:RELATES]->(b:Kp) "
                "RETURN coalesce(r.relation_type, '<null>') AS t, count(r) AS c ORDER BY t",
                cid=course_id,
            ))
            type_counts = {str(row["t"]): int(row["c"]) for row in rows}
            edge_count = sum(type_counts.values())
            other_courses = session.run(
                "MATCH (a:Kp)-[r:RELATES]->(b:Kp) "
                "WHERE a.course_id <> $cid OR b.course_id <> $cid RETURN count(r) AS c",
                cid=course_id,
            ).single()["c"]
            non_kp = session.run(
                "MATCH ()-[r:RELATES]->() "
                "WITH r, startNode(r) AS a, endNode(r) AS b "
                "WHERE NOT (a:Kp AND b:Kp) RETURN count(r) AS c"
            ).single()["c"]
    except Exception as exc:  # noqa: BLE001
        return {"status": "error", "uri": uri, "reason": str(exc)[:300]}
    finally:
        if driver is not None:
            driver.close()

    expected_types = distributions.get("relation_types", {})
    type_mismatch = {
        key: {"package": expected_types.get(key, 0), "runtime": type_counts.get(key, 0)}
        for key in sorted(set(expected_types) | set(type_counts))
        if expected_types.get(key, 0) != type_counts.get(key, 0)
    }
    parity = {
        "nodes": int(node_count) == counts.get("nodes", 0),
        "relations": int(edge_count) == counts.get("relations", 0),
        "relation_types": not type_mismatch,
    }
    return {
        "status": "ok",
        "uri": uri,
        "node_count": int(node_count),
        "edge_count": int(edge_count),
        "relation_types": type_counts,
        "parity": parity,
        "type_mismatch": type_mismatch,
        "other_kp_course_edges": int(other_courses),
        "non_kp_relates_edges": int(non_kp),
    }


def _md(value: Any) -> str:
    return str(value).replace("|", "\\|").replace("\n", " ").strip()


def _issue_table(issues: Sequence[Dict[str, Any]]) -> str:
    if not issues:
        return "无。\n"
    lines = ["| 代码 | 数量 | 说明 | 样例 |", "| --- | ---: | --- | --- |"]
    for issue in issues:
        samples = "；".join(_md(item) for item in issue["samples"][:5])
        if issue["count"] > len(issue["samples"][:5]):
            samples += f"；…共 {issue['count']} 项"
        lines.append(
            f"| `{issue['code']}` | {issue['count']} | {_md(issue['title'])}<br>{_md(issue['hint'])} | {samples or '-'} |"
        )
    return "\n".join(lines) + "\n"


def render_markdown(report: Dict[str, Any]) -> str:
    summary = report["summary"]
    counts = report["counts"]
    metrics = report["metrics"]
    issues = report["issues"]
    p0 = [issue for issue in issues if issue["severity"] == "P0"]
    p1 = [issue for issue in issues if issue["severity"] == "P1"]
    p2 = [issue for issue in issues if issue["severity"] == "P2"]

    lines = [
        f"# 知识图谱质量报告 · 课程 {report.get('course_id')}",
        "",
        f"> 生成时间：{report['generated_at']}　包级哈希：`{report['package_hash']}`",
        f"> 数据包：`{report['package_dir']}`",
        "> 口径：包级结构与挂接检查，不证明教学语义正确；关系方向、命名与先修合理性仍需教师抽检。",
        "",
        "## 1. 结论",
        "",
        f"- **门禁：{summary['gate']}**（P0={summary['P0']}，P1={summary['P1']}，P2={summary['P2']}）",
    ]
    if summary["gate"] == "PASS":
        lines.append("- P0 结构缺陷为 0，可进入导入流程；教学使用前先处理 P1 存量债。")
    else:
        lines.append("- 存在 P0 结构缺陷，**不得导入或对外宣称图谱可验收**；先修复再复跑。")
    lines += [
        "",
        "## 2. 资产规模",
        "",
        "| 项 | 数量 |",
        "| --- | ---: |",
        f"| 节点 | {counts['nodes']} |",
        f"| 关系 | {counts['relations']} |",
        f"| 章节—知识点挂接 | {counts['chapter_points']} |",
        f"| 平台章节 | {counts['chapters']} |",
        f"| 叶子知识点（CONCEPT/PRINCIPLE/SKILL） | {counts['leaf_nodes']} |",
        "",
        "**节点类型**：" + "，".join(f"{k} {v}" for k, v in report["distributions"]["node_types"].items()),
        "",
        "**关系类型**：" + "，".join(f"{k} {v}" for k, v in report["distributions"]["relation_types"].items()),
        "",
        "## 3. 教学可用性指标",
        "",
        "| 指标 | 读数 | 说明 |",
        "| --- | ---: | --- |",
        f"| 未挂接知识点 | {metrics['unattached_leaf_nodes']}（{metrics['unattached_rate'] * 100:.1f}%） | 无章节映射且无 BELONGS_TO |",
        f"| 语义孤立点 | {metrics['semantic_isolated_leaf_nodes']}（{metrics['isolated_rate'] * 100:.1f}%） | 无先修/相关/包含边 |",
        f"| 平台章节覆盖率 | {metrics['chapter_coverage'] * 100:.1f}% | 有至少一条章节—知识点映射的章节占比 |",
        f"| 先修边 / 环分量 | {metrics['prereq_edges']} / {metrics['prereq_cycle_components']} | 环分量必须为 0 |",
        f"| 重复三元组多余量 | {metrics['duplicate_triple_extras']} | 同源同目标同类型的多余边 |",
        "",
        "## 4. P0 结构缺陷（导入阻断）",
        "",
        _issue_table(p0),
        "## 5. P1 教学可用性债（允许存量，增量不得增加）",
        "",
        _issue_table(p1),
        "## 6. P2 清理线索（不阻断）",
        "",
        _issue_table(p2),
    ]

    neo4j = report.get("neo4j")
    if neo4j:
        lines += ["## 7. 运行态对照（Neo4j）", ""]
        if neo4j.get("status") != "ok":
            lines.append(f"- 状态：{neo4j.get('status')}；原因：{_md(neo4j.get('reason', ''))}")
        else:
            parity = neo4j["parity"]
            lines += [
                f"- 节点：包 {counts['nodes']} / 运行态 {neo4j['node_count']} → {'一致' if parity['nodes'] else '**不一致**'}",
                f"- 关系：包 {counts['relations']} / 运行态 {neo4j['edge_count']} → {'一致' if parity['relations'] else '**不一致**'}",
                f"- 关系类型：{'一致' if parity['relation_types'] else '**不一致**'}",
                f"- 其他课程的 :Kp 边：{neo4j['other_kp_course_edges']}；非 :Kp 的 RELATES 边：{neo4j['non_kp_relates_edges']}",
            ]
            if neo4j["type_mismatch"]:
                lines.append("- 类型差异：" + "，".join(
                    f"{k}（包 {v['package']} / 运行态 {v['runtime']}）"
                    for k, v in neo4j["type_mismatch"].items()
                ))
            if not all(parity.values()):
                lines.append("- **运行态与数据包不一致：先按数据包重同步，再对外演示或验收。**")
        lines.append("")

    lines += [
        "## 8. 修复建议",
        "",
    ]
    suggestions = []
    if p0:
        suggestions.append("**先修 P0**：按上表逐条补端点、去重、断环；修复后复跑本脚本，P0 必须归零。")
    if metrics["unattached_leaf_nodes"]:
        suggestions.append(
            f"**处理未挂接点**：{metrics['unattached_leaf_nodes']} 个叶子知识点没有章节归属，"
            "优先把噪声术语（过泛、无教学含义）下线，其余补挂到章节。"
        )
    if metrics["semantic_isolated_leaf_nodes"]:
        suggestions.append(
            f"**处理孤立点**：{metrics['semantic_isolated_leaf_nodes']} 个点没有任何语义边，"
            "先确认是否为抽取噪声，再补先修/相关边。"
        )
    if p1:
        suggestions.append("**建治理台账**：把 P1 按课程/章节分配责任人，设定“存量只减不增”的门槛。")
    if p2:
        suggestions.append("**P2 批量清理**：重名与近似重名先人工确认，再做别名表归一，避免误合并。")
    if not suggestions:
        suggestions.append("无待修项；保持每次导入前复跑本脚本。")
    lines += [f"{index}. {text}" for index, text in enumerate(suggestions, 1)]
    lines += [
        "",
        "## 9. 不可宣称边界",
        "",
        "- 本报告只覆盖数据包结构与挂接，不覆盖教学语义正确性、教材版本一致性与版权。",
        "- Neo4j 对照只覆盖 `:Kp` / `:RELATES` 且按 `course_id` 收口；库内其他图标签的数据不在本报告口径内。",
        "- P0=0 只代表“可安全导入”，不代表“图谱已验收”；验收仍需教师逐条抽检与签字。",
        "",
    ]
    return "\n".join(lines)


def write_report(report: Dict[str, Any], out_dir: Path) -> Tuple[Path, Path]:
    out_dir.mkdir(parents=True, exist_ok=True)
    json_path = out_dir / "quality-report.json"
    md_path = out_dir / "quality-report.md"
    with json_path.open("w", encoding="utf-8", newline="\n") as f:
        json.dump(report, f, ensure_ascii=False, indent=2)
        f.write("\n")
    with md_path.open("w", encoding="utf-8", newline="\n") as f:
        f.write(render_markdown(report))
    return md_path, json_path


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="知识图谱质量报告与导入前门禁")
    parser.add_argument("--package", type=Path, default=DEFAULT_PACKAGE, help="数据包目录")
    parser.add_argument("--out-dir", type=Path, default=None, help="报告输出目录")
    parser.add_argument("--course-id", type=int, default=None, help="覆盖数据包中的课程 ID")
    parser.add_argument("--neo4j", action="store_true", help="增加 Neo4j 运行态对照")
    parser.add_argument("--strict", action="store_true", help="P1 也判门禁失败")
    parser.add_argument("--no-write", action="store_true", help="只打印，不写报告")
    args = parser.parse_args(argv)

    try:
        package = load_package(args.package)
    except Exception as exc:  # noqa: BLE001
        print(f"[FATAL] 读取数据包失败：{exc}")
        return 2

    if args.course_id is not None:
        package["course_id"] = args.course_id

    report = analyze_package(package)
    if args.neo4j:
        report["neo4j"] = check_neo4j(
            package.get("course_id"), report["counts"], report["distributions"]
        )

    if not args.no_write:
        out_dir = args.out_dir or DEFAULT_OUT_ROOT / f"computer-network-{package.get('course_id')}"
        md_path, json_path = write_report(report, out_dir)
    else:
        md_path = json_path = None

    summary = report["summary"]
    print(f"课程          : {package.get('course_id')}")
    print(f"节点 / 关系   : {report['counts']['nodes']} / {report['counts']['relations']}")
    print(f"门禁          : {summary['gate']}  P0={summary['P0']} P1={summary['P1']} P2={summary['P2']}")
    for severity in SEVERITIES:
        for issue in report["issues"]:
            if issue["severity"] == severity:
                print(f"  [{severity}] {issue['code']:<28} {issue['count']}")
    if report.get("neo4j"):
        neo = report["neo4j"]
        if neo.get("status") == "ok":
            print(f"Neo4j 对照    : 节点 {neo['node_count']} / 关系 {neo['edge_count']} / "
                  f"parity={'PASS' if all(neo['parity'].values()) else 'FAIL'}")
        else:
            print(f"Neo4j 对照    : {neo.get('status')}（{neo.get('reason')}）")
    if md_path:
        print(f"报告          : {md_path}")
        print(f"JSON          : {json_path}")

    if summary["P0"] > 0:
        return 1
    if args.strict and summary["P1"] > 0:
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
