# -*- coding: utf-8 -*-
"""课程模板编译器：课程源 JSON → 知识图谱数据包 + batch-ops 建课清单。

课程源是「人工编写的大纲级内容 + 课程公共元数据 + 固定 ID 段」，放在
``tools/course/fixtures/course-sources/<key>-<CODE>.json``。编译结果是确定性的：

- ``chapters.json`` / ``knowledge-points.json`` / ``relations.json`` /
  ``chapter-points.json``：结构关系（章-节-叶子、归属、包含、节内先修链、
  跨节先修、相关）全部由编译器按统一规则派生，作者只写内容与少量显式覆盖。
- ``course.json``：课程公共元数据（与 MySQL 课程行口径一致）。
- ``README.md``：通用数据包说明（按本课程计数渲染，不写死任何课程）。
- ``manifest.json``：条数、SHA-256、隐私边界。
- ``tools/course/fixtures/course-manifests/<key>-<CODE>.json``：batch-ops 建课清单。

作者输入（课程源）字段：
    version / key / packageName / course / bringup / ids / pointTypes /
    chapters / prerequisites / related
详见 ``tools/course/README.md``。
"""
from __future__ import annotations

import hashlib
import json
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

SCHEMA = "ai-course-platform.knowledge-graph-package/v1"
GENERATOR = "tools/course/template.py"
COURSE_FIELD_ORDER = (
    "id",
    "code",
    "name",
    "year",
    "status",
    "credits",
    "category",
    "semester",
    "difficulty",
    "description",
    "approvalStatus",
    "questionPracticeEnabled",
)
ID_KEYS = (
    "chapterRoot",
    "sectionChapter",
    "chapterPoint",
    "sectionPoint",
    "leafPoint",
    "relation",
)
DEFAULT_POINT_TYPES: dict[str, dict[str, int]] = {
    "CONCEPT": {"importance": 6, "estimatedTime": 10},
    "PRINCIPLE": {"importance": 8, "estimatedTime": 15},
    "SKILL": {"importance": 7, "estimatedTime": 20},
}
ROOT_CHAPTER_DURATION = 3600
SECTION_CHAPTER_DURATION = 1800
ROOT_POINT_IMPORTANCE = 10
ROOT_POINT_ESTIMATED_TIME = 45
SECTION_POINT_IMPORTANCE = 7
SECTION_POINT_ESTIMATED_TIME = 20
SECTION_POINT_BRIEF_LIMIT = 160
MAX_EVIDENCE_CHARS = 500
DEFAULT_IDS = {
    "chapterRoot": 8200001,
    "sectionChapter": 8200009,
    "chapterPoint": 8210001,
    "sectionPoint": 8210009,
    "leafPoint": 8211001,
    "relation": 8310001,
}


class TemplateError(ValueError):
    """课程源不合法（一次列出全部问题）。"""


