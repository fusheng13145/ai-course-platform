# -*- coding: utf-8 -*-
"""多课程建图流水线：课程源 → 建课 → 图谱数据包 → 导入 → 图谱同步 → 语料重建 → 汇总校验。

三种运行姿态（只读/写入分离）：

- ``plan``：只读。编译到临时目录校验 + 质量门禁 + 远端课程/审批/教学班盘点 +
  batch-ops 计划 + 导入预检（课程已存在时）；不写文件、不写库、不改远端状态。
- ``apply``：按步骤写入（需显式确认）：写数据包与建课清单 → 建课（复用 batch-ops）
  → 管理员审批 → 激活默认教学班 → 导入 MySQL → 同步图谱引擎 → 重建课程语料
  → 最终 verify。任一步失败即停并给出已完成步骤；重跑幂等（每步先读现状再决定动作）。
- ``verify``：只读汇总校验：数据包与课程源一致、离线校验与质量门禁、课程/审批/教学班、
  MySQL 计数、引擎子图计数、语料生命周期（stale=0 / missing=0 / 索引受管数=候选数）。

凭据只从参数或环境变量读取，不写入报告。
"""
from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
import uuid
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable, Iterator

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.course import package as pkg  # noqa: E402
from tools.course import template as tpl  # noqa: E402

STATUS_OK = "OK"
STATUS_SKIP = "SKIP"
STATUS_WOULD = "WOULD"
STATUS_FAIL = "FAIL"

QUALITY_SCRIPT = ROOT / "tools" / "db" / "kg-quality-report.py"
AUDIT_SUBDIR = Path("data") / "kg-audit"
DEFAULT_ENGINE_URL = "http://127.0.0.1:8600"
DEFAULT_BASE_URL = "http://127.0.0.1:8080/api"

CONTENT_FILES = (
    "course.json",
    "chapters.json",
    "knowledge-points.json",
    "relations.json",
    "chapter-points.json",
    "README.md",
)


class PipelineError(RuntimeError):
    """流水线前置条件或外部依赖不满足。"""


def _now() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _step(step_id: str, step_status: str, message: str, **details: Any) -> dict[str, Any]:
    return {"id": step_id, "status": step_status, "message": message, "details": details}


# ---------------------------------------------------------------------------
# 课程源 → 磁盘产物（数据包 + 建课清单）
# ---------------------------------------------------------------------------
def artifact_paths(source: dict[str, Any], root: Path = ROOT) -> dict[str, Path]:
    package_name = str(source["packageName"])
    course_code = str(source["course"]["code"])
    return {
        "packageDir": root / "tools" / "course" / "fixtures" / "knowledge-graph" / package_name,
        "manifestPath": root / "tools" / "course" / "fixtures" / "course-manifests" / f"{source['key']}-{course_code}.json",
        "auditDir": root / AUDIT_SUBDIR / package_name,
    }


def sync_artifacts(
    source: dict[str, Any],
    *,
    root: Path = ROOT,
    apply: bool = False,
    generated_at: str | None = None,
) -> dict[str, Any]:
    """把课程源编译到磁盘产物；返回变更清单（apply=False 时只比较不写）。"""
    compiled = tpl.compile_source(source)
    files = tpl.render_package_files(source, compiled, generated_at=generated_at)
    manifest_bytes = tpl.render_batch_ops_bytes(source)
    paths = artifact_paths(source, root)
    package_dir: Path = paths["packageDir"]
    manifest_path: Path = paths["manifestPath"]

    changed_content: list[str] = []
    for name in CONTENT_FILES:
        target = package_dir / name
        if not target.is_file() or target.read_bytes() != files[name]:
            changed_content.append(name)
    manifest_file = package_dir / "manifest.json"
    # manifest 的 files 哈希只覆盖内容文件；内容未变时不重写，避免 generatedAt 噪声
    rewrite_manifest = bool(changed_content) or not manifest_file.is_file()
    changed = list(changed_content)
    if rewrite_manifest:
        changed.append("manifest.json")
    batch_changed = not manifest_path.is_file() or manifest_path.read_bytes() != manifest_bytes
    if batch_changed:
        changed.append("batchOpsManifest")

    if apply and changed:
        package_dir.mkdir(parents=True, exist_ok=True)
        for name in changed_content:
            (package_dir / name).write_bytes(files[name])
        if rewrite_manifest:
            (package_dir / "manifest.json").write_bytes(files["manifest.json"])
        if batch_changed:
            manifest_path.parent.mkdir(parents=True, exist_ok=True)
            manifest_path.write_bytes(manifest_bytes)

    return {
        "compiled": compiled,
        "files": files,
        "changed": changed,
        "packageChanged": bool(changed),
        "packageDir": str(package_dir),
        "manifestPath": str(manifest_path),
        "auditDir": str(paths["auditDir"]),
    }


