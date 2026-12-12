# -*- coding: utf-8 -*-
"""批量写入、ledger 与补偿。"""
from __future__ import annotations

import json
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

from .client import ApiClient
from .common import ApiError, BatchError, data_id, data_list, data_obj
from .planning import flatten_chapter_tree, ordered_chapters


def _course_payload(course_plan: Dict[str, Any]) -> Dict[str, Any]:
    payload = {
        "semesterId": course_plan["semesterId"],
        "code": course_plan.get("code"),
        "name": course_plan.get("name"),
        "description": course_plan.get("description") or "",
        "credits": course_plan.get("credits"),
        "category": course_plan.get("category"),
        "difficulty": course_plan.get("difficulty"),
        "plannedSections": course_plan.get("plannedSections"),
        "enrollmentType": course_plan.get("enrollmentType"),
        "maxStudents": course_plan.get("maxStudents"),
    }
    if course_plan.get("definitionId") is not None:
        payload["definitionId"] = course_plan["definitionId"]
    return {k: v for k, v in payload.items() if v is not None}


def _chapter_payload(chapter: Dict[str, Any], title_to_id: Dict[str, int]) -> Dict[str, Any]:
    parent_title = chapter.get("parentTitle")
    payload = {
        "title": chapter["title"],
        "content": chapter.get("content") or "",
        "orderIndex": chapter.get("orderIndex"),
        "duration": chapter.get("duration"),
        "isPublished": chapter.get("isPublished"),
        "unlockExempt": chapter.get("unlockExempt"),
        "parentId": title_to_id.get(parent_title) if parent_title else None,
    }
    return {k: v for k, v in payload.items() if v is not None}


def _ledger_add(ledger: Dict[str, Any], kind: str, **fields: Any) -> None:
    ledger["actions"].append({"kind": kind, "at": datetime.now(timezone.utc).isoformat(), **fields})


def _save_ledger(path: Path, ledger: Dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(ledger, ensure_ascii=False, indent=2), encoding="utf-8")


def _assert_lifecycle(client: ApiClient, course_id: int, key: str) -> Dict[str, Any]:
    response = client.get(f"/rag/course/{course_id}/lifecycle")
    data = data_obj(response) or {}
    if str(data.get("mode") or "").upper() == "UNAVAILABLE" or data.get("code") == 503:
        raise BatchError(f"课程 {key} 生命周期检查不可用")
    stale = data.get("stale") or []
    missing = data.get("missing") or []
    if not isinstance(stale, list):
        stale = [stale]
    if not isinstance(missing, list):
        missing = [missing]
    if stale or missing:
        raise BatchError(f"课程 {key} 重建后仍有残留：stale={len(stale)} missing={len(missing)}")
    return data


