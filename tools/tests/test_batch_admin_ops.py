# -*- coding: utf-8 -*-
"""SC-06 管理员批处理残余 CLI 纯函数测试。"""
from __future__ import annotations

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("batch_admin_ops", ROOT / "tools/ops/batch-admin-ops.py")
batch = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(batch)


def test_normalize_and_requests_cover_three_ops():
    manifest, errors = batch.normalize_manifest({
        "teacherTransfers": [{"courseId": 4178, "teacherId": 7}],
        "autoWithdraw": [{"courseId": 4178}],
        "recycleDefinitions": [{"definitionId": 12}],
    })
    assert errors == []
    assert manifest["recycleDefinitions"] == [12]
    reqs = batch.build_requests(manifest)
    assert [r["path"] for r in reqs] == [
        "/admin/batch/course-teacher",
        "/admin/batch/enrollments/auto-withdraw",
        "/admin/batch/course-definitions/recycle",
    ]


def test_invalid_transfer_reports_error():
    _, errors = batch.normalize_manifest({"teacherTransfers": [{"courseId": 1}]})
    assert any("teacherId" in e for e in errors)


def test_empty_manifest_rejected():
    _, errors = batch.normalize_manifest({})
    assert errors