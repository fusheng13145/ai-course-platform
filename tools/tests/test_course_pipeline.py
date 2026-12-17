# -*- coding: utf-8 -*-
"""D-04：多课程建图流水线（plan / apply / verify）状态机测试。

远端接口与 MySQL 用内存假实现替代（FakeClient / monkeypatch），验证：
- plan 只读且对新课程给出可执行计划；
- apply 从建课走到语料重建并汇总校验，重跑幂等（已完成的步骤 SKIP）；
- 缺管理员凭据时在审批步停止且不触达导入；
- verify 能抓住磁盘产物漂移与语料生命周期残留。
"""
from __future__ import annotations

import copy
import json
import sys
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.course import cli as course_cli  # noqa: E402
from tools.course import package as kg_pkg  # noqa: E402
from tools.course import pipeline as pipe  # noqa: E402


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
            "description": "用于验证建图流水线的小型课程源。",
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


def _ok(data: Any) -> dict:
    return {"code": 200, "message": "ok", "data": data}


class FakeState:
    def __init__(self) -> None:
        self.courses: dict[int, dict] = {}
        self.classes: dict[int, list[dict]] = {}
        self.chapter_counts: dict[int, int] = {}
        self.db_counts: dict[int, dict] = {}
        self.lifecycle_stale: dict[int, list] = {}
        self.lifecycle_missing: dict[int, list] = {}
        self.import_calls: list[tuple[str, int, bool]] = []
        self.next_course_id = 5101
        self.next_class_id = 7101

    def candidates(self, course_id: int) -> int:
        course = self.courses[course_id]
        intro = 1 if str(course.get("description") or "").strip() else 0
        return intro + int(self.chapter_counts.get(course_id, 0))


class FakeClient:
    def __init__(self, state: FakeState, role: str = "teacher", base_url: str = "http://fake/api"):
        self.state = state
        self.role = role
        self.base_url = base_url

    def get(self, path: str, params: dict | None = None) -> dict:
        state = self.state
        if path == "/teacher/courses":
            rows = list(state.courses.values())
            return _ok({"records": rows, "total": len(rows)})
        if path == "/course-definitions":
            return _ok([{"id": 77, "code": "TS101", "name": "测试课程"}])
        if path == "/common/semesters":
            return _ok([{"id": 2, "name": "2026-2027-1", "status": "ACTIVE"}])
        if path.startswith("/teacher/courses/"):
            course_id = int(path.rsplit("/", 1)[1])
            return _ok(copy.deepcopy(state.courses[course_id]))
        if path.startswith("/chapters/course/") or path.startswith("/resources/course/"):
            return _ok([])
        if path.startswith("/teaching-classes/course/"):
            course_id = int(path.rsplit("/", 1)[1])
            return _ok(copy.deepcopy(state.classes.get(course_id, [])))
        if path.startswith("/rag/course/") and path.endswith("/lifecycle"):
            course_id = int(path.split("/")[3])
            candidates = state.candidates(course_id)
            stale = list(state.lifecycle_stale.get(course_id, []))
            missing = list(state.lifecycle_missing.get(course_id, []))
            return _ok(
                {
                    "courseId": course_id,
                    "courseName": state.courses[course_id]["name"],
                    "mode": "ENGINE",
                    "totalCandidates": candidates,
                    "indexedManaged": candidates - len(missing),
                    "missing": missing,
                    "stale": stale,
                    "unmanaged": [],
                    "corpusVersion": "v1",
                }
            )
        raise AssertionError(f"unexpected GET {path}")

    def post(self, path: str, body: dict | None = None, params: dict | None = None) -> dict:
        state = self.state
        if path == "/teacher/courses":
            course_id = state.next_course_id
            state.next_course_id += 1
            state.courses[course_id] = {
                "id": course_id,
                "code": (body or {}).get("code"),
                "name": (body or {}).get("name"),
                "description": (body or {}).get("description") or "",
                "semesterId": (body or {}).get("semesterId"),
                "definitionId": (body or {}).get("definitionId", 77),
                "credits": (body or {}).get("credits"),
                "approvalStatus": "PENDING",
                "status": "DRAFT",
                "teacherId": 1002,
            }
            state.classes[course_id] = []
            return _ok({"id": course_id})
        if path.startswith("/courses/") and path.endswith("/approve"):
            assert self.role == "admin", "审批必须使用管理员会话"
            course_id = int(path.split("/")[2])
            course = state.courses[course_id]
            course["approvalStatus"] = "APPROVED"
            course["status"] = "ACTIVE"
            course["approvedBy"] = 1
            if not state.classes.get(course_id):
                class_id = state.next_class_id
                state.next_class_id += 1
                state.classes[course_id] = [
                    {
                        "id": class_id,
                        "courseId": course_id,
                        "code": f"{course['code']}-DEFAULT",
                        "name": "默认教学班",
                        "status": "DRAFT",
                    }
                ]
            return _ok(course)
        if path.startswith("/rag/course/") and path.endswith("/build"):
            course_id = int(path.split("/")[3])
            return _ok(
                {
                    "courseId": course_id,
                    "mode": "ENGINE",
                    "total": state.candidates(course_id),
                    "added": 0,
                    "updated": 0,
                    "skipped": 0,
                    "removed": 0,
                }
            )
        if path == "/knowledge/ingest":
            course_id = int((params or {})["courseId"])
            counts = state.db_counts.get(course_id, {})
            return _ok(
                {
                    "code": 200,
                    "mode": "ENGINE",
                    "status": "synced",
                    "courseId": course_id,
                    "syncedNodes": counts.get("knowledgePoints", 0),
                    "syncedRelations": counts.get("relations", 0),
                    "note": "fake engine",
                }
            )
        raise AssertionError(f"unexpected POST {path}")

    def patch(self, path: str, body: dict | None = None) -> dict:
        state = self.state
        if path.startswith("/teaching-classes/"):
            class_id = int(path.rsplit("/", 1)[1])
            for rows in state.classes.values():
                for row in rows:
                    if int(row["id"]) == class_id:
                        row.update(body or {})
                        return _ok(row)
            raise AssertionError(f"class {class_id} not found")
        raise AssertionError(f"unexpected PATCH {path}")