def apply_plan(client: ApiClient, plan: Dict[str, Any], ledger_path: Path) -> Dict[str, Any]:
    if plan["errors"]:
        raise BatchError("计划存在错误，拒绝 apply；请先修正清单")
    ledger: Dict[str, Any] = {
        "version": 1,
        "runId": datetime.now().strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:6],
        "startedAt": datetime.now(timezone.utc).isoformat(),
        "baseUrl": client.base_url,
        "manifest": plan.get("manifest"),
        "digest": plan.get("digest"),
        "actions": [],
        "status": "RUNNING",
    }
    _save_ledger(ledger_path, ledger)

    try:
        for course_plan in plan["courses"]:
            course_id = course_plan.get("courseId")
            if course_plan["courseAction"] == "CREATE":
                response = client.post("/teacher/courses", _course_payload(course_plan))
                course_id = data_id(response, f"创建课程 {course_plan['key']}")
                _ledger_add(ledger, "course_create", id=course_id, code=course_plan.get("code"),
                            key=course_plan["key"])
                _save_ledger(ledger_path, ledger)
            elif not course_id:
                raise BatchError(f"找不到已存在课程：{course_plan['key']}")

            # 章节：父先于子，按清单顺序执行；已存在则按差异决定跳过/更新。
            existing_chapters = flatten_chapter_tree(data_list(client.get(f"/chapters/course/{course_id}")))
            existing_by_id = {int(c["id"]): c for c in existing_chapters if c.get("id") is not None}
            title_to_id = {str(c.get("title") or "").strip(): int(c["id"])
                           for c in existing_chapters if c.get("id") is not None}
            for chapter in ordered_chapters(course_plan["chapters"]):
                existing = next((c for c in existing_chapters
                                 if str(c.get("title") or "").strip() == chapter["title"]), None)
                payload = _chapter_payload(chapter, title_to_id)
                if chapter["action"] == "SKIP" and existing:
                    title_to_id[chapter["title"]] = int(existing["id"])
                    continue
                if existing:
                    before = {k: existing.get(k) for k in ("title", "content", "parentId", "orderIndex",
                                                            "duration", "isPublished", "unlockExempt")}
                    client.put(f"/teacher/courses/{course_id}/chapters/{int(existing['id'])}", payload)
                    _ledger_add(ledger, "chapter_update", id=int(existing["id"]), courseId=course_id,
                                title=chapter["title"], before=before)
                    title_to_id[chapter["title"]] = int(existing["id"])
                else:
                    response = client.post(f"/teacher/courses/{course_id}/chapters", payload)
                    chapter_id = data_id(response, f"创建章节 {chapter['title']}")
                    _ledger_add(ledger, "chapter_create", id=chapter_id, courseId=course_id,
                                title=chapter["title"])
                    title_to_id[chapter["title"]] = chapter_id
                _save_ledger(ledger_path, ledger)
            _save_ledger(ledger_path, ledger)

            # 语料：按 fileName + chapterId 去重；同名不同章节视为不同资源。
            existing_resources = data_list(client.get(f"/resources/course/{course_id}"))
            resource_keys = {
                (str(r.get("fileName") or "").strip(),
                 int(r["chapterId"]) if r.get("chapterId") not in (None, "", 0, "0") else None)
                for r in existing_resources
            }
            for material in course_plan["corpus"]:
                chapter_id = title_to_id.get(material.get("chapterTitle")) if material.get("chapterTitle") else None
                key = (str(material["fileName"] or "").strip(), chapter_id)
                if material["action"] == "SKIP" or key in resource_keys:
                    continue
                response = client.upload("/resources/upload", Path(material["path"]), params={
                    "courseId": course_id,
                    "chapterId": chapter_id,
                    "description": material.get("description") or None,
                })
                resource_id = data_id(response, f"上传语料 {material['fileName']}")
                _ledger_add(ledger, "resource_create", id=resource_id, courseId=course_id,
                            fileName=material["fileName"], chapterTitle=material.get("chapterTitle"))
                _save_ledger(ledger_path, ledger)

            # 教学班 + 行政班名单（批量配权限）；名单导入由服务层幂等处理。
            existing_classes = data_list(client.get(f"/teaching-classes/course/{course_id}"))
            for cls in course_plan["classes"]:
                existing = next((c for c in existing_classes
                                 if str(c.get("code") or "").strip() == cls["code"]), None)
                class_id = int(existing["id"]) if existing and existing.get("id") is not None else None
                if not existing:
                    response = client.post("/teaching-classes", {
                        "courseId": course_id,
                        "name": cls["name"],
                        "code": cls["code"],
                        "capacity": cls["capacity"],
                    })
                    class_id = data_id(response, f"创建教学班 {cls['code']}")
                    _ledger_add(ledger, "class_create", id=class_id, courseId=course_id, code=cls["code"])
                    _save_ledger(ledger_path, ledger)
                if cls.get("rosterAdminClassId"):
                    response = client.post(f"/teaching-classes/{class_id}/roster/import",
                                           params={"adminClassId": cls["rosterAdminClassId"]})
                    result = data_obj(response) or {}
                    _ledger_add(ledger, "roster_import", classId=class_id, courseId=course_id,
                                adminClassId=cls["rosterAdminClassId"],
                                added=result.get("added"), removed=result.get("removed"),
                                skipped=result.get("skipped"), conflicted=result.get("conflicted"))
                    _save_ledger(ledger_path, ledger)

            # 语料重建 + 生命周期复查：stale/missing 非空即失败，避免“写成功但召回脏”。
            if course_plan["buildAction"] == "BUILD":
                response = client.post(f"/rag/course/{course_id}/build")
                build = data_obj(response) or {}
                if str(build.get("mode") or "").upper() == "UNAVAILABLE" or build.get("code") == 503:
                    raise BatchError(f"课程 {course_plan['key']} 重建索引不可用：{build.get('note', '')}")
                _ledger_add(ledger, "build", courseId=course_id, mode=build.get("mode"),
                            total=build.get("total"), added=build.get("added"),
                            removed=build.get("removed"), stale=build.get("stale"))
                _save_ledger(ledger_path, ledger)
            _assert_lifecycle(client, course_id, course_plan["key"])

        ledger["status"] = "SUCCESS"
        ledger["finishedAt"] = datetime.now(timezone.utc).isoformat()
        _save_ledger(ledger_path, ledger)
        return ledger
    except Exception:
        ledger["status"] = "FAILED"
        ledger["failedAt"] = datetime.now(timezone.utc).isoformat()
        _save_ledger(ledger_path, ledger)
        raise


