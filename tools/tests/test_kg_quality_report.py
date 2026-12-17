# -*- coding: utf-8 -*-
"""图谱质量报告工具的门禁测试（含阴性对照）。"""

from __future__ import annotations

import importlib.util
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "db" / "kg-quality-report.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("kg_quality_report", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


kgq = _load_module()


def _node(nid, name, type_, parent_id=100, course_id=4178, description="说明"):
    return {
        "id": nid,
        "name": name,
        "pointType": type_,
        "parentId": parent_id,
        "courseId": course_id,
        "description": description,
    }


def _rel(rid, source, target, type_, strength=0.5, description="证据句"):
    return {
        "id": rid,
        "sourceId": source,
        "targetId": target,
        "relationType": type_,
        "strength": strength,
        "description": description,
        "isQuarantined": False,
    }


def _write_package(tmp_path: Path, nodes, relations, chapter_points=None, chapters=None,
                   course_id=4178) -> Path:
    package = tmp_path / "pkg"
    package.mkdir()
    chapter_points = chapter_points if chapter_points is not None else [
        {"chapterId": 100, "knowledgePointId": 1},
        {"chapterId": 100, "knowledgePointId": 2},
        {"chapterId": 100, "knowledgePointId": 3},
    ]
    chapters = chapters if chapters is not None else [{"id": 100, "title": "第1章"}]
    payloads = {
        "knowledge-points.json": nodes,
        "relations.json": relations,
        "chapter-points.json": chapter_points,
        "chapters.json": chapters,
        "course.json": {"id": course_id, "name": "测试课程"},
    }
    for name, payload in payloads.items():
        (package / name).write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    return package


def _clean_package(tmp_path: Path) -> Path:
    nodes = [
        _node(100, "第1章", "CHAPTER", parent_id=None),
        _node(1, "A", "CONCEPT"),
        _node(2, "B", "CONCEPT"),
        _node(3, "C", "CONCEPT"),
    ]
    relations = [
        _rel(1, 1, 100, "BELONGS_TO"),
        _rel(2, 2, 100, "BELONGS_TO"),
        _rel(3, 3, 100, "BELONGS_TO"),
        _rel(4, 1, 2, "PREREQUISITE"),
        _rel(5, 2, 3, "RELATED"),
        _rel(6, 100, 1, "CONTAINS"),
    ]
    return _write_package(tmp_path, nodes, relations)


def _codes(report):
    return {issue["code"]: issue for issue in report["issues"]}


def test_clean_package_passes(tmp_path):
    package = kgq.load_package(_clean_package(tmp_path))
    report = kgq.analyze_package(package)
    assert report["summary"] == {"P0": 0, "P1": 0, "P2": 0, "gate": "PASS"}
    assert report["counts"]["nodes"] == 4
    assert report["counts"]["relations"] == 6
    assert report["metrics"]["chapter_coverage"] == 1.0


def test_p0_structural_defects_are_detected(tmp_path):
    nodes = [
        _node(100, "第1章", "CHAPTER", parent_id=None),
        _node(1, "A", "CONCEPT"),
        _node(1, "A 重复", "CONCEPT"),  # 重复 ID
        _node(2, "B", "CONCEPT", description=""),
        _node(7, "", "CONCEPT"),  # 空名称
    ]
    relations = [
        _rel(10, 1, 100, "BELONGS_TO"),
        _rel(10, 2, 100, "BELONGS_TO"),      # 重复关系 ID
        _rel(11, 2, 2, "RELATED"),           # 自环
        _rel(12, 1, 999, "RELATED"),         # 端点缺失
        _rel(13, 1, 2, "PREREQUISITE"),
        _rel(14, 2, 1, "PREREQUISITE"),      # 先修环
        _rel(15, 1, 2, "PREREQUISITE"),      # 重复三元组
    ]
    report = kgq.analyze_package(kgq.load_package(_write_package(tmp_path, nodes, relations)))
    codes = _codes(report)
    for code in ("NODE_ID_DUPLICATE", "REL_ID_DUPLICATE", "REL_SELF_LOOP",
                 "REL_ENDPOINT_MISSING", "PREREQ_CYCLE", "REL_TRIPLE_DUPLICATE",
                 "NODE_NAME_EMPTY"):
        assert code in codes, code
    assert report["summary"]["gate"] == "FAIL"
    assert report["summary"]["P0"] >= 6


def test_unattached_and_isolated_leaf_are_p1(tmp_path):
    package = _clean_package(tmp_path)
    nodes = json.loads((package / "knowledge-points.json").read_text(encoding="utf-8"))
    nodes.append(_node(4, "D", "CONCEPT"))
    (package / "knowledge-points.json").write_text(
        json.dumps(nodes, ensure_ascii=False), encoding="utf-8")
    report = kgq.analyze_package(kgq.load_package(package))
    codes = _codes(report)
    assert codes["NODE_UNATTACHED"]["count"] == 1
    assert codes["NODE_SEMANTIC_ISOLATED"]["count"] == 1
    assert report["summary"]["gate"] == "PASS"
    assert report["summary"]["P1"] >= 2


def test_cross_type_duplicate_name_is_p2(tmp_path):
    package = _clean_package(tmp_path)
    nodes = json.loads((package / "knowledge-points.json").read_text(encoding="utf-8"))
    nodes.append(_node(5, "路由", "MODULE", parent_id=None))
    nodes.append(_node(6, "路由", "CHAPTER", parent_id=None))
    (package / "knowledge-points.json").write_text(
        json.dumps(nodes, ensure_ascii=False), encoding="utf-8")
    report = kgq.analyze_package(kgq.load_package(package))
    issue = _codes(report)["NAME_DUPLICATE_CROSS_TYPE"]
    assert issue["severity"] == "P2"
    assert issue["count"] == 1


def test_dangling_chapter_points_are_p1(tmp_path):
    package = _clean_package(tmp_path)
    (package / "chapter-points.json").write_text(
        json.dumps([{"chapterId": 999, "knowledgePointId": 999}], ensure_ascii=False),
        encoding="utf-8",
    )
    report = kgq.analyze_package(kgq.load_package(package))
    issue = _codes(report)["CHAPTER_POINT_DANGLING"]
    assert issue["severity"] == "P1"
    assert issue["count"] == 2


def test_scc_detects_cycle_and_keeps_acyclic_nodes_separate():
    components = kgq.strongly_connected_components({1: {2}, 2: {1}, 3: set()}, [1, 2, 3])
    normalized = sorted(sorted(component) for component in components)
    assert normalized == [[1, 2], [3]]


def test_cli_writes_reports_and_returns_zero_for_clean_package(tmp_path):
    package = _clean_package(tmp_path)
    out_dir = tmp_path / "out"
    code = kgq.main(["--package", str(package), "--out-dir", str(out_dir)])
    assert code == 0
    md = (out_dir / "quality-report.md").read_text(encoding="utf-8")
    assert "知识图谱质量报告" in md
    assert "门禁：PASS" in md
    data = json.loads((out_dir / "quality-report.json").read_text(encoding="utf-8"))
    assert data["summary"]["gate"] == "PASS"


def test_cli_returns_one_when_p0_exists(tmp_path):
    nodes = [
        _node(100, "第1章", "CHAPTER", parent_id=None),
        _node(1, "A", "CONCEPT"),
    ]
    relations = [_rel(1, 1, 999, "RELATED")]
    package = _write_package(tmp_path, nodes, relations, chapter_points=[],
                             chapters=[{"id": 100, "title": "第1章"}])
    code = kgq.main(["--package", str(package), "--out-dir", str(tmp_path / "out")])
    assert code == 1