@contextmanager
def _temp_package(source: dict[str, Any], files: dict[str, bytes]) -> Iterator[Path]:
    with tempfile.TemporaryDirectory() as tmp:
        pkg_dir = Path(tmp) / str(source["packageName"])
        pkg_dir.mkdir(parents=True)
        for name, data in files.items():
            (pkg_dir / name).write_bytes(data)
        yield pkg_dir


def _quality_gate(pkg_dir: Path, audit_dir: Path, *, no_write: bool) -> dict[str, Any]:
    command = [
        sys.executable,
        str(QUALITY_SCRIPT),
        "--package",
        str(pkg_dir),
        "--out-dir",
        str(audit_dir),
    ]
    if no_write:
        command.append("--no-write")
    proc = subprocess.run(
        command,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        check=False,
    )
    stdout = proc.stdout or ""
    stderr = proc.stderr or ""
    match = re.search(r"门禁\s*:\s*(PASS|FAIL)\s+P0=(\d+)\s+P1=(\d+)\s+P2=(\d+)", stdout)
    gate = match.group(1) if match else None
    counts = (
        {"P0": int(match.group(2)), "P1": int(match.group(3)), "P2": int(match.group(4))}
        if match
        else None
    )
    passed = proc.returncode == 0 and gate == "PASS"
    return {
        "passed": passed,
        "exitCode": proc.returncode,
        "gate": gate,
        "counts": counts,
        "stdoutTail": stdout.strip().splitlines()[-6:],
        "stderrTail": stderr.strip().splitlines()[-3:],
    }


# ---------------------------------------------------------------------------
# 远端只读盘点
# ---------------------------------------------------------------------------
def default_client_factory(base_url: str, username: str, password: str) -> Any:
    from tools.ops.batch_ops.client import ApiClient

    client = ApiClient(base_url)
    client.login(username, password)
    return client


def _find_course(
    client: Any, code: str, semester_id: int
) -> tuple[dict[str, Any] | None, list[dict[str, Any]]]:
    from tools.ops.batch_ops.planning import fetch_paged

    courses = fetch_paged(client, "/teacher/courses")
    target = code.strip().upper()
    matches = [c for c in courses if str(c.get("code") or "").strip().upper() == target]
    if not matches:
        return None, courses
    same_semester = [
        c
        for c in matches
        if c.get("semesterId") is not None and int(c["semesterId"]) == int(semester_id)
    ]
    return (same_semester or matches)[0], courses


def _course_detail(client: Any, course_id: int) -> dict[str, Any]:
    from tools.ops.batch_ops.common import data_obj

    data = data_obj(client.get(f"/teacher/courses/{course_id}"))
    if not isinstance(data, dict):
        raise PipelineError(f"读取课程详情失败：courseId={course_id}")
    return data


def _course_classes(client: Any, course_id: int) -> list[dict[str, Any]]:
    from tools.ops.batch_ops.common import data_list

    return data_list(client.get(f"/teaching-classes/course/{course_id}"))


def _engine_graph(engine_url: str, course_id: int, timeout: int = 15) -> dict[str, Any]:
    url = f"{engine_url.rstrip('/')}/api/v1/graph/course/{course_id}"
    try:
        with urllib.request.urlopen(url, timeout=timeout) as response:
            payload = json.loads(response.read().decode("utf-8", "replace"))
    except (urllib.error.URLError, TimeoutError, OSError, json.JSONDecodeError) as exc:
        raise PipelineError(f"图谱引擎不可达（{url}）：{exc}") from exc
    if not isinstance(payload, dict):
        raise PipelineError(f"图谱引擎返回非对象：{url}")
    return payload


