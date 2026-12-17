# -*- coding: utf-8 -*-
"""D-04：课程源模板编译 + 数据包泛化导出测试。"""
from __future__ import annotations

import copy
import importlib.util
import json
import sys
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.course import package as kg_pkg  # noqa: E402
from tools.course import pipeline as pipe  # noqa: E402
from tools.course import template as tpl  # noqa: E402

DS_SOURCE = ROOT / "tools" / "course" / "fixtures" / "course-sources" / "data-structures-DS202.json"
DS_PACKAGE = ROOT / "tools" / "course" / "fixtures" / "knowledge-graph" / "data-structures-4343"
DS_MANIFEST = ROOT / "tools" / "course" / "fixtures" / "course-manifests" / "data-structures-DS202.json"


def _sample_source() -> dict:
    return {
        "version": 1,
        "key": "testing",
        "packageName": "testing-101",
        "course": {
            "id": 9001,
            "code": "TS101",
            "name": "测试课程",
            "year": 2026,
            "status": "ACTIVE",
            "credits": 2.0,
            "category": "计算机",
            "semester": "2026-2027-1",
            "difficulty": "入门",
            "description": "用于验证模板编译器的小型课程源。",
            "approvalStatus": "APPROVED",
            "questionPracticeEnabled": 1,
        },
        "bringup": {
            "semesterId": 2,
            "plannedSections": 1,
            "enrollmentType": "FREE",
            "maxStudents": 40,
        },
        "ids": {
            "chapterRoot": 9900001,
            "sectionChapter": 9900009,
            "chapterPoint": 9910001,
            "sectionPoint": 9910009,
            "leafPoint": 9911001,
            "relation": 9920001,
        },
        "chapters": [
            {
                "title": "第1章 测试章",
                "overview": "测试章概述。",
                "sections": [
                    {
                        "title": "1.1 第一节",
                        "content": "第一节正文内容。",
                        "points": [
                            {"name": "甲概念", "type": "CONCEPT", "description": "甲概念释义。"},
                            {"name": "乙技能", "type": "SKILL", "description": "乙技能释义。"},
                        ],
                    },
                    {
                        "title": "1.2 第二节",
                        "content": "第二节正文内容。",
                        "prereq": [],
                        "points": [
                            {"name": "丙原理", "type": "PRINCIPLE", "description": "丙原理释义。"},
                        ],
                    },
                ],
            }
        ],
        "prerequisites": [["甲概念", "丙原理"]],
        "related": [["乙技能", "丙原理"]],
    }


# ---------------------------------------------------------------------------
# DS202：课程源编译结果与仓库现有数据包 / 建课清单一致
# ---------------------------------------------------------------------------
def test_ds_source_compiles_byte_identical_to_checked_in_package():
    source = tpl.load_source(DS_SOURCE)
    assert tpl.validate_source(source) == []
    files = tpl.render_package_files(source, generated_at="2026-12-17T00:00:00Z")
    for name in (
        "course.json",
        "chapters.json",
        "knowledge-points.json",
        "relations.json",
        "chapter-points.json",
        "README.md",
    ):
        assert files[name] == (DS_PACKAGE / name).read_bytes(), name
    on_disk_manifest = json.loads((DS_PACKAGE / "manifest.json").read_text(encoding="utf-8"))
    compiled_manifest = json.loads(files["manifest.json"].decode("utf-8"))
    for payload in (on_disk_manifest, compiled_manifest):
        payload.pop("generatedAt", None)
    assert compiled_manifest == on_disk_manifest


def test_ds_source_batch_manifest_matches_checked_in_manifest():
    source = tpl.load_source(DS_SOURCE)
    assert tpl.render_batch_ops_bytes(source) == DS_MANIFEST.read_bytes()


def test_compiled_ds_package_passes_validator():
    source = tpl.load_source(DS_SOURCE)
    files = tpl.render_package_files(source, generated_at="2026-12-17T00:00:00Z")
    import tempfile

    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / "data-structures-4343"
        out.mkdir()
        for name, data in files.items():
            (out / name).write_bytes(data)
        report = kg_pkg.validate_package(out)
    assert report["ok"], report["errors"]
    assert report["sourceCourseId"] == 4343
    assert report["counts"]["chapters"] == 39
    assert report["counts"]["knowledgePoints"] == 172
    assert report["counts"]["relations"] == 434
    assert report["counts"]["chapterPoints"] == 336


def test_ds_package_artifacts_are_in_sync_with_source():
    source = tpl.load_source(DS_SOURCE)
    artifacts = pipe.sync_artifacts(source, root=ROOT, apply=False)
    assert artifacts["changed"] == []


