#!/usr/bin/env python3
"""把既有 10 题（tools/evaluation/qa-set.json 中 course=计算机网络）与 AI 起草的 90 题合并为 100 题评测集。
输出：tools/evaluation/qa-set-4178-100.json
每个题目带 origin=existing|ai_draft 与 human_reviewed=false，未复核前不得当作人工标注结果。
"""
from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent
SRC = ROOT / "qa-set.json"
EXTRA = ROOT / "qa-set-4178-extra90.json"
OUT = ROOT / "qa-set-4178-100.json"

CHAPTER_OF_EXISTING = {
    "CN-001": "第4章 网络层",
    "CN-002": "第5章 运输层",
    "CN-003": "第5章 运输层",
    "CN-004": "第7章 网络安全",
    "CN-005": "第4章 网络层",
    "CN-006": "第6章 应用层",
    "CN-007": "第5章 运输层",
    "CN-008": "第4章 网络层",
    "CN-009": "第5章 运输层",
    "CN-010": "第4章 网络层",
}


def main() -> None:
    base = json.loads(SRC.read_text(encoding="utf-8"))
    extra = json.loads(EXTRA.read_text(encoding="utf-8"))
    existing = [
        q for q in base.get("questions", [])
        if q.get("course") == "计算机网络" or str(q.get("id", "")).startswith("CN-")
    ]
    merged = []
    for q in existing:
        item = dict(q)
        item["chapter"] = CHAPTER_OF_EXISTING.get(q["id"], "综合应用")
        item["origin"] = "existing"
        item["human_reviewed"] = False
        merged.append(item)
    for q in extra["questions"]:
        item = dict(q)
        item["course"] = "计算机网络"
        item["course_id"] = 4178
        item["origin"] = "ai_draft"
        item["human_reviewed"] = False
        merged.append(item)
    merged.sort(key=lambda x: x["id"])
    assert len(merged) == 100, len(merged)
    ids = [q["id"] for q in merged]
    assert len(set(ids)) == 100
    out = {
        "meta": {
            "title": "《计算机网络》AI 助教 RAG 评测集（100 题）",
            "course_id": 4178,
            "course": "计算机网络",
            "total": 100,
            "built": "2026-12-17",
            "provenance": "CN-001~CN-010 取自 tools/evaluation/qa-set.json 既有题；CN-011~CN-100 为 AI 依教材 9 章起草（origin=ai_draft）",
            "review_required": True,
            "note": "本评测集尚未经真人命题/审题复核（human_reviewed 全为 false）。AI 起草题只可用于内部回归与预标注，不得对外称为真人标注评测集，也不得据此宣称三指标达标。",
        },
        "chapter_counts": {
            c: sum(1 for q in merged if q.get("chapter") == c)
            for c in sorted({q.get("chapter") for q in merged})
        },
        "questions": merged,
    }
    OUT.write_text(json.dumps(out, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {OUT.name}: {len(merged)} questions")


if __name__ == "__main__":
    main()