# ---------------------------------------------------------------------------
# plan
# ---------------------------------------------------------------------------
def run_plan(
    source_path: Path,
    *,
    teacher_client: Any,
    engine_url: str = DEFAULT_ENGINE_URL,
    mysql: dict[str, Any] | None = None,
    root: Path = ROOT,
) -> dict[str, Any]:
    steps: list[dict[str, Any]] = []
    source = tpl.load_source(source_path)
    errors = tpl.validate_source(source)
    if errors:
        steps.append(_step("source", STATUS_FAIL, "课程源校验失败", errors=errors))
        return _report("plan", source_path, None, steps, "PLAN_BLOCKED")
    steps.append(_step("source", STATUS_OK, "课程源合法", key=source["key"]))

    artifacts = sync_artifacts(source, root=root, apply=False)
    compiled = artifacts["compiled"]
    changed = artifacts["changed"]
    steps.append(
        _step(
            "compile",
            STATUS_WOULD if changed else STATUS_SKIP,
            ("磁盘产物将更新：" + ", ".join(changed)) if changed else "磁盘产物已与课程源一致",
            changed=changed,
            packageDir=artifacts["packageDir"],
            manifestPath=artifacts["manifestPath"],
            stats=compiled["stats"],
        )
    )

    with _temp_package(source, artifacts["files"]) as tmp_pkg:
        report = pkg.validate_package(tmp_pkg)
        if not report["ok"]:
            steps.append(_step("validate", STATUS_FAIL, "编译产物未通过数据包校验", errors=report["errors"]))
            return _report("plan", source_path, artifacts, steps, "PLAN_BLOCKED")
        steps.append(_step("validate", STATUS_OK, "编译产物通过数据包校验", counts=report["counts"]))

        quality = _quality_gate(tmp_pkg, Path(artifacts["auditDir"]), no_write=True)
        steps.append(
            _step(
                "quality",
                STATUS_OK if quality["passed"] else STATUS_FAIL,
                "质量门禁通过" if quality["passed"] else "质量门禁未通过",
                exitCode=quality["exitCode"],
                gate=quality["gate"],
                counts=quality["counts"],
                stdoutTail=quality["stdoutTail"],
            )
        )

        course_code = str(source["course"]["code"])
        semester_id = int(source["bringup"]["semesterId"])
        course, _ = _find_course(teacher_client, course_code, semester_id)
        course_id = int(course["id"]) if course and course.get("id") is not None else None

        if course_id is None:
            from tools.ops.batch_ops import manifest as manifest_mod
            from tools.ops.batch_ops.planning import build_plan, collect_remote_state

            manifest_path = Path(artifacts["manifestPath"])
            raw_manifest = tpl.render_batch_ops_manifest(source)
            norm, norm_errors, norm_warnings = manifest_mod.normalize_manifest(
                raw_manifest, manifest_path
            )
            remote = collect_remote_state(teacher_client)
            batch_plan = build_plan(norm, remote, manifest_path)
            plan_errors = norm_errors + list(batch_plan["errors"])
            steps.append(
                _step(
                    "remote",
                    STATUS_FAIL if plan_errors else STATUS_WOULD,
                    "建课计划存在错误"
                    if plan_errors
                    else "课程不存在，apply 将创建课程、审批并激活默认教学班",
                    exists=False,
                    courseCode=course_code,
                    approveRequired=True,
                    batchPlan={
                        "summary": batch_plan["summary"],
                        "errors": plan_errors,
                        "warnings": norm_warnings + list(batch_plan["warnings"]),
                    },
                )
            )
        else:
            detail = _course_detail(teacher_client, course_id)
            classes = _course_classes(teacher_client, course_id)
            active = [c for c in classes if str(c.get("status") or "").upper() == "ACTIVE"]
            approval = str(detail.get("approvalStatus") or "").upper()
            steps.append(
                _step(
                    "remote",
                    STATUS_OK,
                    "课程已存在",
                    exists=True,
                    courseId=course_id,
                    approvalStatus=approval,
                    status=detail.get("status"),
                    approveRequired=approval != "APPROVED",
                    activateRequired=not active,
                    classCount=len(classes),
                    activeClassCount=len(active),
                )
            )
            if mysql is None:
                steps.append(_step("importPreflight", STATUS_SKIP, "未提供 MySQL 连接参数，跳过导入预检"))
            else:
                try:
                    preflight = pkg.import_package(tmp_pkg, course_id, False, **mysql)
                    conflicts = preflight.get("conflicts") or []
                    steps.append(
                        _step(
                            "importPreflight",
                            STATUS_OK if not conflicts else STATUS_FAIL,
                            "导入预检无冲突" if not conflicts else f"导入预检发现 {len(conflicts)} 个冲突",
                            conflicts=conflicts,
                            existingCounts=preflight.get("existingCounts"),
                            packageCounts=preflight.get("packageCounts"),
                        )
                    )
                except Exception as exc:  # noqa: BLE001 - 预检失败要原样回报
                    steps.append(_step("importPreflight", STATUS_FAIL, f"导入预检失败：{exc}"))

    return _report("plan", source_path, artifacts, steps, _verdict(steps, "PLAN_READY"))


