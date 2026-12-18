# -*- coding: utf-8 -*-
"""X-01 图谱候选隔离包：构建单章影子候选包 + 证据/状态校验。

只读写隔离 JSON 包，不修改生产数据包、MySQL 或 Neo4j。
候选字段对齐 ``x01-graph-data-contract-20261218.md`` 的数据契约。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_SOURCE = ROOT / "tools" / "evaluation" / "source" / "computer-network-4178"

REQUIRED_CANDIDATE_FIELDS = (
    "candidateKey", "entityType", "payload", "sourceRefs",
    "extractor", "dedupKey", "reviewStatus",
)


def _now() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _norm(text: str) -> str:
    """规范化空白用于证据子串校验；不改变字词顺序。"""
    return re.sub(r"\s+", " ", (text or "").replace("\r\n", "\n").replace("\r", "\n")).strip()


def _sha256(text: str) -> str:
    return hashlib.sha256(_norm(text).encode("utf-8")).hexdigest()


def _sentences(text: str) -> list[str]:
    """按句号/分号/问号/感叹号切句，保留原句标点且保证结果均为原文子串。"""
    raw = (text or "").replace("\r\n", "\n").replace("\r", "\n")
    parts = [p.strip() for p in re.split(r"(?<=[。；！？\n])", raw) if p.strip()]
    return parts or ([raw.strip()] if raw.strip() else [])


def _bigrams(text: str) -> set[str]:
    compact = re.sub(r"\s+", "", text or "")
    return {compact[i:i + 2] for i in range(len(compact) - 1)} | {
        tok.lower() for tok in re.findall(r"[A-Za-z0-9/+._-]{2,}", text or "")
    }


def _pick_quote(text: str, hint: str) -> str:
    """从冻结文本中选与 hint 字词重叠最高的句子；返回值必为原文精确子串。"""
    sents = _sentences(text)
    if not sents:
        return ""
    h = _bigrams(hint)
    best = max(sents, key=lambda s: (len(h & _bigrams(s)), -len(s)))
    return best


def load_frozen_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def build_shadow_batch(
    source_dir: Path,
    chapter_id: int,
    frozen_text_path: Path,
    *,
    course_id: int = 4178,
    extractor: str = "course_source_snapshot",
) -> dict[str, Any]:
    """从现有课程源 + 冻结章节文本生成隔离候选包（全部 PENDING）。"""
    source_dir = Path(source_dir)
    frozen_text = load_frozen_text(Path(frozen_text_path))
    chapters = json.loads((source_dir / "chapters.json").read_text(encoding="utf-8"))
    chapter = next((c for c in chapters if int(c.get("id", 0)) == int(chapter_id)), None)
    if not chapter:
        raise ValueError(f"章节不存在：{chapter_id}")

    points = json.loads((source_dir / "knowledge-points.json").read_text(encoding="utf-8"))
    chapter_points = json.loads((source_dir / "chapter-points.json").read_text(encoding="utf-8"))
    relations = json.loads((source_dir / "relations.json").read_text(encoding="utf-8"))

    point_ids = {int(x["knowledgePointId"]) for x in chapter_points
                 if int(x.get("chapterId", 0)) == int(chapter_id)}
    point_by_id = {int(p["id"]): p for p in points if int(p["id"]) in point_ids}
    chapter_rel = [r for r in relations
                   if int(r.get("sourceId", 0)) in point_ids and int(r.get("targetId", 0)) in point_ids]

    candidates: list[dict[str, Any]] = []
    for pid in sorted(point_ids):
        p = point_by_id.get(pid)
        if not p:
            continue
        name = str(p.get("name") or "")
        hint = " ".join(filter(None, [name, str(p.get("description") or "")]))
        quote = _pick_quote(frozen_text, hint)
        candidates.append({
            "candidateKey": f"POINT:{pid}",
            "entityType": "POINT",
            "payload": {
                "id": pid,
                "name": name,
                "parentId": p.get("parentId"),
                "pointType": p.get("pointType"),
                "importance": p.get("importance"),
                "orderIndex": p.get("orderIndex"),
                "description": p.get("description"),
                "estimatedTime": p.get("estimatedTime"),
                "difficultyLevel": p.get("difficultyLevel"),
            },
            "sourceRefs": [{
                "documentId": f"chapter:{chapter_id}",
                "chapterId": int(chapter_id),
                "quote": quote,
            }],
            "extractor": extractor,
            "modelName": None,
            "promptVersion": None,
            "confidence": None,
            "dedupKey": f"point:{_norm(name).lower()}",
            "mergeOf": None,
            "reviewStatus": "PENDING",
        })

    for r in chapter_rel:
        src = point_by_id.get(int(r["sourceId"]), {})
        dst = point_by_id.get(int(r["targetId"]), {})
        hint = " ".join(filter(None, [
            str(src.get("name") or ""), str(dst.get("name") or ""),
            str(r.get("description") or ""), str(r.get("relationType") or ""),
        ]))
        quote = _pick_quote(frozen_text, hint)
        candidates.append({
            "candidateKey": f"RELATION:{r.get('id')}",
            "entityType": "RELATION",
            "payload": {
                "id": int(r["id"]),
                "sourceId": int(r["sourceId"]),
                "targetId": int(r["targetId"]),
                "relationType": r.get("relationType"),
                "strength": r.get("strength"),
                "description": r.get("description"),
            },
            "sourceRefs": [{
                "documentId": f"chapter:{chapter_id}",
                "chapterId": int(chapter_id),
                "quote": quote,
            }],
            "extractor": extractor,
            "modelName": None,
            "promptVersion": None,
            "confidence": None,
            "dedupKey": "relation:" + "|".join([
                str(int(r["sourceId"])), str(r.get("relationType") or ""), str(int(r["targetId"])),
            ]).lower(),
            "mergeOf": None,
            "reviewStatus": "PENDING",
        })

    input_manifest = {
        "courseId": int(course_id),
        "chapterId": int(chapter_id),
        "chapterTitle": chapter.get("title"),
        "frozenTextPath": str(Path(frozen_text_path)),
        "frozenTextSha256": _sha256(frozen_text),
        "sourceFiles": {
            name: hashlib.sha256((source_dir / name).read_bytes()).hexdigest()
            for name in ("chapters.json", "knowledge-points.json", "chapter-points.json", "relations.json")
        },
    }
    batch_key = hashlib.sha256(json.dumps(
        input_manifest, ensure_ascii=False, sort_keys=True
    ).encode("utf-8")).hexdigest()[:24]

    return {
        "contractVersion": "x01-shadow-v1",
        "courseId": int(course_id),
        "batchKey": batch_key,
        "inputManifest": input_manifest,
        "modelName": None,
        "promptVersion": None,
        "extractor": extractor,
        "createdAt": _now(),
        "candidates": candidates,
    }


def validate_batch(batch: dict[str, Any], frozen_text: str) -> dict[str, Any]:
    """校验候选隔离包；返回可审计报告，不改写 batch。"""
    text_norm = _norm(frozen_text)
    errors: list[str] = []
    candidates = batch.get("candidates")
    if not isinstance(candidates, list) or not candidates:
        return {"pass": False, "errors": ["candidates 必须是非空数组"], "stats": {}}

    keys: dict[str, int] = {}
    dedup: dict[str, list[str]] = {}
    valid_evidence = 0
    for idx, c in enumerate(candidates):
        label = c.get("candidateKey") or f"#{idx}"
        for field in REQUIRED_CANDIDATE_FIELDS:
            if field not in c or c.get(field) in (None, "", []):
                errors.append(f"{label}: 缺少必填字段 {field}")
        et = c.get("entityType")
        if et not in ("POINT", "RELATION"):
            errors.append(f"{label}: entityType 非法（{et}）")
        key = c.get("candidateKey")
        if key:
            if key in keys:
                errors.append(f"{label}: candidateKey 重复")
            keys[key] = idx
        refs = c.get("sourceRefs") or []
        if not isinstance(refs, list) or not refs:
            errors.append(f"{label}: 缺少 sourceRefs")
        else:
            ref_ok = True
            for ref in refs:
                quote = ref.get("quote") if isinstance(ref, dict) else ""
                if not quote or not _norm(quote):
                    errors.append(f"{label}: 证据 quote 为空")
                    ref_ok = False
                elif _norm(quote) not in text_norm:
                    errors.append(f"{label}: 证据 quote 未在冻结原文命中")
                    ref_ok = False
            if ref_ok:
                valid_evidence += 1
        status = c.get("reviewStatus")
        if status not in ("PENDING", "APPROVED", "REJECTED", "MERGED"):
            errors.append(f"{label}: reviewStatus 非法（{status}）")
        if status == "APPROVED" and (not c.get("reviewedBy") or not c.get("reviewedAt")):
            errors.append(f"{label}: APPROVED 必须带 reviewedBy/reviewedAt")
        dk = c.get("dedupKey")
        if dk:
            dedup.setdefault(dk, []).append(str(label))

    duplicate_groups = {k: v for k, v in dedup.items() if len(v) > 1}
    total = len(candidates)
    stats = {
        "candidates": total,
        "points": sum(1 for c in candidates if c.get("entityType") == "POINT"),
        "relations": sum(1 for c in candidates if c.get("entityType") == "RELATION"),
        "evidenceValid": valid_evidence,
        "evidenceCoverage": round(valid_evidence / total, 4) if total else 0.0,
        "duplicateGroups": len(duplicate_groups),
        "duplicateCandidates": sum(len(v) - 1 for v in duplicate_groups.values()),
        "byStatus": {s: sum(1 for c in candidates if c.get("reviewStatus") == s)
                     for s in ("PENDING", "APPROVED", "REJECTED", "MERGED")},
    }
    return {"pass": not errors, "errors": errors, "stats": stats,
            "duplicateGroups": duplicate_groups}


def evaluate_against_source(batch: dict[str, Any], source_dir: Path, chapter_id: int) -> dict[str, Any]:
    """候选包相对课程源单章基线的覆盖指标（构建自快照，仅作隔离基线，不代表抽取模型质量）。"""
    source_dir = Path(source_dir)
    chapter_points = json.loads((source_dir / "chapter-points.json").read_text(encoding="utf-8"))
    points = json.loads((source_dir / "knowledge-points.json").read_text(encoding="utf-8"))
    relations = json.loads((source_dir / "relations.json").read_text(encoding="utf-8"))
    baseline_point_ids = {int(x["knowledgePointId"]) for x in chapter_points
                          if int(x.get("chapterId", 0)) == int(chapter_id)}
    known_point_ids = {int(p["id"]) for p in points}
    baseline_point_ids &= known_point_ids
    baseline_relation_ids = {int(r["id"]) for r in relations
                             if int(r.get("sourceId", 0)) in baseline_point_ids
                             and int(r.get("targetId", 0)) in baseline_point_ids}
    candidates = batch.get("candidates") or []
    pred_points = {int(c["payload"]["id"]) for c in candidates
                   if c.get("entityType") == "POINT" and isinstance(c.get("payload"), dict)
                   and c["payload"].get("id") is not None}
    pred_relations = {int(c["payload"]["id"]) for c in candidates
                      if c.get("entityType") == "RELATION" and isinstance(c.get("payload"), dict)
                      and c["payload"].get("id") is not None}

    def _metric(pred: set[int], truth: set[int]) -> dict[str, Any]:
        matched = len(pred & truth)
        precision = round(matched / len(pred), 4) if pred else 0.0
        recall = round(matched / len(truth), 4) if truth else 0.0
        f1 = round(2 * precision * recall / (precision + recall), 4) if (precision + recall) else 0.0
        return {
            "candidate": len(pred),
            "baseline": len(truth),
            "matched": matched,
            "precision": precision,
            "recall": recall,
            "f1": f1,
            "missingIds": sorted(truth - pred),
            "unexpectedIds": sorted(pred - truth),
        }

    return {
        "chapterId": int(chapter_id),
        "points": _metric(pred_points, baseline_point_ids),
        "relations": _metric(pred_relations, baseline_relation_ids),
        "scopeNote": "候选包由当前课程源快照构建，precision/recall 对同一课程源基线必为 1.0；不代表 IPA/IREM/LLM 抽取质量。",
    }


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="X-01 图谱候选隔离包构建/校验")
    sub = ap.add_subparsers(dest="cmd", required=True)
    b = sub.add_parser("build", help="从课程源+冻结章节文本构建候选包（不写生产）")
    b.add_argument("--source-dir", default=str(DEFAULT_SOURCE))
    b.add_argument("--chapter-id", type=int, required=True)
    b.add_argument("--text-file", required=True)
    b.add_argument("--course", type=int, default=4178)
    b.add_argument("--out", required=True)
    v = sub.add_parser("validate", help="校验候选包（证据/状态/去重）")
    v.add_argument("--batch", required=True)
    v.add_argument("--text-file", required=True)
    rp = sub.add_parser("report", help="生成单章影子报告指标（含对课程源基线 precision/recall）")
    rp.add_argument("--batch", required=True)
    rp.add_argument("--text-file", required=True)
    rp.add_argument("--source-dir", default=str(DEFAULT_SOURCE))
    rp.add_argument("--chapter-id", type=int, required=True)
    rp.add_argument("--out", default="")
    args = ap.parse_args(argv)

    if args.cmd == "build":
        batch = build_shadow_batch(Path(args.source_dir), args.chapter_id,
                                   Path(args.text_file), course_id=args.course)
        out = Path(args.out)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(json.dumps(batch, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        report = validate_batch(batch, load_frozen_text(Path(args.text_file)))
        summary = {"batchKey": batch["batchKey"], "out": str(out), **report}
        print(json.dumps(summary, ensure_ascii=False, indent=2))
        return 0 if report["pass"] else 1

    if args.cmd == "report":
        batch = json.loads(Path(args.batch).read_text(encoding="utf-8"))
        validation = validate_batch(batch, load_frozen_text(Path(args.text_file)))
        metrics = evaluate_against_source(batch, Path(args.source_dir), args.chapter_id)
        report = {
            "batchKey": batch.get("batchKey"),
            "extractor": batch.get("extractor"),
            "validation": validation,
            "quality": metrics,
        }
        if args.out:
            out = Path(args.out)
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(json.dumps(report, ensure_ascii=False, indent=2))
        return 0 if validation["pass"] else 1

    batch = json.loads(Path(args.batch).read_text(encoding="utf-8"))
    report = validate_batch(batch, load_frozen_text(Path(args.text_file)))
    print(json.dumps({"batchKey": batch.get("batchKey"), **report}, ensure_ascii=False, indent=2))
    return 0 if report["pass"] else 1


if __name__ == "__main__":
    sys.exit(main())