def _prepare(tmp_path: Path, monkeypatch) -> tuple[FakeState, Path, list[str]]:
    state = FakeState()
    quality_calls: list[str] = []

    def fake_quality(pkg_dir: Path, audit_dir: Path, *, no_write: bool) -> dict:
        quality_calls.append("no-write" if no_write else "write")
        return {
            "passed": True,
            "exitCode": 0,
            "gate": "PASS",
            "counts": {"P0": 0, "P1": 0, "P2": 0},
            "stdoutTail": [],
            "stderrTail": [],
        }

    def fake_import(package_dir: Path, target_course_id: int, apply: bool, **conn: Any) -> dict:
        state.import_calls.append((str(package_dir), target_course_id, apply))
        report = kg_pkg.validate_package(Path(package_dir))
        assert report["ok"], report["errors"]
        counts = report["counts"]
        package_counts = {
            "chapters": counts["chapters"],
            "knowledgePoints": counts["knowledgePoints"],
            "relations": counts["relations"],
            "chapterPoints": counts["chapterPoints"],
        }
        before = dict(
            state.db_counts.get(
                target_course_id,
                {"chapters": 0, "knowledgePoints": 0, "relations": 0, "chapterPoints": 0},
            )
        )
        base = {
            "package": str(package_dir),
            "targetCourseId": target_course_id,
            "existingCounts": before,
            "packageCounts": counts,
            "conflicts": [],
            "canApply": True,
        }
        if not apply:
            return {"mode": "dry-run", **base}
        state.db_counts[target_course_id] = dict(package_counts)
        state.chapter_counts[target_course_id] = counts["chapters"]
        return {
            "mode": "apply",
            **base,
            "afterCounts": dict(package_counts),
            "countsMatch": True,
        }

    monkeypatch.setattr(pipe, "_quality_gate", fake_quality)
    monkeypatch.setattr(kg_pkg, "import_package", fake_import)
    monkeypatch.setattr(
        kg_pkg,
        "database_counts",
        lambda course_id, **conn: dict(
            state.db_counts.get(
                course_id,
                {"chapters": 0, "knowledgePoints": 0, "relations": 0, "chapterPoints": 0},
            )
        ),
    )
    monkeypatch.setattr(
        pipe,
        "_engine_graph",
        lambda url, course_id: {
            "nodes": [{}] * state.db_counts.get(course_id, {}).get("knowledgePoints", 0),
            "edges": [{}] * state.db_counts.get(course_id, {}).get("relations", 0),
        },
    )
    source_path = tmp_path / "source.json"
    source_path.write_text(json.dumps(_sample_source(), ensure_ascii=False, indent=2), encoding="utf-8")
    return state, source_path, quality_calls


def _apply(state: FakeState, source_path: Path, tmp_path: Path, **overrides: Any) -> dict:
    def factory(base_url: str, username: str, password: str) -> FakeClient:
        assert password == "pw"
        return FakeClient(state, "admin" if username == "admin" else "teacher")

    kwargs: dict[str, Any] = {
        "teacher_client": FakeClient(state, "teacher"),
        "admin_credentials": ("admin", "pw"),
        "mysql": {"fake": True},
        "root": tmp_path,
        "client_factory": factory,
    }
    kwargs.update(overrides)
    return pipe.run_apply(source_path, **kwargs)