# ---------------------------------------------------------------------------
# 通用模板：合成小课程
# ---------------------------------------------------------------------------
def test_minimal_course_compiles_with_derived_structure():
    compiled = tpl.compile_source(_sample_source())
    assert compiled["stats"] == {
        "chapterCount": 1,
        "sectionCount": 2,
        "leafCount": 3,
        "chapters": 3,
        "knowledgePoints": 6,
        "relations": 11,
        "chapterPoints": 11,
    }
    relation_types = {}
    for row in compiled["relations"]:
        relation_types[row["relationType"]] = relation_types.get(row["relationType"], 0) + 1
    assert relation_types == {
        "CONTAINS_CHAPTER": 2,
        "BELONGS_TO": 3,
        "CONTAINS": 3,
        "PREREQUISITE": 2,
        "RELATED": 1,
    }
    # 任务 ID 从配置的基数连续分配，互不重叠
    chapter_ids = [row["id"] for row in compiled["chapters"]]
    point_ids = [row["id"] for row in compiled["knowledgePoints"]]
    relation_ids = [row["id"] for row in compiled["relations"]]
    assert chapter_ids == [9900001, 9900009, 9900010]
    assert len(point_ids) == 6 and len(set(point_ids)) == 6
    assert relation_ids == list(range(9920001, 9920001 + 11))


def test_minimal_course_renders_valid_package(tmp_path):
    source = _sample_source()
    artifacts = pipe.sync_artifacts(source, root=tmp_path, apply=True, generated_at="2026-12-17T00:00:00Z")
    assert "batchOpsManifest" in artifacts["changed"]
    package_dir = Path(artifacts["packageDir"])
    report = kg_pkg.validate_package(package_dir)
    assert report["ok"], report["errors"]
    assert report["counts"]["knowledgePoints"] == 6
    batch_manifest = json.loads(Path(artifacts["manifestPath"]).read_text(encoding="utf-8"))
    assert batch_manifest["courses"][0]["code"] == "TS101"
    assert batch_manifest["courses"][0]["description"] == source["course"]["description"]


def test_sync_artifacts_is_idempotent_and_reports_only_real_changes(tmp_path):
    source = _sample_source()
    first = pipe.sync_artifacts(source, root=tmp_path, apply=True, generated_at="2026-12-17T00:00:00Z")
    assert first["changed"]
    second = pipe.sync_artifacts(source, root=tmp_path, apply=True, generated_at="2026-12-18T00:00:00Z")
    assert second["changed"] == []
    modified = copy.deepcopy(source)
    modified["chapters"][0]["sections"][0]["points"][0]["description"] = "修改后的释义。"
    third = pipe.sync_artifacts(modified, root=tmp_path, apply=False, generated_at="2026-12-18T00:00:00Z")
    assert third["changed"] == ["knowledge-points.json", "manifest.json"]


def test_explicit_empty_prereq_removes_sequential_chain():
    source = _sample_source()
    source["chapters"][0]["sections"][0]["prereq"] = []
    compiled = tpl.compile_source(source)
    prereq_rows = [row for row in compiled["relations"] if row["relationType"] == "PREREQUISITE"]
    # 仅剩跨节先修 甲概念 -> 丙原理
    assert len(prereq_rows) == 1
    assert prereq_rows[0]["strength"] == 0.75


def test_validation_rejects_unknown_leaf_and_duplicate_names():
    source = _sample_source()
    source["related"] = [["甲概念", "不存在的知识点"]]
    errors = tpl.validate_source(source)
    assert any("未知叶子" in message for message in errors)
    duplicated = _sample_source()
    duplicated["chapters"][0]["sections"][1]["points"][0]["name"] = "甲概念"
    errors = tpl.validate_source(duplicated)
    assert any("叶子知识点名称重复" in message for message in errors)


def test_validation_rejects_unknown_point_type_and_bad_prereq_index():
    source = _sample_source()
    source["chapters"][0]["sections"][0]["points"][0]["type"] = "UNKNOWN"
    source["chapters"][0]["sections"][0]["prereq"] = [[0, 5]]
    errors = tpl.validate_source(source)
    assert any("type 未知" in message for message in errors)
    assert any("下标越界" in message for message in errors)


def test_duplicate_relation_triple_is_rejected_at_compile():
    source = _sample_source()
    # 节内默认顺序链已有 甲概念 -> 乙技能；跨节先修再写同一对 → 三元组重复
    source["prerequisites"] = [["甲概念", "乙技能"]]
    with pytest.raises(tpl.TemplateError) as excinfo:
        tpl.compile_source(source)
    assert "关系三元组重复" in str(excinfo.value)


