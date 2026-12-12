# -*- coding: utf-8 -*-
"""只读盘点、课程/章节/资源/教学班差异计划。"""
from __future__ import annotations

from datetime import datetime, timezone
from typing import Any, Dict, List, Optional, Sequence, Tuple

from .client import ApiClient
from .common import BatchError, data_list
from .manifest import manifest_digest


def fetch_paged(client: ApiClient, path: str, page_size: int = 200) -> List[Dict[str, Any]]:
    out: List[Dict[str, Any]] = []
    page = 1
    while True:
        response = client.get(path, {"page": page, "size": page_size})
        rows = data_list(response)
        out.extend(rows)
        data = response.get("data")
        total = data.get("total") if isinstance(data, dict) else None
        if len(rows) < page_size or (isinstance(total, int) and len(out) >= total):
            break
        page += 1
        if page > 100:  # 防御：异常接口不应让脚本无限翻页
            raise BatchError(f"分页超过 100 页仍未结束：{path}")
    return out


def flatten_chapter_tree(nodes: Sequence[Dict[str, Any]]) -> List[Dict[str, Any]]:
    """章节接口返回嵌套 children 树；批量工具需要扁平列表做标题/ID 匹配。"""
    out: List[Dict[str, Any]] = []
    for node in nodes:
        if not isinstance(node, dict):
            continue
        out.append(node)
        children = node.get("children")
        if isinstance(children, list):
            out.extend(flatten_chapter_tree(children))
    return out
    page = 1
    while True:
        response = client.get(path, {"page": page, "size": page_size})
        rows = data_list(response)
        out.extend(rows)
        data = response.get("data")
        total = data.get("total") if isinstance(data, dict) else None
        if len(rows) < page_size or (isinstance(total, int) and len(out) >= total):
            break
        page += 1
        if page > 100:  # 防御：异常接口不应让脚本无限翻页
            raise BatchError(f"分页超过 100 页仍未结束：{path}")
    return out


def collect_remote_state(client: ApiClient) -> Dict[str, Any]:
    courses = fetch_paged(client, "/teacher/courses")
    definitions = data_list(client.get("/course-definitions"))
    semesters = data_list(client.get("/common/semesters"))
    chapters: Dict[int, List[Dict[str, Any]]] = {}
    resources: Dict[int, List[Dict[str, Any]]] = {}
    classes: Dict[int, List[Dict[str, Any]]] = {}
    for course in courses:
        cid = course.get("id")
        if cid is None:
            continue
        cid = int(cid)
        chapters[cid] = flatten_chapter_tree(data_list(client.get(f"/chapters/course/{cid}")))
        resources[cid] = data_list(client.get(f"/resources/course/{cid}"))
        classes[cid] = data_list(client.get(f"/teaching-classes/course/{cid}"))
    return {
        "courses": courses,
        "definitions": definitions,
        "semesters": semesters,
        "chapters": chapters,
        "resources": resources,
        "classes": classes,
    }