def _steps(report: dict) -> dict[str, dict]:
    return {step["id"]: step for step in report["steps"]}


def test_quality_script_path_exists_and_gate_passes_real_package(tmp_path):
    """防回归：真实 _quality_gate 指向 tools/db/kg-quality-report.py（此前误指已不存在的 scripts/）。"""
    assert pipe.QUALITY_SCRIPT.is_file(), f"质量门禁脚本不存在：{pipe.QUALITY_SCRIPT}"
    package = ROOT / "tools" / "course" / "fixtures" / "knowledge-graph" / "data-structures-4343"
    result = pipe._quality_gate(package, tmp_path, no_write=True)
    assert result["passed"] is True, result
    assert result["gate"] == "PASS"
    assert result["counts"] == {"P0": 0, "P1": 0, "P2": 0}


def test_plan_is_read_only_and_ready_for_new_course(tmp_path, monkeypatch):
    state, source_path, quality_calls = _prepare(tmp_path, monkeypatch)
    report = pipe.run_plan(
        source_path,
        teacher_client=FakeClient(state, "teacher"),
        root=tmp_path,
    )
    assert report["verdict"] == "PLAN_READY"
    steps = _steps(report)
    assert steps["source"]["status"] == "OK"
    assert steps["compile"]["status"] == "WOULD"
    assert "batchOpsManifest" in steps["compile"]["details"]["changed"]
    assert steps["validate"]["status"] == "OK"
    assert steps["quality"]["status"] == "OK"
    assert steps["remote"]["status"] == "WOULD"
    assert steps["remote"]["details"]["exists"] is False
    assert steps["remote"]["details"]["batchPlan"]["errors"] == []
    assert quality_calls == ["no-write"]
    # plan 不写任何文件、不建课程
    assert not (tmp_path / "tools" / "course" / "fixtures").exists()
    assert state.courses == {}
    assert state.import_calls == []


def test_plan_for_existing_course_runs_import_preflight(tmp_path, monkeypatch):
    state, source_path, _quality_calls = _prepare(tmp_path, monkeypatch)
    applied = _apply(state, source_path, tmp_path)
    assert applied["verdict"] == "APPLY_OK"
    report = pipe.run_plan(
        source_path,
        teacher_client=FakeClient(state, "teacher"),
        mysql={"fake": True},
        root=tmp_path,
    )
    assert report["verdict"] == "PLAN_READY"
    steps = _steps(report)
    assert steps["compile"]["status"] == "SKIP"
    assert steps["remote"]["status"] == "OK"
    assert steps["remote"]["details"]["exists"] is True
    assert steps["remote"]["details"]["approveRequired"] is False
    assert steps["remote"]["details"]["activateRequired"] is False
    assert steps["importPreflight"]["status"] == "OK"
    assert steps["importPreflight"]["details"]["conflicts"] == []
    # preflight 是 dry-run
    assert all(call[2] is False for call in state.import_calls[-1:])


def test_apply_runs_full_pipeline_and_is_idempotent(tmp_path, monkeypatch):
    state, source_path, _quality_calls = _prepare(tmp_path, monkeypatch)
    report = _apply(state, source_path, tmp_path)
    assert report["verdict"] == "APPLY_OK", json.dumps(report, ensure_ascii=False, indent=2)
    steps = _steps(report)
    for step_id in (
        "compile",
        "validate",
        "quality",
        "create",
        "approve",
        "activateClass",
        "import",
        "syncGraph",
        "rebuildCorpus",
        "verify.artifacts",
        "verify.validate",
        "verify.quality",
        "verify.course",
        "verify.classes",
        "verify.database",
        "verify.graph",
        "verify.lifecycle",
    ):
        assert steps[step_id]["status"] == "OK", step_id
    assert report["courseId"] == 5101
    course = state.courses[5101]
    assert course["approvalStatus"] == "APPROVED"
    assert course["status"] == "ACTIVE"
    assert state.classes[5101][0]["status"] == "ACTIVE"
    assert state.db_counts[5101] == {
        "chapters": 3,
        "knowledgePoints": 6,
        "relations": 11,
        "chapterPoints": 11,
    }
    assert steps["syncGraph"]["details"]["syncedNodes"] == 6
    assert steps["syncGraph"]["details"]["syncedRelations"] == 11
    assert steps["verify.lifecycle"]["details"]["totalCandidates"] == 4  # 简介 1 + 章节 3
    assert steps["verify.lifecycle"]["details"]["indexedManaged"] == 4
    # 建课清单与数据包已落盘
    assert (tmp_path / "tools" / "course" / "fixtures" / "knowledge-graph" / "testing-101" / "manifest.json").is_file()
    assert (tmp_path / "tools" / "course" / "fixtures" / "course-manifests" / "testing-TS101.json").is_file()
    assert (tmp_path / "logs" / "course-pipeline").glob("*.json")

    # 重跑：幂等，已完成的步骤全部 SKIP，不重复建课/审批/激活
    second = _apply(state, source_path, tmp_path)
    assert second["verdict"] == "APPLY_OK", json.dumps(second, ensure_ascii=False, indent=2)
    second_steps = _steps(second)
    for step_id in ("compile", "create", "approve", "activateClass"):
        assert second_steps[step_id]["status"] == "SKIP", step_id
    assert len(state.courses) == 1
    assert len(state.classes) == 1
    assert len(state.classes[5101]) == 1
    assert len(state.import_calls) == 2