# ---------------------------------------------------------------------------
# apply
# ---------------------------------------------------------------------------
def run_apply(
    source_path: Path,
    *,
    teacher_client: Any,
    admin_credentials: tuple[str, str] | None = None,
    engine_url: str = DEFAULT_ENGINE_URL,
    mysql: dict[str, Any] | None = None,
    root: Path = ROOT,
    base_url: str = DEFAULT_BASE_URL,
    client_factory: Callable[[str, str, str], Any] | None = None,
) -> dict[str, Any]:
    from tools.ops.batch_ops import execute as batch_execute
    from tools.ops.batch_ops import manifest as manifest_mod
    from tools.ops.batch_ops.common import data_obj
    from tools.ops.batch_ops.planning import build_plan, collect_remote_state

    steps: list[dict[str, Any]] = []
    source = tpl.load_source(source_path)
    errors = tpl.validate_source(source)
    if errors:
        steps.append(_step("source", STATUS_FAIL, "课程源校验失败", errors=errors))
        return _report("apply", source_path, None, steps, "APPLY_FAILED")
    steps.append(_step("source", STATUS_OK, "课程源合法", key=source["key"]))

    artifacts = sync_artifacts(source, root=root, apply=True)
    steps.append(
        _step(
            "compile",
            STATUS_OK if artifacts["changed"] else STATUS_SKIP,
            ("已写入：" + ", ".join(artifacts["changed"]))
            if artifacts["changed"]
            else "磁盘产物已是最新",
            changed=artifacts["changed"],
            packageDir=artifacts["packageDir"],
            manifestPath=artifacts["manifestPath"],
        )
    )

    package_dir = Path(artifacts["packageDir"])
    report = pkg.validate_package(package_dir)
    if not report["ok"]:
        steps.append(_step("validate", STATUS_FAIL, "数据包校验失败", errors=report["errors"]))
        return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")
    counts = report["counts"]
    steps.append(_step("validate", STATUS_OK, "数据包校验通过", counts=counts))

    quality = _quality_gate(package_dir, Path(artifacts["auditDir"]), no_write=False)
    if not quality["passed"]:
        steps.append(_step("quality", STATUS_FAIL, "质量门禁未通过", **quality))
        return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")
    steps.append(
        _step(
            "quality",
            STATUS_OK,
            "质量门禁通过",
            gate=quality["gate"],
            counts=quality["counts"],
            auditDir=artifacts["auditDir"],
        )
    )

    course_code = str(source["course"]["code"])
    semester_id = int(source["bringup"]["semesterId"])
    course, _ = _find_course(teacher_client, course_code, semester_id)
    course_id = int(course["id"]) if course and course.get("id") is not None else None

    if course_id is None:
        try:
            manifest_path = Path(artifacts["manifestPath"])
            raw_manifest = tpl.render_batch_ops_manifest(source)
            norm, norm_errors, _warnings = manifest_mod.normalize_manifest(raw_manifest, manifest_path)
            if norm_errors:
                raise PipelineError("建课清单不合法：" + "；".join(norm_errors))
            remote = collect_remote_state(teacher_client)
            batch_plan = build_plan(norm, remote, manifest_path)
            if batch_plan["errors"]:
                raise PipelineError("建课计划存在错误：" + "；".join(batch_plan["errors"]))
            run_id = datetime.now().strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:6]
            ledger_path = (
                root
                / "logs"
                / "course-pipeline"
                / f"{source['key']}-{course_code}-ledger-{run_id}.json"
            )
            ledger = batch_execute.apply_plan(teacher_client, batch_plan, ledger_path)
            created = [
                action for action in ledger.get("actions", []) if action.get("kind") == "course_create"
            ]
            if created:
                course_id = int(created[0]["id"])
            else:
                found, _ = _find_course(teacher_client, course_code, semester_id)
                course_id = int(found["id"]) if found and found.get("id") is not None else None
            if course_id is None:
                raise PipelineError("建课完成但未能解析新课程 ID")
            steps.append(
                _step(
                    "create",
                    STATUS_OK,
                    f"已创建课程 {course_code}（courseId={course_id}）",
                    courseId=course_id,
                    ledger=str(ledger_path),
                )
            )
        except Exception as exc:  # noqa: BLE001 - 失败要保留步骤上下文
            steps.append(_step("create", STATUS_FAIL, f"建课失败：{exc}"))
            return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")
    else:
        steps.append(
            _step("create", STATUS_SKIP, f"课程已存在（courseId={course_id}）", courseId=course_id)
        )

    try:
        detail = _course_detail(teacher_client, course_id)
        approval = str(detail.get("approvalStatus") or "").upper()
        if approval == "APPROVED":
            steps.append(_step("approve", STATUS_SKIP, "课程已审批通过", approvalStatus=approval))
        else:
            if not admin_credentials:
                raise PipelineError(
                    "课程待审批，但未提供管理员账号（--admin-username/--admin-password）"
                )
            factory = client_factory or default_client_factory
            admin_client = factory(base_url, admin_credentials[0], admin_credentials[1])
            admin_client.post(f"/courses/{course_id}/approve")
            detail = _course_detail(teacher_client, course_id)
            approval = str(detail.get("approvalStatus") or "").upper()
            if approval != "APPROVED":
                raise PipelineError(f"审批后状态仍为 {approval or '(空)'}")
            steps.append(
                _step(
                    "approve",
                    STATUS_OK,
                    "管理员已审批通过",
                    approvalStatus=approval,
                    approvedBy=detail.get("approvedBy"),
                )
            )
    except Exception as exc:  # noqa: BLE001
        steps.append(_step("approve", STATUS_FAIL, f"审批失败：{exc}"))
        return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")

    try:
        classes = _course_classes(teacher_client, course_id)
        active = [c for c in classes if str(c.get("status") or "").upper() == "ACTIVE"]
        if not classes:
            raise PipelineError("课程没有任何教学班（审批后默认班未生成）")
        if active:
            steps.append(
                _step(
                    "activateClass",
                    STATUS_SKIP,
                    f"已有 {len(active)} 个 ACTIVE 教学班",
                    classCount=len(classes),
                    activeClassCount=len(active),
                )
            )
        else:
            target = classes[0]
            teacher_client.patch(f"/teaching-classes/{int(target['id'])}", {"status": "ACTIVE"})
            classes = _course_classes(teacher_client, course_id)
            active = [c for c in classes if str(c.get("status") or "").upper() == "ACTIVE"]
            if not active:
                raise PipelineError("激活后仍无 ACTIVE 教学班")
            steps.append(
                _step(
                    "activateClass",
                    STATUS_OK,
                    f"已激活教学班 {target.get('code') or target.get('name')}（id={target['id']}）",
                    classCount=len(classes),
                    activeClassCount=len(active),
                    warnings=["存在多个未激活教学班，仅激活了第一个"] if len(classes) > 1 else [],
                )
            )
    except Exception as exc:  # noqa: BLE001
        steps.append(_step("activateClass", STATUS_FAIL, f"激活教学班失败：{exc}"))
        return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")

    if mysql is None:
        steps.append(_step("import", STATUS_FAIL, "缺少 MySQL 连接参数，无法导入数据包"))
        return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")
    try:
        imported = pkg.import_package(package_dir, course_id, True, **mysql)
        if not imported.get("countsMatch"):
            raise PipelineError("导入后计数与数据包不一致")
        steps.append(
            _step(
                "import",
                STATUS_OK,
                "数据包已导入 MySQL",
                beforeCounts=imported.get("existingCounts"),
                afterCounts=imported.get("afterCounts"),
            )
        )
    except Exception as exc:  # noqa: BLE001
        steps.append(_step("import", STATUS_FAIL, f"导入 MySQL 失败：{exc}"))
        return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")

    try:
        ingest_response = teacher_client.post("/knowledge/ingest", params={"courseId": course_id})
        ingest = data_obj(ingest_response) or {}
        mode = str(ingest.get("mode") or "").upper()
        if mode != "ENGINE":
            raise PipelineError(f"图谱同步未走引擎：mode={mode or '(空)'} note={ingest.get('note')}")
        if ingest.get("syncedNodes") != counts["knowledgePoints"]:
            raise PipelineError(
                f"引擎节点数不一致：syncedNodes={ingest.get('syncedNodes')} != 包 {counts['knowledgePoints']}"
            )
        if ingest.get("syncedRelations") != counts["relations"]:
            raise PipelineError(
                f"引擎关系数不一致：syncedRelations={ingest.get('syncedRelations')} != 包 {counts['relations']}"
            )
        graph = _engine_graph(engine_url, course_id)
        nodes = graph.get("nodes") or []
        edges = graph.get("edges") or []
        if len(nodes) != counts["knowledgePoints"] or len(edges) != counts["relations"]:
            raise PipelineError(
                f"引擎图谱计数不一致：nodes={len(nodes)}/{counts['knowledgePoints']} "
                f"edges={len(edges)}/{counts['relations']}"
            )
        steps.append(
            _step(
                "syncGraph",
                STATUS_OK,
                "MySQL 快照已同步到图谱引擎",
                mode=mode,
                syncedNodes=ingest.get("syncedNodes"),
                syncedRelations=ingest.get("syncedRelations"),
                engineNodes=len(nodes),
                engineEdges=len(edges),
            )
        )
    except Exception as exc:  # noqa: BLE001
        steps.append(_step("syncGraph", STATUS_FAIL, f"图谱同步失败：{exc}"))
        return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")

    try:
        build_response = teacher_client.post(f"/rag/course/{course_id}/build")
        build = data_obj(build_response) or {}
        if str(build.get("mode") or "").upper() == "UNAVAILABLE" or build.get("code") == 503:
            raise PipelineError(f"语料重建不可用：{build.get('note') or ''}")
        lifecycle = data_obj(teacher_client.get(f"/rag/course/{course_id}/lifecycle")) or {}
        problems = _lifecycle_problems(lifecycle, counts["chapters"])
        if problems:
            raise PipelineError("语料生命周期异常：" + "；".join(problems))
        steps.append(
            _step(
                "rebuildCorpus",
                STATUS_OK,
                "课程语料已重建且生命周期一致",
                build={
                    "total": build.get("total"),
                    "added": build.get("added"),
                    "updated": build.get("updated"),
                    "skipped": build.get("skipped"),
                    "removed": build.get("removed"),
                    "mode": build.get("mode"),
                },
                lifecycle={
                    "totalCandidates": lifecycle.get("totalCandidates"),
                    "indexedManaged": lifecycle.get("indexedManaged"),
                    "stale": len(lifecycle.get("stale") or []),
                    "missing": len(lifecycle.get("missing") or []),
                },
            )
        )
    except Exception as exc:  # noqa: BLE001
        steps.append(_step("rebuildCorpus", STATUS_FAIL, f"语料重建失败：{exc}"))
        return _report("apply", source_path, artifacts, steps, "APPLY_FAILED")

    verify_report = run_verify(
        source_path,
        teacher_client=teacher_client,
        engine_url=engine_url,
        mysql=mysql,
        root=root,
    )
    steps.extend({**item, "id": f"verify.{item['id']}"} for item in verify_report["steps"])
    verdict = "APPLY_OK" if verify_report["verdict"] == "VERIFY_OK" else "APPLY_FAILED"
    return _report("apply", source_path, artifacts, steps, verdict, courseId=course_id)