def _find_definition(course: Dict[str, Any], definitions: Sequence[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
    did = course.get("definitionId")
    if did is not None:
        for item in definitions:
            if int(item.get("id") or 0) == int(did):
                return item
        return None
    code = course.get("definitionCode")
    if code:
        matched = [x for x in definitions if str(x.get("code") or "").strip() == code]
        if matched:
            return matched[0]
    return None


def _find_existing_course(course: Dict[str, Any], definition: Optional[Dict[str, Any]],
                          semester_id: Optional[int], courses: Sequence[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
    target_definition = int(definition["id"]) if definition and definition.get("id") is not None else course.get("definitionId")
    code = str(course.get("code") or (definition.get("code") if definition else "") or "").strip()
    for existing in courses:
        if semester_id is not None and existing.get("semesterId") is not None:
            if int(existing["semesterId"]) != int(semester_id):
                continue
        if target_definition is not None and existing.get("definitionId") is not None:
            if int(existing["definitionId"]) == int(target_definition):
                return existing
        elif code and str(existing.get("code") or "").strip() == code:
            return existing
    return None


def _existing_chapter_by_title(chapters: Sequence[Dict[str, Any]], title: str) -> Optional[Dict[str, Any]]:
    for chapter in chapters:
        if str(chapter.get("title") or "").strip() == title:
            return chapter
    return None


def ordered_chapters(chapters: Sequence[Dict[str, Any]]) -> List[Dict[str, Any]]:
    """父先于子输出；清单校验阶段已拒绝环，缺失父也已在 plan 中报错。"""
    by_title = {c["title"]: c for c in chapters}
    out: List[Dict[str, Any]] = []
    done: set[str] = set()

    def visit(chapter: Dict[str, Any]) -> None:
        title = chapter["title"]
        if title in done:
            return
        parent = by_title.get(chapter.get("parentTitle") or "")
        if parent is not None and parent is not chapter:
            visit(parent)
        if title not in done:
            done.add(title)
            out.append(chapter)

    for chapter in chapters:
        visit(chapter)
    return out


def _chapter_diff(plan_chapter: Dict[str, Any], existing: Dict[str, Any],
                  existing_by_id: Dict[int, Dict[str, Any]]) -> bool:
    if str(existing.get("content") or "") != plan_chapter["content"]:
        return True
    if bool(existing.get("isPublished", True)) != bool(plan_chapter["isPublished"]):
        return True
    if plan_chapter.get("orderIndex") is not None and existing.get("orderIndex") is not None:
        if int(existing["orderIndex"]) != int(plan_chapter["orderIndex"]):
            return True
    parent_id = existing.get("parentId")
    existing_parent_title = None
    if parent_id not in (None, 0, "0"):
        parent = existing_by_id.get(int(parent_id))
        existing_parent_title = str(parent.get("title") or "").strip() if parent else None
    return existing_parent_title != (plan_chapter.get("parentTitle") or None)


def _resource_key(file_name: str, chapter_id: Optional[int]) -> Tuple[str, Optional[int]]:
    return (str(file_name or "").strip(),
            int(chapter_id) if chapter_id not in (None, "", 0, "0") else None)


def build_plan(manifest: Dict[str, Any], remote: Dict[str, Any],
               manifest_path: Any) -> Dict[str, Any]:
    errors: List[str] = []
    warnings: List[str] = []
    definitions = remote.get("definitions", [])
    semesters = remote.get("semesters", [])
    active_semesters = [s for s in semesters if str(s.get("status") or "").upper() == "ACTIVE"]
    course_plans: List[Dict[str, Any]] = []

    for course in manifest.get("courses", []):
        label = course.get("key") or course.get("code") or "course"
        definition = _find_definition(course, definitions)
        if course.get("definitionId") is not None and definition is None:
            errors.append(f"{label}: definitionId={course['definitionId']} 不存在或不可见")
        if course.get("definitionCode") and definition is None:
            errors.append(f"{label}: definitionCode={course['definitionCode']} 不存在或不可见")
        if definition is None and not (course.get("code") and course.get("name")):
            errors.append(f"{label}: 无法解析课程定义，且未提供 code/name")
            continue
        if definition is None:
            warnings.append(f"{label}: 未命中课程库定义，将由服务端按 code/name 生成兼容定义")

        semester_id = course.get("semesterId")
        if semester_id is None:
            semester = active_semesters[0] if active_semesters else None
            if semester is None:
                errors.append(f"{label}: 未指定 semesterId，且没有 ACTIVE 学期")
                continue
            semester_id = int(semester["id"])
        else:
            semester = next((s for s in semesters if int(s.get("id") or 0) == int(semester_id)), None)
            if semester is None:
                errors.append(f"{label}: semesterId={semester_id} 不存在")
                continue

        existing_course = _find_existing_course(course, definition, semester_id, remote.get("courses", []))
        course_id = int(existing_course["id"]) if existing_course and existing_course.get("id") is not None else None
        course_action = "SKIP" if existing_course else "CREATE"
        if not existing_course and course.get("code") and any(
                str(c.get("code") or "").strip() == str(course.get("code") or "").strip()
                for c in remote.get("courses", [])):
            warnings.append(f"{label}: 同学期已有同 code 课程，但 definition/semester 不同；将尝试创建")

        existing_chapters = list(remote.get("chapters", {}).get(course_id, [])) if course_id else []
        existing_by_id = {int(c["id"]): c for c in existing_chapters if c.get("id") is not None}
        chapter_plans: List[Dict[str, Any]] = []
        for chapter in course.get("chapters", []):
            existing = _existing_chapter_by_title(existing_chapters, chapter["title"])
            action = "CREATE"
            if existing:
                action = "UPDATE" if _chapter_diff(chapter, existing, existing_by_id) else "SKIP"
            chapter_plans.append({
                **chapter,
                "action": action,
                "existingId": int(existing["id"]) if existing and existing.get("id") is not None else None,
                "parentId": None,
            })

        existing_resources = list(remote.get("resources", {}).get(course_id, [])) if course_id else []
        by_chapter_title = {c["title"]: c.get("id") for c in existing_chapters}
        resource_keys = {_resource_key(r.get("fileName"), r.get("chapterId")) for r in existing_resources}
        corpus_plans: List[Dict[str, Any]] = []
        for material in course.get("corpus", []):
            chapter_id = by_chapter_title.get(material["chapterTitle"]) if material.get("chapterTitle") else None
            key = _resource_key(material["fileName"], chapter_id)
            action = "SKIP" if key in resource_keys else "UPLOAD"
            corpus_plans.append({**material, "action": action, "chapterId": chapter_id})

        existing_classes = list(remote.get("classes", {}).get(course_id, [])) if course_id else []
        class_plans: List[Dict[str, Any]] = []
        for cls in course.get("classes", []):
            existing = next((c for c in existing_classes if str(c.get("code") or "").strip() == cls["code"]), None)
            class_plans.append({
                **cls,
                "action": "SKIP" if existing else "CREATE",
                "existingId": int(existing["id"]) if existing and existing.get("id") is not None else None,
            })
            if cls.get("rosterAdminClassId") and existing:
                warnings.append(f"{label}/{cls['code']}: 名单来源将在 apply 前按 roster/candidates 复核")

        changed = course_action != "SKIP" or any(
            c["action"] in {"CREATE", "UPDATE"} for c in chapter_plans
        ) or any(c["action"] == "UPLOAD" for c in corpus_plans)
        course_plans.append({
            "key": course["key"],
            "courseId": course_id,
            "courseAction": course_action,
            "definitionId": int(definition["id"]) if definition and definition.get("id") is not None else course.get("definitionId"),
            "definitionCode": str(definition.get("code") or "").strip() if definition else course.get("definitionCode"),
            "definitionName": str(definition.get("name") or "").strip() if definition else course.get("name"),
            "semesterId": int(semester_id),
            "semesterName": str(semester.get("name") or "").strip() if semester else None,
            "code": course.get("code") or (definition.get("code") if definition else None),
            "name": course.get("name") or (definition.get("name") if definition else None),
            "description": course.get("description") or "",
            "credits": course.get("credits"),
            "category": course.get("category") or "",
            "difficulty": course.get("difficulty") or "",
            "plannedSections": course.get("plannedSections"),
            "enrollmentType": course.get("enrollmentType"),
            "maxStudents": course.get("maxStudents"),
            "chapters": chapter_plans,
            "corpus": corpus_plans,
            "classes": class_plans,
            "buildAction": "BUILD" if changed else "VERIFY_ONLY",
            "warnings": [],
        })

    # 章节父标题 → 运行期 parentId 的解析表；新建章节按清单顺序（父先于子）写入。
    for cp in course_plans:
        title_to_plan = {c["title"]: c for c in cp["chapters"]}
        for chapter in cp["chapters"]:
            parent_title = chapter.get("parentTitle")
            if parent_title:
                parent = title_to_plan.get(parent_title)
                if parent is None:
                    errors.append(f"{cp['key']}: 父章节未解析：{chapter['title']} -> {parent_title}")
                elif parent is chapter:
                    errors.append(f"{cp['key']}: 父章节指向自身：{chapter['title']}")

    summary = {
        "courses": len(course_plans),
        "courseCreate": sum(1 for c in course_plans if c["courseAction"] == "CREATE"),
        "courseSkip": sum(1 for c in course_plans if c["courseAction"] == "SKIP"),
        "chapterCreate": sum(1 for c in course_plans for x in c["chapters"] if x["action"] == "CREATE"),
        "chapterUpdate": sum(1 for c in course_plans for x in c["chapters"] if x["action"] == "UPDATE"),
        "chapterSkip": sum(1 for c in course_plans for x in c["chapters"] if x["action"] == "SKIP"),
        "corpusUpload": sum(1 for c in course_plans for x in c["corpus"] if x["action"] == "UPLOAD"),
        "corpusSkip": sum(1 for c in course_plans for x in c["corpus"] if x["action"] == "SKIP"),
        "classCreate": sum(1 for c in course_plans for x in c["classes"] if x["action"] == "CREATE"),
        "classSkip": sum(1 for c in course_plans for x in c["classes"] if x["action"] == "SKIP"),
        "build": sum(1 for c in course_plans if c["buildAction"] == "BUILD"),
        "errors": len(errors),
        "warnings": len(warnings),
    }
    return {
        "version": 1,
        "mode": "PLAN",
        "manifest": str(manifest_path),
        "digest": manifest_digest(manifest),
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "summary": summary,
        "errors": errors,
        "warnings": warnings,
        "courses": course_plans,
    }
