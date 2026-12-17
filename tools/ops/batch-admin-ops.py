#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""SC-06 残余批量运维：管理员跨教师批处理、名单自动退选、课程定义回收。

用法：
    python tools/ops/batch-admin-ops.py plan manifest.json
    python tools/ops/batch-admin-ops.py apply manifest.json --base-url http://localhost:8080/api --token "$TOKEN"
"""
from __future__ import annotations

import argparse
import json
import sys
import urllib.request
from pathlib import Path

SECTIONS = {
    "teacherTransfers": ("/admin/batch/course-teacher", "items"),
    "autoWithdraw": ("/admin/batch/enrollments/auto-withdraw", None),
    "recycleDefinitions": ("/admin/batch/course-definitions/recycle", "definitionIds"),
}


def normalize_manifest(raw: dict) -> tuple[dict, list[str]]:
    errors: list[str] = []
    out = {"version": 1}
    items = raw.get("teacherTransfers") or []
    norm_items = []
    for i, item in enumerate(items):
        if not isinstance(item, dict) or item.get("courseId") is None or item.get("teacherId") is None:
            errors.append(f"teacherTransfers[{i}] 需要 courseId 与 teacherId")
            continue
        norm_items.append({"courseId": int(item["courseId"]), "teacherId": int(item["teacherId"])})
    if norm_items:
        out["teacherTransfers"] = norm_items
    withdraws = raw.get("autoWithdraw") or []
    if withdraws:
        out["autoWithdraw"] = [{"courseId": int(x["courseId"])} for x in withdraws if isinstance(x, dict) and x.get("courseId") is not None]
        if len(out["autoWithdraw"]) != len(withdraws):
            errors.append("autoWithdraw 每项需要 courseId")
    defs = raw.get("recycleDefinitions") or []
    norm_defs = []
    for i, item in enumerate(defs):
        val = item.get("definitionId") if isinstance(item, dict) else item
        try:
            norm_defs.append(int(val))
        except (TypeError, ValueError):
            errors.append(f"recycleDefinitions[{i}] definitionId 非法")
    if norm_defs:
        out["recycleDefinitions"] = norm_defs
    if not any(k in out for k in ("teacherTransfers", "autoWithdraw", "recycleDefinitions")):
        errors.append("清单至少包含 teacherTransfers / autoWithdraw / recycleDefinitions 之一")
    return out, errors


def build_requests(manifest: dict) -> list[dict]:
    reqs = []
    if manifest.get("teacherTransfers"):
        reqs.append({"path": SECTIONS["teacherTransfers"][0], "body": {"items": manifest["teacherTransfers"]}})
    for w in manifest.get("autoWithdraw", []):
        reqs.append({"path": SECTIONS["autoWithdraw"][0], "body": w})
    if manifest.get("recycleDefinitions"):
        reqs.append({"path": SECTIONS["recycleDefinitions"][0], "body": {"definitionIds": manifest["recycleDefinitions"]}})
    return reqs


def apply_requests(reqs: list[dict], base_url: str, token: str) -> list[dict]:
    results = []
    for r in reqs:
        url = base_url.rstrip("/") + r["path"]
        data = json.dumps(r["body"], ensure_ascii=False).encode("utf-8")
        req = urllib.request.Request(url, data=data, method="POST", headers={
            "Content-Type": "application/json", "Authorization": "Bearer " + token})
        with urllib.request.urlopen(req, timeout=30) as resp:
            results.append({"path": r["path"], "status": resp.status, "body": json.loads(resp.read().decode("utf-8"))})
    return results


def main(argv=None) -> int:
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)
    p1 = sub.add_parser("plan")
    p1.add_argument("manifest")
    p2 = sub.add_parser("apply")
    p2.add_argument("manifest")
    p2.add_argument("--base-url", required=True)
    p2.add_argument("--token", required=True)
    args = parser.parse_args(argv)
    raw = json.loads(Path(args.manifest).read_text(encoding="utf-8"))
    manifest, errors = normalize_manifest(raw)
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    if args.cmd == "plan":
        print(json.dumps({"manifest": manifest, "requests": build_requests(manifest)}, ensure_ascii=False, indent=2))
        return 0
    print(json.dumps(apply_requests(build_requests(manifest), args.base_url, args.token), ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())