def rollback_ledger(client: ApiClient, ledger: Dict[str, Any], dry_run: bool = False) -> Dict[str, Any]:
    actions = list(ledger.get("actions") or [])
    results: List[Dict[str, Any]] = []
    for action in reversed(actions):
        kind = action.get("kind")
        result = {"kind": kind, "action": action, "status": "SKIPPED"}
        try:
            if kind == "resource_create":
                if dry_run:
                    result["status"] = "WOULD_DELETE"
                else:
                    try:
                        client.delete(f"/resources/{action['id']}")
                        result["status"] = "DELETED"
                    except ApiError as exc:
                        if exc.status == 404:
                            result["status"] = "ALREADY_ABSENT"
                        else:
                            raise
            elif kind == "chapter_create":
                if dry_run:
                    result["status"] = "WOULD_DELETE"
                else:
                    try:
                        client.delete(f"/teacher/courses/{action['courseId']}/chapters/{action['id']}")
                        result["status"] = "DELETED"
                    except ApiError as exc:
                        if exc.status == 404:
                            result["status"] = "ALREADY_ABSENT"
                        else:
                            raise
            elif kind == "chapter_update":
                if dry_run:
                    result["status"] = "WOULD_RESTORE"
                else:
                    before = action.get("before") or {}
                    payload = {k: before.get(k) for k in
                               ("title", "content", "parentId", "orderIndex", "duration",
                                "isPublished", "unlockExempt") if before.get(k) is not None}
                    client.put(f"/teacher/courses/{action['courseId']}/chapters/{action['id']}", payload)
                    result["status"] = "RESTORED"
            elif kind == "class_create":
                if dry_run:
                    result["status"] = "WOULD_DELETE_IF_EMPTY"
                else:
                    try:
                        client.delete(f"/teaching-classes/{action['id']}")
                        result["status"] = "DELETED"
                    except ApiError as exc:
                        if exc.status == 404:
                            result["status"] = "ALREADY_ABSENT"
                        elif exc.status in (400, 409):
                            result["status"] = "MANUAL"
                            result["reason"] = "教学班已有名单，不能自动删除；请人工处理"
                        else:
                            raise
            elif kind == "course_create":
                if dry_run:
                    result["status"] = "WOULD_DELETE"
                else:
                    try:
                        client.delete(f"/teacher/courses/{action['id']}")
                        result["status"] = "DELETED"
                    except ApiError as exc:
                        if exc.status == 404:
                            result["status"] = "ALREADY_ABSENT"
                        elif exc.status in (400, 409):
                            result["status"] = "MANUAL"
                            result["reason"] = "课程仍有关联数据，不能自动删除；请人工处理"
                        else:
                            raise
            elif kind == "roster_import":
                result["status"] = "MANUAL"
                result["reason"] = "名单导入新增了选课记录；当前没有教师代退选接口，需人工处理"
            else:
                result["status"] = "SKIPPED"
        except BatchError as exc:
            result["status"] = "FAILED"
            result["reason"] = str(exc)
        results.append(result)
    manual = [r for r in results if r["status"] == "MANUAL"]
    failed = [r for r in results if r["status"] == "FAILED"]
    return {
        "runId": ledger.get("runId"),
        "dryRun": dry_run,
        "summary": {
            "total": len(results),
            "deleted": sum(1 for r in results if r["status"] in {"DELETED", "WOULD_DELETE"}),
            "restored": sum(1 for r in results if r["status"] in {"RESTORED", "WOULD_RESTORE"}),
            "manual": len(manual),
            "failed": len(failed),
            "skipped": sum(1 for r in results if r["status"] == "SKIPPED"),
        },
        "results": results,
    }