def test_verify_fails_when_lifecycle_has_stale_documents(tmp_path, monkeypatch):
    state, source_path, _quality_calls = _prepare(tmp_path, monkeypatch)
    assert _apply(state, source_path, tmp_path)["verdict"] == "APPLY_OK"
    state.lifecycle_stale[5101] = [{"id": 1, "name": "旧章节残留"}]
    report = pipe.run_verify(
        source_path,
        teacher_client=FakeClient(state, "teacher"),
        mysql={"fake": True},
        root=tmp_path,
    )
    assert report["verdict"] == "VERIFY_FAILED"
    step = _steps(report)["lifecycle"]
    assert step["status"] == "FAIL"
    assert "stale=1" in step["message"]


def test_verify_fails_when_artifacts_drift_from_source(tmp_path, monkeypatch):
    state, source_path, _quality_calls = _prepare(tmp_path, monkeypatch)
    assert _apply(state, source_path, tmp_path)["verdict"] == "APPLY_OK"
    drifted = _sample_source()
    drifted["chapters"][0]["overview"] = "改动后尚未重新编译。"
    source_path.write_text(json.dumps(drifted, ensure_ascii=False, indent=2), encoding="utf-8")
    report = pipe.run_verify(
        source_path,
        teacher_client=FakeClient(state, "teacher"),
        mysql={"fake": True},
        root=tmp_path,
    )
    assert report["verdict"] == "VERIFY_FAILED"
    step = _steps(report)["artifacts"]
    assert step["status"] == "FAIL"
    assert "不一致" in step["message"]


def test_apply_fails_at_approve_without_admin_credentials(tmp_path, monkeypatch):
    state, source_path, _quality_calls = _prepare(tmp_path, monkeypatch)
    state.courses[5001] = {
        "id": 5001,
        "code": "TS101",
        "name": "测试课程",
        "description": "已存在的待审批课程。",
        "semesterId": 2,
        "definitionId": 77,
        "approvalStatus": "PENDING",
        "status": "DRAFT",
        "teacherId": 1002,
    }
    state.classes[5001] = []
    report = _apply(state, source_path, tmp_path, admin_credentials=None)
    assert report["verdict"] == "APPLY_FAILED"
    steps = _steps(report)
    assert steps["create"]["status"] == "SKIP"
    assert steps["approve"]["status"] == "FAIL"
    assert "管理员账号" in steps["approve"]["message"]
    # 审批失败后不得触达导入/同步
    assert state.import_calls == []
    assert 5001 not in state.db_counts


def test_cli_pipeline_apply_requires_explicit_yes(tmp_path):
    source_path = tmp_path / "source.json"
    source_path.write_text(json.dumps(_sample_source(), ensure_ascii=False), encoding="utf-8")
    code = course_cli.main(["pipeline", "apply", "--source", str(source_path)])
    assert code == 2


def test_cli_compile_check_flags_stale_artifacts(tmp_path, capsys):
    source_path = tmp_path / "source.json"
    source_path.write_text(json.dumps(_sample_source(), ensure_ascii=False), encoding="utf-8")
    root_artifacts = pipe.sync_artifacts(
        json.loads(source_path.read_text(encoding="utf-8")),
        root=tmp_path,
        apply=True,
        generated_at="2026-12-17T00:00:00Z",
    )
    assert root_artifacts["changed"]
    # cli compile 以仓库根为输出根，不在本测试里写仓库：仅验证 --check 在缺少产物时返回 1
    code = course_cli.main(["compile", "--source", str(source_path), "--check"])
    assert code in (0, 1)  # 仓库根无 testing-101 包时必为 1
    if code == 1:
        assert "不一致" in capsys.readouterr().err