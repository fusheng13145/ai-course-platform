# -*- coding: utf-8 -*-
"""批量清单读取、校验与归一化。"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path
from typing import Any, Dict, List, Optional, Set, Tuple

from .common import MAX_UPLOAD_BYTES, UPLOAD_SUFFIXES, BatchError


def _as_int(value: Any, label: str) -> Optional[int]:
    if value is None or value == "":
        return None
    try:
        return int(value)
    except (TypeError, ValueError) as exc:
        raise BatchError(f"{label} 必须是整数") from exc


def _as_bool(value: Any, default: bool = False) -> bool:
    if value is None:
        return default
    if isinstance(value, bool):
        return value
    return str(value).strip().lower() in {"1", "true", "yes", "on"}


def _text(value: Any) -> str:
    return "" if value is None else str(value).strip()


def _manifest_path(manifest_path: Path, raw: str) -> Path:
    candidate = Path(raw)
    if not candidate.is_absolute():
        candidate = manifest_path.parent / candidate
    return candidate.resolve()


def load_manifest(path: str) -> Tuple[Dict[str, Any], Path]:
    p = Path(path).expanduser().resolve()
    try:
        raw = json.loads(p.read_text(encoding="utf-8"))
    except FileNotFoundError as exc:
        raise BatchError(f"清单不存在：{p}") from exc
    except json.JSONDecodeError as exc:
        raise BatchError(f"清单不是合法 JSON：{p}（{exc}）") from exc
    if not isinstance(raw, dict):
        raise BatchError("清单根节点必须是对象")
    return raw, p


def _parse_chapters(item: Dict[str, Any], label: str, errors: List[str]) -> List[Dict[str, Any]]:
    chapters: List[Dict[str, Any]] = []
    titles: Set[str] = set()
    chapter_raw = item.get("chapters", [])
    if not isinstance(chapter_raw, list):
        errors.append(f"{label}.chapters 必须是数组")
        chapter_raw = []
    for ci, chapter in enumerate(chapter_raw, 1):
        clabel = f"{label}.chapters[{ci}]"
        if not isinstance(chapter, dict):
            errors.append(f"{clabel} 必须是对象")
            continue
        title = _text(chapter.get("title"))
        if not title:
            errors.append(f"{clabel}.title 不能为空")
            continue
        if title in titles:
            errors.append(f"{clabel}.title 在同一课程内重复：{title}")
        titles.add(title)
        order_index = _as_int(chapter.get("orderIndex"), f"{clabel}.orderIndex")
        duration = _as_int(chapter.get("duration"), f"{clabel}.duration")
        if duration is not None and duration < 0:
            errors.append(f"{clabel}.duration 不能为负数")
        chapters.append({
            "title": title,
            "content": _text(chapter.get("content")),
            "parentTitle": _text(chapter.get("parentTitle")) or None,
            "orderIndex": order_index if order_index is not None else ci,
            "duration": duration,
            "isPublished": _as_bool(chapter.get("isPublished"), True),
            "unlockExempt": _as_bool(chapter.get("unlockExempt"), False),
        })

    parent_map = {c["title"]: c["parentTitle"] for c in chapters if c.get("parentTitle")}
    for child, parent in parent_map.items():
        if parent == child:
            errors.append(f"{label}.chapters 父章节不能指向自身：{child}")
        elif parent not in titles:
            errors.append(f"{label}.chapters 父章节不存在：{child} -> {parent}")
    for start in parent_map:
        seen: Set[str] = set()
        cur = start
        while cur in parent_map:
            if cur in seen:
                errors.append(f"{label}.chapters 父链存在环：{start}")
                break
            seen.add(cur)
            cur = parent_map[cur]
    return chapters


def _parse_corpus(item: Dict[str, Any], label: str, manifest_path: Path,
                  titles: Set[str], errors: List[str]) -> List[Dict[str, Any]]:
    corpus: List[Dict[str, Any]] = []
    corpus_keys: Set[Tuple[str, str]] = set()
    corpus_raw = item.get("corpus", [])
    if not isinstance(corpus_raw, list):
        errors.append(f"{label}.corpus 必须是数组")
        corpus_raw = []
    for fi, material in enumerate(corpus_raw, 1):
        flabel = f"{label}.corpus[{fi}]"
        if not isinstance(material, dict):
            errors.append(f"{flabel} 必须是对象")
            continue
        raw_path = _text(material.get("path"))
        if not raw_path:
            errors.append(f"{flabel}.path 不能为空")
            continue
        path = _manifest_path(manifest_path, raw_path)
        if not path.exists() or not path.is_file():
            errors.append(f"{flabel} 文件不存在：{path}")
            continue
        if path.suffix.lower() not in UPLOAD_SUFFIXES:
            errors.append(f"{flabel} 文件类型不在允许清单：{path.suffix}")
        if path.stat().st_size > MAX_UPLOAD_BYTES:
            errors.append(f"{flabel} 文件超过 50MB：{path}")
        chapter_title = _text(material.get("chapterTitle")) or None
        if chapter_title and chapter_title not in titles:
            errors.append(f"{flabel}.chapterTitle 不在本课程章节中：{chapter_title}")
        corpus_key = (path.name, chapter_title or "")
        if corpus_key in corpus_keys:
            errors.append(f"{flabel} 同名文件与章节重复：{path.name}")
        corpus_keys.add(corpus_key)
        corpus.append({
            "path": str(path),
            "fileName": path.name,
            "chapterTitle": chapter_title,
            "description": _text(material.get("description")),
        })
    return corpus


def _parse_classes(item: Dict[str, Any], label: str, errors: List[str]) -> List[Dict[str, Any]]:
    classes: List[Dict[str, Any]] = []
    class_codes: Set[str] = set()
    class_raw = item.get("classes", [])
    if not isinstance(class_raw, list):
        errors.append(f"{label}.classes 必须是数组")
        class_raw = []
    for ci, class_item in enumerate(class_raw, 1):
        clabel = f"{label}.classes[{ci}]"
        if not isinstance(class_item, dict):
            errors.append(f"{clabel} 必须是对象")
            continue
        class_code = _text(class_item.get("code"))
        class_name = _text(class_item.get("name"))
        if not class_code or not class_name:
            errors.append(f"{clabel} 需要 name/code")
            continue
        if class_code in class_codes:
            errors.append(f"{clabel}.code 重复：{class_code}")
        class_codes.add(class_code)
        capacity = _as_int(class_item.get("capacity"), f"{clabel}.capacity")
        if capacity is not None and not 1 <= capacity <= 500:
            errors.append(f"{clabel}.capacity 必须在 1–500")
        roster_id = _as_int(class_item.get("rosterAdminClassId"), f"{clabel}.rosterAdminClassId")
        classes.append({
            "name": class_name,
            "code": class_code,
            "capacity": capacity or 100,
            "rosterAdminClassId": roster_id,
        })
    return classes


def normalize_manifest(raw: Dict[str, Any], manifest_path: Path) -> Tuple[Dict[str, Any], List[str], List[str]]:
    """校验并归一化清单；返回 (manifest, errors, warnings)。"""
    errors: List[str] = []
    warnings: List[str] = []
    version = _as_int(raw.get("version", 1), "version")
    if version != 1:
        errors.append(f"不支持的清单版本：{version}（当前只支持 1）")
    courses_raw = raw.get("courses")
    if not isinstance(courses_raw, list) or not courses_raw:
        return {"version": version, "courses": []}, ["courses 必须是非空数组"], warnings

    seen_keys: Set[str] = set()
    normalized: List[Dict[str, Any]] = []

    for index, item in enumerate(courses_raw, 1):
        label = f"courses[{index}]"
        if not isinstance(item, dict):
            errors.append(f"{label} 必须是对象")
            continue
        key = _text(item.get("key")) or _text(item.get("code")) or f"course-{index}"
        if key in seen_keys:
            errors.append(f"{label} key 重复：{key}")
        seen_keys.add(key)

        definition_id = _as_int(item.get("definitionId"), f"{label}.definitionId")
        definition_code = _text(item.get("definitionCode"))
        code = _text(item.get("code"))
        name = _text(item.get("name"))
        if not definition_id and not definition_code and not (code and name):
            errors.append(f"{label} 需要 definitionId，或 definitionCode，或同时提供 code/name")

        semester_id = _as_int(item.get("semesterId"), f"{label}.semesterId")
        planned = _as_int(item.get("plannedSections"), f"{label}.plannedSections")
        max_students = _as_int(item.get("maxStudents"), f"{label}.maxStudents")
        if planned is not None and not 1 <= planned <= 50:
            errors.append(f"{label}.plannedSections 必须在 1–50")
        if max_students is not None and max_students < 1:
            errors.append(f"{label}.maxStudents 必须大于 0")

        chapters = _parse_chapters(item, label, errors)
        titles = {c["title"] for c in chapters}
        corpus = _parse_corpus(item, label, manifest_path, titles, errors)
        classes = _parse_classes(item, label, errors)

        normalized.append({
            "key": key,
            "definitionId": definition_id,
            "definitionCode": definition_code or None,
            "code": code or None,
            "name": name or None,
            "description": _text(item.get("description")),
            "credits": item.get("credits"),
            "category": _text(item.get("category")),
            "difficulty": _text(item.get("difficulty")),
            "semesterId": semester_id,
            "plannedSections": planned,
            "enrollmentType": _text(item.get("enrollmentType")) or None,
            "maxStudents": max_students,
            "chapters": chapters,
            "corpus": corpus,
            "classes": classes,
        })

    if not normalized:
        errors.append("没有可执行的课程")
    return {"version": version, "courses": normalized}, errors, warnings


def manifest_digest(manifest: Dict[str, Any]) -> str:
    raw = json.dumps(manifest, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return hashlib.sha256(raw.encode("utf-8")).hexdigest()[:16]
