#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""SC-06 批量运维工具的纯函数与执行链路测试。"""
from __future__ import annotations

import importlib.util
import json
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("batch_ops_cli", ROOT / "tools" / "ops" / "batch-ops.py")
batch = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(batch)


def _manifest(tmp_path: Path, payload: dict) -> tuple[dict, Path]:
    path = tmp_path / "manifest.json"
    path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    raw, manifest_path = batch.load_manifest(str(path))
    manifest, errors, warnings = batch.normalize_manifest(raw, manifest_path)
    assert errors == [], errors
    return manifest, manifest_path


def _file(tmp_path: Path, name: str, text: str = "demo") -> Path:
    path = tmp_path / name
    path.write_text(text, encoding="utf-8")
    return path


def _base_manifest(tmp_path: Path) -> dict:
    material = _file(tmp_path, "ch1.pdf", "pdf")
    return {
        "version": 1,
        "courses": [{
            "key": "cn-2027",
            "definitionId": 1,
            "semesterId": 2,
            "chapters": [
                {"title": "第1章 概述", "content": "正文", "orderIndex": 1, "isPublished": True},
                {"title": "1.1 分层", "content": "子正文", "parentTitle": "第1章 概述",
                 "orderIndex": 2, "isPublished": True},
            ],
            "corpus": [{"path": str(material), "chapterTitle": "第1章 概述", "description": "讲义"}],
            "classes": [{"name": "计网1班", "code": "CN-01", "capacity": 60,
                         "rosterAdminClassId": 12}],
        }],
    }


def test_manifest_rejects_missing_file_and_parent_cycle(tmp_path: Path):
    path = tmp_path / "bad.json"
    path.write_text(json.dumps({
        "version": 1,
        "courses": [{
            "key": "bad",
            "definitionId": 1,
            "semesterId": 2,
            "chapters": [
                {"title": "A", "parentTitle": "B"},
                {"title": "B", "parentTitle": "A"},
            ],
            "corpus": [{"path": "missing.pdf"}],
        }],
    }, ensure_ascii=False), encoding="utf-8")
    raw, manifest_path = batch.load_manifest(str(path))
    _, errors, _ = batch.normalize_manifest(raw, manifest_path)
    joined = "\n".join(errors)
    assert "文件不存在" in joined
    assert "父链存在环" in joined


def test_ordered_chapters_parent_first():
    chapters = [
        {"title": "child", "parentTitle": "root"},
        {"title": "root", "parentTitle": None},
        {"title": "grand", "parentTitle": "child"},
    ]
    assert [c["title"] for c in batch.ordered_chapters(chapters)] == ["root", "child", "grand"]


def test_flatten_chapter_tree_recurses_children():
    tree = [{"id": 1, "title": "root", "children": [
        {"id": 2, "title": "child", "children": [{"id": 3, "title": "grand", "children": []}]}
    ]}]
    flat = batch.flatten_chapter_tree(tree)
    assert [(c["id"], c["title"]) for c in flat] == [(1, "root"), (2, "child"), (3, "grand")]


def test_plan_marks_create_update_skip_and_build(tmp_path: Path):
    manifest, manifest_path = _manifest(tmp_path, _base_manifest(tmp_path))
    remote = {
        "courses": [{"id": 4178, "definitionId": 1, "semesterId": 2, "code": "CN202",
                     "name": "计算机网络"}],
        "definitions": [{"id": 1, "code": "CN202", "name": "计算机网络"}],
        "semesters": [{"id": 2, "name": "2026-2027-1", "status": "ACTIVE"}],
        "chapters": {4178: [
            {"id": 10, "title": "第1章 概述", "content": "旧正文", "parentId": 0,
             "orderIndex": 1, "isPublished": True},
        ]},
        "resources": {4178: []},
        "classes": {4178: []},
    }
    plan = batch.build_plan(manifest, remote, manifest_path)

    assert plan["errors"] == []
    assert plan["summary"]["courseCreate"] == 0
    assert plan["summary"]["chapterCreate"] == 1
    assert plan["summary"]["chapterUpdate"] == 1
    assert plan["summary"]["corpusUpload"] == 1
    assert plan["summary"]["classCreate"] == 1
    assert plan["summary"]["build"] == 1
    cp = plan["courses"][0]
    assert cp["courseId"] == 4178
    assert cp["chapters"][0]["action"] == "UPDATE"
    assert cp["chapters"][1]["action"] == "CREATE"


