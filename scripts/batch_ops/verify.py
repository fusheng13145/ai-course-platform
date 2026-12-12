# -*- coding: utf-8 -*-
"""apply 后的只读复查。"""
from __future__ import annotations

from datetime import datetime, timezone
from typing import Any, Dict, List

from .client import ApiClient
from .common import BatchError
from .planning import _find_definition, _find_existing_course, collect_remote_state
from .execute import _assert_lifecycle


def verify_manifest(client: ApiClient, manifest: Dict[str, Any], plan: Dict[str, Any]) -> Dict[str, Any]:
    remote = collect_remote_state(client)
    checks: List[Dict[str, Any]] = []
    for course in manifest.get("courses", []):
        label = course.get("key") or course.get("code") or "course"
        definition = _find_definition(course, remote.get("definitions", []))
        semester_id = course.get("semesterId")
        if semester_id is None:
            active = next((s for s in remote.get("semesters", []) if str(s.get("status") or "").upper() == "ACTIVE"), None)
            semester_id = int(active["id"]) if active else None
        existing = _find_existing_course(course, definition, semester_id, remote.get("courses", []))
        if not existing:
            checks.append({"course": label, "check": "course", "status": "FAIL", "reason": "课程不存在"})
            continue
        cid = int(existing["id"])
        chapters = remote["chapters"].get(cid, [])
        chapter_titles = {str(c.get("title") or "").strip() for c in chapters}
        for chapter in course.get("chapters", []):
            present = chapter["title"] in chapter_titles
            checks.append({
                "course": label, "check": f"chapter:{chapter['title']}",
                "status": "PASS" if present else "FAIL",
                "reason": None if present else "章节不存在",
            })
        resources = remote["resources"].get(cid, [])
        resource_keys = {
            (str(r.get("fileName") or "").strip(),
             int(r["chapterId"]) if r.get("chapterId") not in (None, "", 0, "0") else None)
            for r in resources
        }
        chapter_id_by_title = {str(c.get("title") or "").strip(): int(c["id"])
                               for c in chapters if c.get("id") is not None}
        for material in course.get("corpus", []):
            chapter_id = chapter_id_by_title.get(material["chapterTitle"]) if material.get("chapterTitle") else None
            present = (str(material["fileName"] or "").strip(), chapter_id) in resource_keys
            checks.append({"course": label, "check": f"corpus:{material['fileName']}",
                           "status": "PASS" if present else "FAIL",
                           "reason": None if present else "资源不存在或未绑定正确章节"})
        classes = remote["classes"].get(cid, [])
        class_codes = {str(c.get("code") or "").strip() for c in classes}
        for cls in course.get("classes", []):
            present = cls["code"] in class_codes
            checks.append({"course": label, "check": f"class:{cls['code']}",
                           "status": "PASS" if present else "FAIL",
                           "reason": None if present else "教学班不存在"})
        try:
            lifecycle = _assert_lifecycle(client, cid, label)
            checks.append({"course": label, "check": "corpus-lifecycle", "status": "PASS",
                           "candidates": lifecycle.get("totalCandidates"),
                           "indexedManaged": lifecycle.get("indexedManaged"),
                           "unmanaged": len(lifecycle.get("unmanaged") or [])})
        except BatchError as exc:
            checks.append({"course": label, "check": "corpus-lifecycle", "status": "FAIL",
                           "reason": str(exc)})
    failed = [c for c in checks if c["status"] == "FAIL"]
    return {
        "mode": "VERIFY",
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "summary": {"checks": len(checks), "passed": len(checks) - len(failed), "failed": len(failed)},
        "checks": checks,
        "planDigest": plan.get("digest"),
    }
