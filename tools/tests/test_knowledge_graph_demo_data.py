"""Contract tests for the course 4178 knowledge-graph demo package."""

from __future__ import annotations

import hashlib
import importlib.util
import json
import re
from collections import Counter
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "tools" / "course" / "knowledge-graph-demo-data.py"
PACKAGE = ROOT / "tools" / "evaluation" / "source" / "computer-network-4178"


def _load_module():
    spec = importlib.util.spec_from_file_location("knowledge_graph_demo_data", MODULE_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


kg = _load_module()


def _json(name: str):
    return json.loads((PACKAGE / name).read_text(encoding="utf-8"))


def _walk_keys(value):
    if isinstance(value, dict):
        for key, child in value.items():
            yield key
            yield from _walk_keys(child)
    elif isinstance(value, list):
        for child in value:
            yield from _walk_keys(child)


def test_package_validation_and_manifest_hashes_pass():
    report = kg.validate_package(PACKAGE)
    assert report["ok"], report["errors"]


def test_package_has_the_expected_computer_network_snapshot():
    points = _json("knowledge-points.json")
    relations = _json("relations.json")
    chapters = _json("chapters.json")
    chapter_points = _json("chapter-points.json")

    assert len(chapters) == 10
    assert len(points) == 563
    assert len(relations) == 2094
    assert len(chapter_points) == 384
    assert Counter(row["pointType"] for row in points) == {
        "CHAPTER": 226,
        "CONCEPT": 295,
        "MODULE": 12,
        "PRINCIPLE": 17,
        "SKILL": 13,
    }
    assert Counter(row["relationType"] for row in relations) == {
        "BELONGS_TO": 1292,
        "CONTAINS": 181,
        "CONTAINS_CHAPTER": 217,
        "PREREQUISITE": 105,
        "RELATED": 299,
    }


def test_section_tree_covers_all_nine_chapters():
    points = _json("knowledge-points.json")
    relations = _json("relations.json")
    by_id = {row["id"]: row for row in points}

    sections = [
        row for row in points
        if row["pointType"] == "CHAPTER" and re.match(r"^\d+\.\d+", row["name"])
    ]
    parents = {
        row["sourceId"]: row["targetId"]
        for row in relations
        if row["relationType"] == "CONTAINS_CHAPTER"
    }
    assert len(sections) == 217
    assert all(row["id"] in parents for row in sections)
    assert all(by_id[parents[row["id"]]]["pointType"] == "CHAPTER" for row in sections)

    chapter_roots = [
        row for row in points
        if row["pointType"] == "CHAPTER" and row["name"].startswith("第")
    ]
    assert len(chapter_roots) == 9
    for root in chapter_roots:
        children = [row for row in sections if parents[row["id"]] == root["id"]]
        assert children, root["name"]


def test_all_relationships_and_links_resolve_inside_the_package():
    point_ids = {row["id"] for row in _json("knowledge-points.json")}
    chapter_ids = {row["id"] for row in _json("chapters.json")}
    relations = _json("relations.json")
    links = _json("chapter-points.json")

    assert all(row["sourceId"] in point_ids for row in relations)
    assert all(row["targetId"] in point_ids for row in relations)
    assert all(row["chapterId"] in chapter_ids for row in links)
    assert all(row["knowledgePointId"] in point_ids for row in links)
    assert {row["sourceId"] for row in relations} | {
        row["targetId"] for row in relations
    } == point_ids


def test_package_excludes_identity_account_grade_and_conversation_fields():
    forbidden = {
        "teacherid",
        "teacher_id",
        "userid",
        "user_id",
        "studentid",
        "student_id",
        "password",
        "token",
        "grade",
        "score",
        "conversation",
    }
    payloads = [
        _json("course.json"),
        _json("chapters.json"),
        _json("knowledge-points.json"),
        _json("relations.json"),
        _json("chapter-points.json"),
    ]
    found = {
        key
        for payload in payloads
        for key in _walk_keys(payload)
        if kg._normalise_key(key) in forbidden
    }
    assert not found


def test_production_snapshot_has_no_duplicate_display_names():
    points = _json("knowledge-points.json")
    names = [row["name"] for row in points]
    assert len(names) == len(set(names))
    modules = [row for row in points if row["name"] == "路由算法与协议"]
    assert len(modules) == 1 and modules[0]["pointType"] == "MODULE"


def test_import_sql_is_transactional_and_idempotent_by_unique_keys():
    sql = kg.build_import_sql(PACKAGE, 4178)
    assert sql.count("START TRANSACTION;") == 1
    assert sql.count("COMMIT;") == 1
    assert sql.count("ON DUPLICATE KEY UPDATE") == 4
    assert "INSERT INTO knowledge_point_relations" in sql
    assert "INSERT INTO chapter_knowledge_points" in sql


def test_every_manifest_content_hash_matches_disk():
    manifest = _json("manifest.json")
    for name, metadata in manifest["files"].items():
        actual = hashlib.sha256((PACKAGE / name).read_bytes()).hexdigest()
        assert actual == metadata["sha256"], name


# ---------------------------------------------------------------------------
# SC-10：第二门课数据包（《数据结构》DS202 / courseId=4343）
# 校验/导入工具按 manifest 识别数据包身份，不再把课程编号写死为 4178。
# ---------------------------------------------------------------------------
DS_PACKAGE = ROOT / "tools" / "course" / "fixtures" / "knowledge-graph" / "data-structures-4343"


def test_second_course_package_validates_with_its_own_identity():
    report = kg.validate_package(DS_PACKAGE)
    assert report["ok"], report["errors"]
    assert Path(report["package"]).name == "data-structures-4343"
    assert report["sourceCourseId"] == 4343
    assert report["counts"]["chapters"] == 39
    assert report["counts"]["knowledgePoints"] == 172
    assert report["counts"]["relations"] == 434
    assert report["counts"]["chapterPoints"] == 336


def test_validate_rejects_package_directory_name_mismatch(tmp_path):
    import shutil

    dst = tmp_path / "renamed-package"
    shutil.copytree(DS_PACKAGE, dst)
    report = kg.validate_package(dst)
    assert not report["ok"]
    assert any("数据包名称与目录名不一致" in message for message in report["errors"])


def test_validate_rejects_course_id_mismatch_between_manifest_and_course(tmp_path):
    import shutil

    dst = tmp_path / DS_PACKAGE.name
    shutil.copytree(DS_PACKAGE, dst)
    manifest_path = dst / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    manifest["source"]["courseId"] = 9999
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
    report = kg.validate_package(dst)
    assert not report["ok"]
    assert any("manifest.source.courseId 不一致" in message for message in report["errors"])
    assert any("存在不属于课程 9999" in message for message in report["errors"])


def test_second_course_package_keeps_descriptions_and_keys_inside_privacy_bounds():
    for name in ("knowledge-points.json", "relations.json"):
        rows = json.loads((DS_PACKAGE / name).read_text(encoding="utf-8"))
        assert all(len(str(row.get("description") or "")) <= 500 for row in rows), name
    forbidden = {
        "teacherid", "teacher_id", "userid", "user_id", "studentid", "student_id",
        "password", "token", "grade", "score", "conversation",
    }
    payloads = [
        json.loads((DS_PACKAGE / name).read_text(encoding="utf-8"))
        for name in (
            "course.json", "chapters.json", "knowledge-points.json",
            "relations.json", "chapter-points.json",
        )
    ]
    found = {
        key for payload in payloads for key in _walk_keys(payload)
        if kg._normalise_key(key) in forbidden
    }
    assert not found