def test_plan_new_course_resolves_definition_fields(tmp_path: Path):
    manifest, manifest_path = _manifest(tmp_path, _base_manifest(tmp_path))
    remote = {
        "courses": [],
        "definitions": [{"id": 1, "code": "CN202", "name": "计算机网络"}],
        "semesters": [{"id": 2, "name": "2026-2027-1", "status": "ACTIVE"}],
        "chapters": {}, "resources": {}, "classes": {},
    }
    plan = batch.build_plan(manifest, remote, manifest_path)

    assert plan["summary"]["courseCreate"] == 1
    cp = plan["courses"][0]
    assert cp["courseAction"] == "CREATE"
    assert cp["code"] == "CN202"
    assert cp["name"] == "计算机网络"
    assert cp["buildAction"] == "BUILD"


class FakeClient:
    base_url = "http://fake/api"

    def __init__(self):
        self.calls = []
        self.resources = []
        self.classes = []
        self.chapters = []
        self.course_created = None
        self.lifecycle = {
            "mode": "ENGINE", "candidates": 4, "stale": [], "missing": [], "unmanaged": 0,
        }

    def get(self, path, params=None):
        self.calls.append(("GET", path))
        if path == "/teacher/courses":
            return {"data": {"records": [{"id": 4178, "definitionId": 1, "semesterId": 2,
                                          "code": "CN202", "name": "计算机网络"}], "total": 1}}
        if path == "/course-definitions":
            return {"data": [{"id": 1, "code": "CN202", "name": "计算机网络"}]}
        if path == "/common/semesters":
            return {"data": [{"id": 2, "name": "2026-2027-1", "status": "ACTIVE"}]}
        if path == "/chapters/course/4178":
            return {"data": self.chapters}
        if path == "/resources/course/4178":
            return {"data": self.resources}
        if path == "/teaching-classes/course/4178":
            return {"data": self.classes}
        if path == "/rag/course/4178/lifecycle":
            return {"data": self.lifecycle}
        raise AssertionError(path)

    def post(self, path, body=None, params=None):
        self.calls.append(("POST", path, body, params))
        if path == "/teacher/courses":
            self.course_created = body
            return {"data": {"id": 5001}}
        if path == "/teacher/courses/4178/chapters":
            cid = 101 + len(self.chapters)
            self.chapters.append({"id": cid, "title": body["title"], "content": body.get("content"),
                                  "parentId": body.get("parentId"), "orderIndex": body.get("orderIndex"),
                                  "isPublished": body.get("isPublished")})
            return {"data": {"id": cid}}
        if path == "/teaching-classes":
            cid = 301 + len(self.classes)
            self.classes.append({"id": cid, "code": body["code"], "name": body["name"]})
            return {"data": {"id": cid}}
        if path == "/teaching-classes/301/roster/import":
            return {"data": {"added": 2, "removed": 0, "skipped": 0}}
        if path == "/rag/course/4178/build":
            return {"data": {"mode": "ENGINE", "total": 4, "added": 4, "removed": 0, "stale": 0}}
        raise AssertionError(path)

    def put(self, path, body=None):
        self.calls.append(("PUT", path, body))
        return {"data": {}}

    def upload(self, path, file_path, params=None):
        self.calls.append(("UPLOAD", path, file_path.name, params))
        self.resources.append({"id": 701, "fileName": file_path.name,
                               "chapterId": params.get("chapterId")})
        return {"data": {"id": 701}}


def test_manifest_errors_are_blocking_not_warnings(tmp_path: Path):
    plan = {"errors": [], "warnings": [], "summary": {"errors": 0, "warnings": 0}}
    merged = batch.merge_manifest_issues(plan, ["课程定义不存在"], ["普通提醒"])
    assert merged["errors"] == ["课程定义不存在"]
    assert merged["warnings"] == ["普通提醒"]
    assert merged["summary"] == {"errors": 1, "warnings": 1}
    with pytest.raises(batch.BatchError):
        batch.apply_plan(FakeClient(), merged, tmp_path / "ledger.json")


