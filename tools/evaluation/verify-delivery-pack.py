#!/usr/bin/env python3
"""K-04 数据交付包校验：文件存在、行数与题数一致、模板未伪造真人数据、K-05 SQL 完整。"""
from __future__ import annotations

import csv
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DS = ROOT / "tools/evaluation/datasets/4178"
EV = ROOT / "tools/evaluation"

errors: list[str] = []


def rows(p: Path) -> int:
    if not p.is_file():
        errors.append(f"missing {p.relative_to(ROOT)}")
        return -1
    with p.open("r", encoding="utf-8-sig", newline="") as f:
        return sum(1 for _ in csv.reader(f)) - 1


def require(cond: bool, msg: str) -> None:
    if not cond:
        errors.append(msg)


def main() -> int:
    counts = {
        "entities.csv": rows(DS / "entities.csv"),
        "relations.csv": rows(DS / "relations.csv"),
        "chapters.csv": rows(DS / "chapters.csv"),
        "chapter-points.csv": rows(DS / "chapter-points.csv"),
    }
    require(counts["entities.csv"] == 563, f"entities rows {counts['entities.csv']} != 563")
    require(counts["relations.csv"] == 2094, f"relations rows {counts['relations.csv']} != 2094")
    require(counts["chapters.csv"] == 10, f"chapters rows {counts['chapters.csv']} != 10")
    require(counts["chapter-points.csv"] == 384, f"chapter-points rows {counts['chapter-points.csv']} != 384")
    for name in ("README.md", "data-dictionary.md", "annotation-spec.md", "quality-report.md"):
        require((DS / name).is_file(), f"missing dataset-4178/{name}")

    qa_path = DS / "qa-pairs.jsonl"
    qa = [json.loads(line) for line in qa_path.read_text(encoding="utf-8").splitlines() if line.strip()] if qa_path.is_file() else []
    require(len(qa) == 100, f"qa-pairs {len(qa)} != 100")
    require(sum(1 for q in qa if q.get("human_reviewed")) == 0, "qa-pairs human_reviewed must be 0 before human review")
    require(len({q.get("qa_id") for q in qa}) == 100, "qa-pairs duplicate qa_id")

    set100 = json.loads((EV / "qa-set-4178-100.json").read_text(encoding="utf-8"))
    require(set100["meta"]["total"] == 100 and len(set100["questions"]) == 100, "qa-set-4178-100 invalid")

    require(rows(EV / "kpi-kg-rater-sheet-4178.csv") == 114, "kpi-kg sheet rows != 114")
    require(rows(EV / "kpi-qa-rater-sheet-4178.csv") == 100, "kpi-qa sheet rows != 100")
    require(rows(EV / "kpi-kg-rater-sheet-4178.csv") == 114 and rows(EV / "kpi-qa-rater-sheet-4178.csv") == 100,
            "sheet row mismatch")
    with (EV / "kpi-kg-rater-sheet-4178.csv").open("r", encoding="utf-8-sig", newline="") as f:
        filled = sum(1 for r in csv.DictReader(f) if any((r.get(f"判定{x}") or "").strip() for x in "ABC"))
    require(filled == 0, f"kpi-kg sheet has {filled} filled rows (must be 0; AI cannot fill)")

    report_path = EV / "source/computer-network-4178/quality-report.json"
    report = json.loads(report_path.read_text(encoding="utf-8")) if report_path.is_file() else {}
    expected_adj = sum(
        int(i.get("count", 0)) for i in report.get("issues", [])
        if i.get("code") in {"NODE_UNATTACHED", "BELONGS_TO_NON_CHAPTER", "NODE_SEMANTIC_ISOLATED",
                             "NAME_DUPLICATE_CROSS_TYPE", "CHAPTER_LEVEL_PREREQ"}
    )
    adj_rows = rows(EV / "kg-adjudication-4178.csv")
    require(adj_rows == expected_adj,
            f"kg-adjudication rows {adj_rows} != quality-report issues {expected_adj}")
    adj_md = ROOT / "docs/operations/active/kg-adjudication-4178.md"
    require(adj_md.is_file() and "tools/evaluation/source/computer-network-4178" in adj_md.read_text(encoding="utf-8"),
            "missing or stale kg-adjudication md")

    sv = EV / "survey-responses-4178.csv"
    with sv.open("r", encoding="utf-8-sig", newline="") as f:
        bad = 0
        for r in csv.DictReader(f):
            if any((r.get(f"Q{i}") or "").strip() for i in range(1, 11)):
                bad += 1
        n_rows = sum(1 for _ in csv.DictReader(sv.open("r", encoding="utf-8-sig", newline="")))
    require(n_rows >= 30, "survey rows < 30")
    require(bad == 0, f"survey template has {bad} prefilled rows (must be 0)")

    k05 = ROOT / "tools/db/k05-textbook"
    for name in ("01_create_textbook_main.sql", "02_seed_textbook_main.sql", "03_verify.sql", "rollback.sql"):
        require((k05 / name).is_file() and (k05 / name).stat().st_size > 0, f"missing k05 {name}")
    seed = (k05 / "02_seed_textbook_main.sql").read_text(encoding="utf-8")
    require(seed.count("(4178") == 9, f"k05 seed chapter rows != 9")

    grad = ROOT / "docs/operations/active/graduation"
    for name in ("README.md", "M-02-research-report-draft.md", "M-03-test-report-draft.md",
                 "M-08-defense-ppt-outline.md", "M-09-demo-script.md", "M-10-evidence-book.md",
                 "M-11-deployment-manual-excerpt.md", "M-12-data-delivery-pack.md",
                 "M-15-fallback-pack.md"):
        require((grad / name).is_file(), f"missing graduation/{name}")

    if errors:
        print("FAIL")
        for e in errors:
            print(" -", e)
        return 1
    print(f"PASS dataset={counts} qa=100 kg_sheet=114 qa_sheet=100 adjudication={adj_rows} survey_rows={n_rows} k05_seed=9")
    return 0


if __name__ == "__main__":
    sys.exit(main())