def test_overlapping_id_ranges_are_rejected_at_compile():
    source = _sample_source()
    source["ids"]["sectionPoint"] = 9910001  # 与 chapterPoint 区间重叠
    with pytest.raises(tpl.TemplateError) as excinfo:
        tpl.compile_source(source)
    assert "ID 区间重叠" in str(excinfo.value)


# ---------------------------------------------------------------------------
# 数据包导出泛化：课程 ID 参数化，不再写死 4178
# ---------------------------------------------------------------------------
def _fake_export_rows(sql: str, **connection):
    assert connection["database"] == "ai_course_platform"
    if "FROM courses" in sql:
        return [
            {
                "id": 4343,
                "name": "数据结构",
                "code": "DS202",
                "description": "课程简介文本",
                "credits": 4.0,
                "semester": "2026-2027-1",
                "year": 2026,
                "status": "ACTIVE",
                "approvalStatus": "APPROVED",
                "category": "计算机",
                "difficulty": "中等",
                "questionPracticeEnabled": 1,
            }
        ]
    if "FROM course_chapters" in sql:
        return [
            {
                "id": 880001,
                "courseId": 4343,
                "parentId": None,
                "title": "第1章 绪论",
                "content": "章节正文",
                "orderIndex": 1,
                "duration": 3600,
                "isPublished": True,
            }
        ]
    if "FROM knowledge_points" in sql:
        return [
            {
                "id": 880101,
                "courseId": 4343,
                "name": "第1章 绪论",
                "description": "章节正文",
                "parentId": None,
                "difficultyLevel": None,
                "importance": 10,
                "estimatedTime": 45,
                "pointType": "CHAPTER",
                "orderIndex": 1,
            },
            {
                "id": 880201,
                "courseId": 4343,
                "name": "数据与数据元素",
                "description": "数据元素是数据的基本单位。",
                "parentId": 880101,
                "difficultyLevel": None,
                "importance": 6,
                "estimatedTime": 10,
                "pointType": "CONCEPT",
                "orderIndex": 1,
            },
        ]
    if "FROM knowledge_point_relations" in sql:
        return [
            {
                "id": 880301,
                "sourceId": 880101,
                "targetId": 880201,
                "relationType": "CONTAINS",
                "rawRelationType": "包含",
                "isQuarantined": False,
                "strength": 1.0,
                "description": "「第1章 绪论」包含知识点「数据与数据元素」",
            }
        ]
    if "FROM chapter_knowledge_points" in sql:
        return [{"chapterId": 880001, "knowledgePointId": 880101}]
    raise AssertionError(f"unexpected SQL: {sql[:80]}")


def test_export_package_is_parameterised_by_course_id(tmp_path, monkeypatch):
    seen_sql: list[str] = []

    def fake_query(sql: str, **connection):
        seen_sql.append(sql)
        return _fake_export_rows(sql, **connection)

    monkeypatch.setattr(kg_pkg, "_query_json_rows", fake_query)
    output = tmp_path / "ds-export-4343"
    result = kg_pkg.export_package(
        output,
        course_id=4343,
        mysql="mysql",
        host="127.0.0.1",
        port=3306,
        user="root",
        database="ai_course_platform",
        password=None,
        generated_at="2026-12-17T00:00:00Z",
    )
    assert result["ok"]
    assert all("4178" not in sql for sql in seen_sql)
    assert any("id = 4343" in sql for sql in seen_sql)
    assert any("course_id = 4343" in sql for sql in seen_sql)
    manifest = json.loads((output / "manifest.json").read_text(encoding="utf-8"))
    assert manifest["package"] == "ds-export-4343"
    assert manifest["source"]["courseId"] == 4343
    assert manifest["source"]["courseCode"] == "DS202"
    readme = (output / "README.md").read_text(encoding="utf-8")
    assert "课程编号 4343" in readme and "4178" not in readme


def test_export_with_non_default_course_requires_explicit_output(capsys):
    code = kg_pkg.main(["export", "--course-id", "4343"])
    assert code == 2
    assert "--output" in capsys.readouterr().err


def test_legacy_script_reexports_package_api():
    legacy_path = ROOT / "tools" / "course" / "knowledge-graph-demo-data.py"
    spec = importlib.util.spec_from_file_location("legacy_kg_demo", legacy_path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    assert module.validate_package(DS_PACKAGE)["ok"]
    assert module._normalise_key("TeacherId") == "teacherid"
    assert module.DEFAULT_PACKAGE == kg_pkg.DEFAULT_PACKAGE
    assert module.SOURCE_COURSE_ID == 4178