def test_apply_executes_in_order_and_writes_ledger(tmp_path: Path):
    manifest, manifest_path = _manifest(tmp_path, _base_manifest(tmp_path))
    client = FakeClient()
    remote = batch.collect_remote_state(client)
    plan = batch.build_plan(manifest, remote, manifest_path)
    ledger_path = tmp_path / "ledger.json"

    ledger = batch.apply_plan(client, plan, ledger_path)

    kinds = [a["kind"] for a in ledger["actions"]]
    assert kinds == ["chapter_create", "chapter_create", "resource_create",
                     "class_create", "roster_import", "build"]
    assert ledger["status"] == "SUCCESS"
    assert ledger_path.exists()
    # 父章节必须先于子章节创建，且子章节拿到父 ID
    child_payload = [call for call in client.calls if call[0] == "POST"
                     and call[1] == "/teacher/courses/4178/chapters"][1][2]
    assert child_payload["parentId"] == 101


def test_apply_skips_existing_course_and_already_present_resource(tmp_path: Path):
    manifest, manifest_path = _manifest(tmp_path, _base_manifest(tmp_path))
    client = FakeClient()
    client.chapters = [
        {"id": 10, "title": "第1章 概述", "content": "正文", "parentId": 0,
         "orderIndex": 1, "isPublished": True},
        {"id": 11, "title": "1.1 分层", "content": "子正文", "parentId": 10,
         "orderIndex": 2, "isPublished": True},
    ]
    client.resources = [{"id": 700, "fileName": "ch1.pdf", "chapterId": 10}]
    remote = batch.collect_remote_state(client)
    plan = batch.build_plan(manifest, remote, manifest_path)

    assert plan["summary"]["chapterCreate"] == 0
    assert plan["summary"]["chapterUpdate"] == 0
    assert plan["summary"]["corpusUpload"] == 0
    ledger = batch.apply_plan(client, plan, tmp_path / "ledger.json")
    # 只有教学班、名单动作；不重复上传/建章节，语料未变不重建
    assert [a["kind"] for a in ledger["actions"]] == ["class_create", "roster_import"]


def test_plan_after_apply_is_idempotent(tmp_path: Path):
    manifest, manifest_path = _manifest(tmp_path, _base_manifest(tmp_path))
    client = FakeClient()
    remote = batch.collect_remote_state(client)
    plan = batch.build_plan(manifest, remote, manifest_path)
    batch.apply_plan(client, plan, tmp_path / "ledger.json")

    remote2 = batch.collect_remote_state(client)
    plan2 = batch.build_plan(manifest, remote2, manifest_path)
    assert plan2["summary"]["courseCreate"] == 0
    assert plan2["summary"]["chapterCreate"] == 0
    assert plan2["summary"]["chapterUpdate"] == 0
    assert plan2["summary"]["corpusUpload"] == 0
    assert plan2["summary"]["classCreate"] == 0
    assert plan2["summary"]["build"] == 0

    verified = batch.verify_manifest(client, manifest, plan2)
    assert verified["summary"]["failed"] == 0, verified


def test_rollback_reverse_order_and_marks_roster_manual(tmp_path: Path):
    client = FakeClient()
    ledger = {
        "runId": "r1",
        "actions": [
            {"kind": "course_create", "id": 5001, "code": "CN202"},
            {"kind": "chapter_create", "id": 101, "courseId": 5001, "title": "第1章"},
            {"kind": "resource_create", "id": 701, "courseId": 5001, "fileName": "ch1.pdf"},
            {"kind": "class_create", "id": 301, "courseId": 5001, "code": "CN-01"},
            {"kind": "roster_import", "classId": 301, "courseId": 5001,
             "adminClassId": 12, "added": 2},
        ],
    }

    def delete(path, params=None):
        client.calls.append(("DELETE", path))
        if path == "/teaching-classes/301":
            raise batch.ApiError("DELETE", path, 409, 409, "教学班仍有成员")
        if path == "/teacher/courses/5001":
            raise batch.ApiError("DELETE", path, 409, 409, "课程仍有关联数据")
        return {"data": {}}

    client.delete = delete
    result = batch.rollback_ledger(client, ledger)

    assert result["summary"]["manual"] == 3  # 名单、教学班、课程
    assert result["summary"]["failed"] == 0
    assert result["results"][0]["kind"] == "roster_import"
    assert result["results"][0]["status"] == "MANUAL"


def test_rollback_dry_run_never_calls_delete(tmp_path: Path):
    client = FakeClient()
    ledger = {"runId": "r2", "actions": [{"kind": "resource_create", "id": 701, "courseId": 1}]}
    result = batch.rollback_ledger(client, ledger, dry_run=True)
    assert result["results"][0]["status"] == "WOULD_DELETE"
    assert not [c for c in client.calls if c[0] == "DELETE"]