def _lifecycle_problems(lifecycle: dict[str, Any], chapter_count: int) -> list[str]:
    problems: list[str] = []
    if str(lifecycle.get("mode") or "").upper() != "ENGINE":
        problems.append(f"lifecycle.mode={lifecycle.get('mode') or '(空)'}（期望 ENGINE）")
        return problems
    stale = lifecycle.get("stale") or []
    missing = lifecycle.get("missing") or []
    if stale:
        problems.append(f"stale={len(stale)}")
    if missing:
        problems.append(f"missing={len(missing)}")
    indexed = lifecycle.get("indexedManaged")
    candidates = lifecycle.get("totalCandidates")
    if not isinstance(indexed, int) or not isinstance(candidates, int):
        problems.append("indexedManaged/totalCandidates 缺失")
    else:
        if indexed != candidates:
            problems.append(f"indexedManaged={indexed} != totalCandidates={candidates}")
        expected_min = chapter_count + 1  # 课程简介 1 篇 + 已发布章节
        if candidates < expected_min:
            problems.append(f"totalCandidates={candidates} < 期望下限 {expected_min}")
    return problems


# ---------------------------------------------------------------------------
# verify
# ---------------------------------------------------------------------------
def run_verify(
    source_path: Path,
    *,
    teacher_client: Any,
    engine_url: str = DEFAULT_ENGINE_URL,
    mysql: dict[str, Any] | None = None,
    root: Path = ROOT,
) -> dict[str, Any]:
    from tools.ops.batch_ops.common import data_obj

    steps: list[dict[str, Any]] = []
    source = tpl.load_source(source_path)
    errors = tpl.validate_source(source)
    if errors:
        steps.append(_step("source", STATUS_FAIL, "课程源校验失败", errors=errors))
        return _report("verify", source_path, None, steps, "VERIFY_FAILED")
    steps.append(_step("source", STATUS_OK, "课程源合法", key=source["key"]))

    artifacts = sync_artifacts(source, root=root, apply=False)
    changed = artifacts["changed"]
    if changed:
        steps.append(
            _step(
                "artifacts",
                STATUS_FAIL,
                "磁盘数据包与课程源不一致（请先执行 pipeline apply 或 compile）：" + ", ".join(changed),
                changed=changed,
            )
        )
    else:
        steps.append(_step("artifacts", STATUS_OK, "磁盘数据包与课程源一致"))

    package_dir = Path(artifacts["packageDir"])
    report = pkg.validate_package(package_dir)
    if not report["ok"]:
        steps.append(_step("validate", STATUS_FAIL, "数据包校验失败", errors=report["errors"]))
        return _report("verify", source_path, artifacts, steps, "VERIFY_FAILED")
    counts = report["counts"]
    steps.append(_step("validate", STATUS_OK, "数据包校验通过", counts=counts))

    quality = _quality_gate(package_dir, Path(artifacts["auditDir"]), no_write=True)
    steps.append(
        _step(
            "quality",
            STATUS_OK if quality["passed"] else STATUS_FAIL,
            "质量门禁通过" if quality["passed"] else "质量门禁未通过",
            exitCode=quality["exitCode"],
            gate=quality["gate"],
            counts=quality["counts"],
        )
    )

    course_code = str(source["course"]["code"])
    semester_id = int(source["bringup"]["semesterId"])
    course, _ = _find_course(teacher_client, course_code, semester_id)
    if course is None or course.get("id") is None:
        steps.append(_step("course", STATUS_FAIL, f"未找到课程 {course_code}"))
        return _report("verify", source_path, artifacts, steps, "VERIFY_FAILED")
    course_id = int(course["id"])
    detail = _course_detail(teacher_client, course_id)
    approval = str(detail.get("approvalStatus") or "").upper()
    status = str(detail.get("status") or "").upper()
    problems: list[str] = []
    if approval != "APPROVED":
        problems.append(f"approvalStatus={approval or '(空)'}")
    if status != "ACTIVE":
        problems.append(f"status={status or '(空)'}")
    steps.append(
        _step(
            "course",
            STATUS_FAIL if problems else STATUS_OK,
            "；".join(problems) if problems else "课程已审批且为 ACTIVE",
            courseId=course_id,
            approvalStatus=approval,
            status=status,
        )
    )

    classes = _course_classes(teacher_client, course_id)
    active = [c for c in classes if str(c.get("status") or "").upper() == "ACTIVE"]
    steps.append(
        _step(
            "classes",
            STATUS_OK if active else STATUS_FAIL,
            f"存在 {len(active)} 个 ACTIVE 教学班" if active else "没有 ACTIVE 教学班",
            classCount=len(classes),
            activeClassCount=len(active),
        )
    )

    if mysql is None:
        steps.append(_step("database", STATUS_SKIP, "未提供 MySQL 连接参数，跳过数据库计数校验"))
    else:
        try:
            db_counts = pkg.database_counts(course_id, **mysql)
            expected = {
                "chapters": counts["chapters"],
                "knowledgePoints": counts["knowledgePoints"],
                "relations": counts["relations"],
                "chapterPoints": counts["chapterPoints"],
            }
            steps.append(
                _step(
                    "database",
                    STATUS_OK if db_counts == expected else STATUS_FAIL,
                    "MySQL 计数与数据包一致"
                    if db_counts == expected
                    else "MySQL 计数与数据包不一致",
                    actual=db_counts,
                    expected=expected,
                )
            )
        except Exception as exc:  # noqa: BLE001
            steps.append(_step("database", STATUS_FAIL, f"读取 MySQL 计数失败：{exc}"))

    try:
        graph = _engine_graph(engine_url, course_id)
        nodes = len(graph.get("nodes") or [])
        edges = len(graph.get("edges") or [])
        ok = nodes == counts["knowledgePoints"] and edges == counts["relations"]
        steps.append(
            _step(
                "graph",
                STATUS_OK if ok else STATUS_FAIL,
                "图谱引擎计数与数据包一致"
                if ok
                else f"图谱引擎计数不一致：nodes={nodes} edges={edges}",
                engineNodes=nodes,
                expectedNodes=counts["knowledgePoints"],
                engineEdges=edges,
                expectedRelations=counts["relations"],
            )
        )
    except Exception as exc:  # noqa: BLE001
        steps.append(_step("graph", STATUS_FAIL, f"读取图谱引擎失败：{exc}"))

    try:
        lifecycle = data_obj(teacher_client.get(f"/rag/course/{course_id}/lifecycle")) or {}
        lifecycle_problems = _lifecycle_problems(lifecycle, counts["chapters"])
        steps.append(
            _step(
                "lifecycle",
                STATUS_FAIL if lifecycle_problems else STATUS_OK,
                "；".join(lifecycle_problems)
                if lifecycle_problems
                else "语料生命周期一致（stale=0 / missing=0）",
                totalCandidates=lifecycle.get("totalCandidates"),
                indexedManaged=lifecycle.get("indexedManaged"),
                corpusVersion=lifecycle.get("corpusVersion"),
            )
        )
    except Exception as exc:  # noqa: BLE001
        steps.append(_step("lifecycle", STATUS_FAIL, f"读取语料生命周期失败：{exc}"))

    return _report(
        "verify", source_path, artifacts, steps, _verdict(steps, "VERIFY_OK"), courseId=course_id
    )


def _verdict(steps: list[dict[str, Any]], ok_value: str) -> str:
    has_fail = any(step["status"] == STATUS_FAIL for step in steps)
    if not has_fail:
        return ok_value
    return "PLAN_BLOCKED" if ok_value == "PLAN_READY" else "VERIFY_FAILED"


def _report(
    mode: str,
    source_path: Path,
    artifacts: dict[str, Any] | None,
    steps: list[dict[str, Any]],
    verdict: str,
    **extra: Any,
) -> dict[str, Any]:
    report: dict[str, Any] = {
        "version": 1,
        "mode": mode,
        "source": str(source_path),
        "verdict": verdict,
        "generatedAt": _now(),
        "steps": steps,
    }
    if artifacts is not None:
        report["packageDir"] = artifacts.get("packageDir")
        report["manifestPath"] = artifacts.get("manifestPath")
    report.update(extra)
    return report


def write_report(report: dict[str, Any], path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def resolve_credentials(
    username: str | None, password: str | None
) -> tuple[str, str] | None:
    user = username or os.environ.get("AI_COURSE_USERNAME")
    pwd = password or os.environ.get("AI_COURSE_PASSWORD")
    if user and pwd:
        return user, pwd
    return None