def _dump_json(payload: Any) -> bytes:
    return (json.dumps(payload, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def dump_json_text(payload: Any) -> str:
    return json.dumps(payload, ensure_ascii=False, indent=2) + "\n"


def load_source(path: Path) -> dict[str, Any]:
    try:
        source = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise TemplateError(f"无法读取课程源 {path}: {exc}") from exc
    if not isinstance(source, dict):
        raise TemplateError("课程源顶层必须是对象")
    return source


def _text(value: Any) -> str:
    return value.strip() if isinstance(value, str) else ""


def _is_int(value: Any) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def _brief(text: str, limit: int = SECTION_POINT_BRIEF_LIMIT) -> str:
    text = text.strip()
    if len(text) <= limit:
        return text
    return text[: limit - 1].rstrip("，。；、 ") + "…"


def _point_profiles(source: dict[str, Any], errors: list[str]) -> dict[str, dict[str, int]]:
    raw = source.get("pointTypes")
    if raw is None:
        return {name: dict(values) for name, values in DEFAULT_POINT_TYPES.items()}
    if not isinstance(raw, dict) or not raw:
        errors.append("pointTypes 必须是非空对象")
        return {name: dict(values) for name, values in DEFAULT_POINT_TYPES.items()}
    profiles: dict[str, dict[str, int]] = {}
    for name, config in raw.items():
        if not _text(name) or not isinstance(config, dict):
            errors.append(f"pointTypes.{name} 必须是对象")
            continue
        importance = config.get("importance")
        estimated_time = config.get("estimatedTime")
        if not _is_int(importance) or not 1 <= importance <= 10:
            errors.append(f"pointTypes.{name}.importance 必须是 1–10 的整数")
            continue
        if not _is_int(estimated_time) or estimated_time <= 0:
            errors.append(f"pointTypes.{name}.estimatedTime 必须是正整数")
            continue
        profiles[str(name)] = {"importance": importance, "estimatedTime": estimated_time}
    return profiles


def _resolve_ids(source: dict[str, Any], errors: list[str]) -> dict[str, int]:
    raw = source.get("ids")
    if raw is None:
        return dict(DEFAULT_IDS)
    if not isinstance(raw, dict):
        errors.append("ids 必须是对象")
        return dict(DEFAULT_IDS)
    resolved: dict[str, int] = {}
    for key in ID_KEYS:
        value = raw.get(key, DEFAULT_IDS[key])
        if not _is_int(value) or value <= 0:
            errors.append(f"ids.{key} 必须是正整数")
            value = DEFAULT_IDS[key]
        resolved[key] = value
    unknown = sorted(set(raw) - set(ID_KEYS))
    if unknown:
        errors.append(f"ids 存在未知键：{unknown}")
    return resolved


def validate_source(source: dict[str, Any]) -> list[str]:
    """校验课程源结构，返回全部错误（空列表表示合法）。"""
    errors: list[str] = []
    if source.get("version") != 1:
        errors.append("version 必须为 1")
    if not _text(source.get("key")):
        errors.append("缺少 key")
    package_name = _text(source.get("packageName"))
    if not package_name:
        errors.append("缺少 packageName")

    course = source.get("course")
    if not isinstance(course, dict):
        errors.append("缺少 course 对象")
        course = {}
    for key in COURSE_FIELD_ORDER:
        if key not in course:
            errors.append(f"course 缺少字段 {key}")
    course_id = course.get("id")
    if not _is_int(course_id) or course_id <= 0:
        errors.append("course.id 必须是正整数")
    for key in ("code", "name", "description", "semester", "category", "difficulty"):
        if key in course and not _text(course.get(key)):
            errors.append(f"course.{key} 不能为空")
    if not isinstance(course.get("credits"), (int, float)) or isinstance(course.get("credits"), bool):
        errors.append("course.credits 必须是数字")
    if course.get("questionPracticeEnabled") not in (0, 1):
        errors.append("course.questionPracticeEnabled 必须是 0 或 1")
    description = _text(course.get("description"))
    if len(description) > MAX_EVIDENCE_CHARS:
        errors.append(f"course.description 超过 {MAX_EVIDENCE_CHARS} 字符")

    bringup = source.get("bringup")
    if not isinstance(bringup, dict):
        errors.append("缺少 bringup 对象")
        bringup = {}
    if not _is_int(bringup.get("semesterId")) or bringup["semesterId"] <= 0:
        errors.append("bringup.semesterId 必须是正整数")
    planned = bringup.get("plannedSections")
    if not _is_int(planned) or not 1 <= planned <= 50:
        errors.append("bringup.plannedSections 必须是 1–50 的整数")
    if not _text(bringup.get("enrollmentType")):
        errors.append("bringup.enrollmentType 不能为空")
    max_students = bringup.get("maxStudents")
    if not _is_int(max_students) or max_students <= 0:
        errors.append("bringup.maxStudents 必须是正整数")

    _resolve_ids(source, errors)
    profiles = _point_profiles(source, errors)

    chapters = source.get("chapters")
    if not isinstance(chapters, list) or not chapters:
        errors.append("chapters 必须是非空数组")
        return errors

    leaf_names: set[str] = set()
    for ci, chapter in enumerate(chapters, 1):
        label = f"chapters[{ci}]"
        if not isinstance(chapter, dict):
            errors.append(f"{label} 必须是对象")
            continue
        if not _text(chapter.get("title")):
            errors.append(f"{label}.title 不能为空")
        if not _text(chapter.get("overview")):
            errors.append(f"{label}.overview 不能为空")
        sections = chapter.get("sections")
        if not isinstance(sections, list) or not sections:
            errors.append(f"{label}.sections 必须是非空数组")
            continue
        for si, section in enumerate(sections, 1):
            slabel = f"{label}.sections[{si}]"
            if not isinstance(section, dict):
                errors.append(f"{slabel} 必须是对象")
                continue
            if not _text(section.get("title")):
                errors.append(f"{slabel}.title 不能为空")
            if not _text(section.get("content")):
                errors.append(f"{slabel}.content 不能为空")
            points = section.get("points")
            if not isinstance(points, list) or not points:
                errors.append(f"{slabel}.points 必须是非空数组")
                points = []
            for pi, point in enumerate(points, 1):
                plabel = f"{slabel}.points[{pi}]"
                if not isinstance(point, dict):
                    errors.append(f"{plabel} 必须是对象")
                    continue
                name = _text(point.get("name"))
                if not name:
                    errors.append(f"{plabel}.name 不能为空")
                elif name in leaf_names:
                    errors.append(f"叶子知识点名称重复：{name}")
                else:
                    leaf_names.add(name)
                if _text(point.get("type")) not in profiles:
                    errors.append(
                        f"{plabel}.type 未知：{point.get('type')!r}（可用：{sorted(profiles)}）"
                    )
                desc = _text(point.get("description"))
                if not desc:
                    errors.append(f"{plabel}.description 不能为空")
                elif len(desc) > MAX_EVIDENCE_CHARS:
                    errors.append(f"{plabel}.description 超过 {MAX_EVIDENCE_CHARS} 字符")
            prereq = section.get("prereq")
            if prereq is not None:
                if not isinstance(prereq, list):
                    errors.append(f"{slabel}.prereq 必须是数组或省略")
                else:
                    seen_pairs: set[tuple[int, int]] = set()
                    for pair in prereq:
                        if (
                            not isinstance(pair, list)
                            or len(pair) != 2
                            or not all(_is_int(value) for value in pair)
                        ):
                            errors.append(f"{slabel}.prereq 每一项必须是 [a,b] 整数下标对")
                            continue
                        a, b = pair
                        if not (0 <= a < len(points) and 0 <= b < len(points)):
                            errors.append(f"{slabel}.prereq 下标越界：{pair}")
                        elif a == b:
                            errors.append(f"{slabel}.prereq 不允许自环：{pair}")
                        elif (a, b) in seen_pairs:
                            errors.append(f"{slabel}.prereq 重复：{pair}")
                        else:
                            seen_pairs.add((a, b))

    for key, label in (("prerequisites", "跨节先修"), ("related", "相关关系")):
        pairs = source.get(key, [])
        if not isinstance(pairs, list):
            errors.append(f"{key} 必须是数组")
            continue
        seen_named: set[tuple[str, str]] = set()
        for pair in pairs:
            if (
                not isinstance(pair, list)
                or len(pair) != 2
                or not all(isinstance(item, str) and item.strip() for item in pair)
            ):
                errors.append(f"{key} 每一项必须是 [名称A, 名称B]")
                continue
            a, b = pair[0].strip(), pair[1].strip()
            if a not in leaf_names:
                errors.append(f"{label}引用了未知叶子：{a}")
            if b not in leaf_names:
                errors.append(f"{label}引用了未知叶子：{b}")
            if a == b:
                errors.append(f"{label}不允许自环：{a}")
            if (a, b) in seen_named:
                errors.append(f"{label}重复：{[a, b]}")
            seen_named.add((a, b))
    return errors


def compile_source(source: dict[str, Any]) -> dict[str, Any]:
    """把课程源编译为确定性的图谱记录集合。"""
    errors = validate_source(source)
    if errors:
        raise TemplateError("；".join(errors))

    course_raw = source["course"]
    course_id = int(course_raw["id"])
    course = {key: course_raw[key] for key in COURSE_FIELD_ORDER}
    course["credits"] = float(course["credits"])
    ids = _resolve_ids(source, [])
    profiles = _point_profiles(source, [])
    chapters_source = source["chapters"]

    chapters: list[dict[str, Any]] = []
    points: list[dict[str, Any]] = []
    relations: list[dict[str, Any]] = []
    chapter_points: list[dict[str, Any]] = []
    leaf_ids: dict[str, int] = {}
    sections: list[dict[str, Any]] = []
    root_chapter_ids: list[int] = []

    sec_chapter_no = 0
    sec_point_no = 0
    leaf_no = 0

    for ci, chapter in enumerate(chapters_source):
        root_chapter_id = ids["chapterRoot"] + ci
        root_point_id = ids["chapterPoint"] + ci
        root_chapter_ids.append(root_chapter_id)
        chapters.append(
            {
                "id": root_chapter_id,
                "title": chapter["title"].strip(),
                "content": chapter["overview"].strip(),
                "courseId": course_id,
                "duration": ROOT_CHAPTER_DURATION,
                "parentId": None,
                "orderIndex": ci + 1,
                "isPublished": True,
            }
        )
        points.append(
            {
                "id": root_point_id,
                "name": chapter["title"].strip(),
                "courseId": course_id,
                "parentId": None,
                "pointType": "CHAPTER",
                "importance": ROOT_POINT_IMPORTANCE,
                "orderIndex": ci + 1,
                "description": chapter["overview"].strip(),
                "estimatedTime": ROOT_POINT_ESTIMATED_TIME,
                "difficultyLevel": None,
            }
        )
        for si, section in enumerate(chapter["sections"]):
            sec_chapter_id = ids["sectionChapter"] + sec_chapter_no
            sec_point_id = ids["sectionPoint"] + sec_point_no
            sec_chapter_no += 1
            sec_point_no += 1
            sec_title = section["title"].strip()
            sec_content = section["content"].strip()
            chapters.append(
                {
                    "id": sec_chapter_id,
                    "title": sec_title,
                    "content": sec_content,
                    "courseId": course_id,
                    "duration": SECTION_CHAPTER_DURATION,
                    "parentId": root_chapter_id,
                    "orderIndex": si + 1,
                    "isPublished": True,
                }
            )
            points.append(
                {
                    "id": sec_point_id,
                    "name": sec_title,
                    "courseId": course_id,
                    "parentId": root_point_id,
                    "pointType": "CHAPTER",
                    "importance": SECTION_POINT_IMPORTANCE,
                    "orderIndex": si + 1,
                    "description": _brief(sec_content),
                    "estimatedTime": SECTION_POINT_ESTIMATED_TIME,
                    "difficultyLevel": None,
                }
            )
            leaf_ids_in_section: list[int] = []
            leaf_names_in_section: list[str] = []
            for pi, point in enumerate(section["points"]):
                name = point["name"].strip()
                leaf_id = ids["leafPoint"] + leaf_no
                leaf_no += 1
                leaf_ids[name] = leaf_id
                ptype = point["type"].strip()
                profile = profiles[ptype]
                points.append(
                    {
                        "id": leaf_id,
                        "name": name,
                        "courseId": course_id,
                        "parentId": sec_point_id,
                        "pointType": ptype,
                        "importance": profile["importance"],
                        "orderIndex": pi + 1,
                        "description": point["description"].strip(),
                        "estimatedTime": profile["estimatedTime"],
                        "difficultyLevel": None,
                    }
                )
                leaf_ids_in_section.append(leaf_id)
                leaf_names_in_section.append(name)
            sections.append(
                {
                    "root_idx": ci,
                    "root_chapter_id": root_chapter_id,
                    "root_point_id": root_point_id,
                    "sec_chapter_id": sec_chapter_id,
                    "sec_point_id": sec_point_id,
                    "sec_title": sec_title,
                    "leaf_ids": leaf_ids_in_section,
                    "leaf_names": leaf_names_in_section,
                    "prereq": section.get("prereq"),
                }
            )

    next_relation = [ids["relation"]]
    seen_triples: set[tuple[int, int, str]] = set()

    def add_relation(
        source_id: int,
        target_id: int,
        relation_type: str,
        strength: float,
        description: str,
        raw_relation_type: str | None,
    ) -> None:
        triple = (source_id, target_id, relation_type)
        if triple in seen_triples:
            raise TemplateError(f"关系三元组重复：{triple}")
        seen_triples.add(triple)
        relations.append(
            {
                "id": next_relation[0],
                "sourceId": source_id,
                "strength": strength,
                "targetId": target_id,
                "description": description,
                "relationType": relation_type,
                "isQuarantined": False,
                "rawRelationType": raw_relation_type,
            }
        )
        next_relation[0] += 1

    for section in sections:
        add_relation(
            section["sec_point_id"],
            section["root_point_id"],
            "CONTAINS_CHAPTER",
            1.0,
            f"{section['sec_title']} 属于{chapters_source[section['root_idx']]['title'].strip()}",
            "包含章节",
        )
        for leaf_id, leaf_name in zip(section["leaf_ids"], section["leaf_names"]):
            add_relation(
                leaf_id,
                section["sec_point_id"],
                "BELONGS_TO",
                1.0,
                f"「{leaf_name}」归属「{section['sec_title']}」",
                "属于",
            )
            add_relation(
                section["sec_point_id"],
                leaf_id,
                "CONTAINS",
                1.0,
                f"「{section['sec_title']}」包含知识点「{leaf_name}」",
                "包含",
            )

    for section in sections:
        names = section["leaf_names"]
        leaf_section_ids = section["leaf_ids"]
        pairs = section["prereq"]
        if pairs is None:
            pairs = [[index, index + 1] for index in range(len(names) - 1)]
        for a, b in pairs:
            add_relation(
                leaf_section_ids[a],
                leaf_section_ids[b],
                "PREREQUISITE",
                0.7,
                f"掌握「{names[a]}」是学习「{names[b]}」的前提",
                None,
            )

    for pair in source.get("prerequisites", []):
        a_name, b_name = pair[0].strip(), pair[1].strip()
        add_relation(
            leaf_ids[a_name],
            leaf_ids[b_name],
            "PREREQUISITE",
            0.75,
            f"掌握「{a_name}」是学习「{b_name}」的前提",
            None,
        )

    for pair in source.get("related", []):
        a_name, b_name = pair[0].strip(), pair[1].strip()
        add_relation(
            leaf_ids[a_name],
            leaf_ids[b_name],
            "RELATED",
            0.5,
            f"「{a_name}」与「{b_name}」常结合考查与应用",
            None,
        )

    by_root: dict[int, list[dict[str, Any]]] = {}
    for section in sections:
        by_root.setdefault(section["root_idx"], []).append(section)
    for ci, root_sections in by_root.items():
        root_chapter_id = root_chapter_ids[ci]
        root_point_id = ids["chapterPoint"] + ci
        seen: set[int] = set()
        chapter_points.append({"chapterId": root_chapter_id, "knowledgePointId": root_point_id})
        seen.add(root_point_id)
        for section in root_sections:
            if section["sec_point_id"] not in seen:
                chapter_points.append(
                    {"chapterId": root_chapter_id, "knowledgePointId": section["sec_point_id"]}
                )
                seen.add(section["sec_point_id"])
            for leaf_id in section["leaf_ids"]:
                if leaf_id not in seen:
                    chapter_points.append({"chapterId": root_chapter_id, "knowledgePointId": leaf_id})
                    seen.add(leaf_id)
    for section in sections:
        chapter_points.append(
            {"chapterId": section["sec_chapter_id"], "knowledgePointId": section["sec_point_id"]}
        )
        for leaf_id in section["leaf_ids"]:
            chapter_points.append(
                {"chapterId": section["sec_chapter_id"], "knowledgePointId": leaf_id}
            )

    all_chapter_ids = [row["id"] for row in chapters]
    all_point_ids = [row["id"] for row in points]
    if len(set(all_chapter_ids)) != len(all_chapter_ids):
        raise TemplateError("章节 ID 区间重叠：请调整 ids.chapterRoot / ids.sectionChapter")
    if len(set(all_point_ids)) != len(all_point_ids):
        raise TemplateError("知识点 ID 区间重叠：请调整 ids.chapterPoint / ids.sectionPoint / ids.leafPoint")

    return {
        "packageName": _text(source.get("packageName")),
        "key": _text(source.get("key")),
        "courseId": course_id,
        "course": course,
        "chapters": chapters,
        "knowledgePoints": points,
        "relations": relations,
        "chapterPoints": chapter_points,
        "stats": {
            "chapterCount": len(chapters_source),
            "sectionCount": sum(len(chapter["sections"]) for chapter in chapters_source),
            "leafCount": len(leaf_ids),
            "chapters": len(chapters),
            "knowledgePoints": len(points),
            "relations": len(relations),
            "chapterPoints": len(chapter_points),
        },
    }


def _counts(compiled: dict[str, Any]) -> dict[str, Any]:
    from collections import Counter

    points = compiled["knowledgePoints"]
    relations = compiled["relations"]
    return {
        "course": 1,
        "chapters": len(compiled["chapters"]),
        "knowledgePoints": len(points),
        "relations": len(relations),
        "chapterPoints": len(compiled["chapterPoints"]),
        "pointTypes": dict(sorted(Counter(row["pointType"] for row in points).items())),
        "relationTypes": dict(sorted(Counter(row["relationType"] for row in relations).items())),
        "quarantinedRelations": sum(bool(row["isQuarantined"]) for row in relations),
    }


def render_readme(source: dict[str, Any], compiled: dict[str, Any]) -> str:
    course = compiled["course"]
    stats = compiled["stats"]
    counts = _counts(compiled)
    point_types = "、".join(f"{key} {value}" for key, value in counts["pointTypes"].items())
    relation_types = "、".join(f"{key} {value}" for key, value in counts["relationTypes"].items())
    key = compiled["key"]
    code = course["code"]
    course_id = compiled["courseId"]
    package_name = compiled["packageName"]
    manifest_rel = f"tools/course/fixtures/course-manifests/{key}-{code}.json"
    return f"""# {course['name']} {course_id} 知识图谱数据包

这是 AI 助教平台《{course['name']}》（课程编号 {course_id}，课程代码 {code}）的可移植知识图谱数据包，
由课程源 `tools/course/fixtures/course-sources/{key}-{code}.json` 经 `tools/course/template.py` 编译生成：
用同一份数据复现课程章节、知识点、语义关系及平台章节挂接。

## 数据规模

| 数据 | 条数 |
| --- | ---: |
| 章节（{stats['chapterCount']} 章 + {stats['sectionCount']} 节） | {counts['chapters']} |
| 知识点（章级 + 节级 CHAPTER 节点 + {stats['leafCount']} 个叶子） | {counts['knowledgePoints']} |
| 知识点关系 | {counts['relations']} |
| 章节-知识点挂接 | {counts['chapterPoints']} |

知识点类型：{point_types}。

关系类型：{relation_types}。

## 导入

先校验数据包并做 dry-run（不写库）：

```powershell
python tools/course/cli.py validate --package tools/course/fixtures/knowledge-graph/{package_name}
python tools/course/cli.py import --package tools/course/fixtures/knowledge-graph/{package_name}
```

确认无冲突后写入 MySQL：

```powershell
python tools/course/cli.py import --package tools/course/fixtures/knowledge-graph/{package_name} --apply
```

导入只新增或更新本数据包中的图谱记录，不删除目标课程已有数据；目标课程须先存在
（建课清单 `{manifest_rel}`，可交给 `python tools/ops/batch-ops.py plan|apply`）。
导入完成后由课程负责人调用 `POST /knowledge/ingest?courseId={course_id}` 把 MySQL 快照同步到图谱存储，
再调用 `POST /rag/course/{course_id}/build` 重建该课程语料。
整条建课链路可用 `python tools/course/cli.py pipeline plan|apply|verify --source tools/course/fixtures/course-sources/{key}-{code}.json` 串联。

## 文件

- `course.json`：课程元数据（1 条）。
- `chapters.json`：平台章节（{counts['chapters']} 条；{stats['chapterCount']} 个章根 + {stats['sectionCount']} 个下属节，含讲义正文 content，作为语料来源）。
- `knowledge-points.json`：知识点（{counts['knowledgePoints']} 条）。
- `relations.json`：关系（{counts['relations']} 条；含章节归属、包含与先修/相关语义边）。
- `chapter-points.json`：平台章节与知识点挂接（{counts['chapterPoints']} 条）。
- `manifest.json`：条数与 SHA-256 校验。

## 隐私与版权边界

- 不含教师/学生身份、账号、会话、选课、成绩、AI 对话或教材全文：本包正文为教学大纲级自编讲义，不摘录教材原文。
- `description` 均不超过 {MAX_EVIDENCE_CHARS} 字符；关系三元组、章节挂接均唯一。

## 已知边界

- 本包由课程源模板编译生成（非 LLM 抽取），章节正文、知识点与关系由课程组按教学大纲编写，
  仍建议任课教师抽检语义关系；不宣称「知识图谱已构建」或「IREM 已实现」。
- 本包不含题库、作业、考试或媒体资源；这些由建课后的联调单独创建。
"""


def render_package_files(
    source: dict[str, Any],
    compiled: dict[str, Any] | None = None,
    *,
    generated_at: str | None = None,
) -> dict[str, bytes]:
    """渲染数据包 7 个文件的字节内容（确定性，除 manifest.generatedAt）。"""
    compiled = compiled or compile_source(source)
    counts = _counts(compiled)
    payloads: dict[str, tuple[Any, int]] = {
        "course.json": (compiled["course"], 1),
        "chapters.json": (compiled["chapters"], len(compiled["chapters"])),
        "knowledge-points.json": (compiled["knowledgePoints"], len(compiled["knowledgePoints"])),
        "relations.json": (compiled["relations"], len(compiled["relations"])),
        "chapter-points.json": (compiled["chapterPoints"], len(compiled["chapterPoints"])),
    }
    files: dict[str, bytes] = {}
    manifest_files: dict[str, dict[str, Any]] = {}
    for name, (payload, records) in payloads.items():
        data = _dump_json(payload)
        files[name] = data
        manifest_files[name] = {"records": records, "sha256": hashlib.sha256(data).hexdigest()}
    readme_bytes = render_readme(source, compiled).encode("utf-8")
    files["README.md"] = readme_bytes
    manifest_files["README.md"] = {
        "records": 1,
        "sha256": hashlib.sha256(readme_bytes).hexdigest(),
    }
    timestamp = generated_at or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    manifest = {
        "schema": SCHEMA,
        "package": compiled["packageName"],
        "source": {
            "system": "AI Course Platform",
            "databaseTableSource": "MySQL",
            "courseId": compiled["courseId"],
            "courseName": compiled["course"]["name"],
            "courseCode": compiled["course"]["code"],
        },
        "generatedAt": timestamp,
        "generator": GENERATOR,
        "privacy": {
            "containsTeacherOrStudentIdentity": False,
            "containsAccountsOrSessions": False,
            "containsEnrollmentsOrGrades": False,
            "containsAiConversations": False,
            "containsFullTextbookOrTeachingResources": False,
            "maximumEvidenceCharacters": MAX_EVIDENCE_CHARS,
        },
        "counts": counts,
        "files": manifest_files,
        "knownIssues": [],
    }
    files["manifest.json"] = _dump_json(manifest)
    return files


def render_batch_ops_manifest(source: dict[str, Any]) -> dict[str, Any]:
    """渲染 batch-ops 建课清单（与 ``tools/course/fixtures/course-manifests`` 同构）。"""
    errors = validate_source(source)
    if errors:
        raise TemplateError("；".join(errors))
    course = source["course"]
    bringup = source["bringup"]
    return {
        "version": 1,
        "courses": [
            {
                "key": _text(source["key"]),
                "code": course["code"],
                "name": course["name"],
                "description": _text(course["description"]),
                "credits": float(course["credits"]),
                "category": course["category"],
                "difficulty": course["difficulty"],
                "semesterId": bringup["semesterId"],
                "plannedSections": bringup["plannedSections"],
                "enrollmentType": bringup["enrollmentType"],
                "maxStudents": bringup["maxStudents"],
            }
        ],
    }


def render_batch_ops_bytes(source: dict[str, Any]) -> bytes:
    return _dump_json(render_batch_ops_manifest(source))