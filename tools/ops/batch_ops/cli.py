# -*- coding: utf-8 -*-
"""命令行入口：plan / apply / verify / rollback。"""
from __future__ import annotations

import argparse
import json
import os
import sys
import uuid
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, Optional, Sequence, Tuple

from .client import ApiClient
from .common import DEFAULT_BASE_URL, DEFAULT_TIMEOUT, BatchError
from .execute import apply_plan, rollback_ledger
from .manifest import load_manifest, normalize_manifest
from .planning import build_plan, collect_remote_state
from .verify import verify_manifest

ROOT = Path(__file__).resolve().parents[3]


def _credentials(args: argparse.Namespace) -> Tuple[str, str]:
    username = args.username or os.environ.get("AICOURSE_USERNAME") or ""
    password = args.password or os.environ.get("AICOURSE_PASSWORD") or ""
    if not username:
        raise BatchError("缺少用户名：用 --username 或 AICOURSE_USERNAME")
    if not password:
        if sys.stdin.isatty():
            import getpass
            password = getpass.getpass(f"{username} 的密码：")
        else:
            raise BatchError("缺少密码：用 AICOURSE_PASSWORD 或 --password（不建议在命令行明文传）")
    return username, password


def _write_json(path: Optional[str], payload: Dict[str, Any]) -> None:
    if not path:
        return
    p = Path(path)
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def _print_summary(title: str, payload: Dict[str, Any]) -> None:
    summary = payload.get("summary") or {}
    print(title)
    print("  " + "，".join(f"{k}={v}" for k, v in summary.items()))
    for problem in (payload.get("errors") or [])[:20]:
        print(f"  ERROR {problem}")
    for warning in (payload.get("warnings") or [])[:20]:
        print(f"  WARN  {warning}")


def merge_manifest_issues(plan: Dict[str, Any], errors: Sequence[str],
                          warnings: Sequence[str]) -> Dict[str, Any]:
    """清单校验错误必须阻断 apply/verify，不能降级成 warning。"""
    plan["errors"] = list(errors) + list(plan.get("errors") or [])
    plan["warnings"] = list(warnings) + list(plan.get("warnings") or [])
    summary = plan.setdefault("summary", {})
    summary["errors"] = len(plan["errors"])
    summary["warnings"] = len(plan["warnings"])
    return plan


def _load_ledger(path: str) -> Dict[str, Any]:
    p = Path(path)
    try:
        data = json.loads(p.read_text(encoding="utf-8"))
    except FileNotFoundError as exc:
        raise BatchError(f"ledger 不存在：{p}") from exc
    except json.JSONDecodeError as exc:
        raise BatchError(f"ledger 不是合法 JSON：{p}") from exc
    if not isinstance(data, dict) or not isinstance(data.get("actions"), list):
        raise BatchError("ledger 缺少 actions 数组")
    return data


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="ai-course-platform 批量运维（SC-06）")
    sub = parser.add_subparsers(dest="command", required=True)

    def common(p: argparse.ArgumentParser, manifest_required: bool = True) -> None:
        if manifest_required:
            p.add_argument("--manifest", required=True, help="批量清单 JSON")
        p.add_argument("--base-url", default=os.environ.get("AICOURSE_BASE_URL", DEFAULT_BASE_URL))
        p.add_argument("--username", default=os.environ.get("AICOURSE_USERNAME"))
        p.add_argument("--password", default=os.environ.get("AICOURSE_PASSWORD"),
                       help="不建议明文传；优先用 AICOURSE_PASSWORD")
        p.add_argument("--report", help="输出 JSON 报告路径")
        p.add_argument("--timeout", type=int, default=DEFAULT_TIMEOUT)

    plan = sub.add_parser("plan", help="只读盘点并生成计划（默认）")
    common(plan)
    apply_p = sub.add_parser("apply", help="执行计划（必须 --apply --yes）")
    common(apply_p)
    apply_p.add_argument("--apply", action="store_true", help="确认写操作")
    apply_p.add_argument("--yes", action="store_true", help="二次确认")
    apply_p.add_argument("--ledger", help="ledger 路径；默认 logs/batch-ops/<runId>.json")
    apply_p.add_argument("--no-auto-rollback", action="store_true", help="失败时不自动补偿")
    verify = sub.add_parser("verify", help="只读复查")
    common(verify)
    rollback = sub.add_parser("rollback", help="按 ledger 补偿")
    common(rollback, manifest_required=False)
    rollback.add_argument("--ledger", required=True)
    rollback.add_argument("--dry-run", action="store_true")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        manifest: Optional[Dict[str, Any]] = None
        manifest_path: Optional[Path] = None
        if getattr(args, "manifest", None):
            raw, manifest_path = load_manifest(args.manifest)
            manifest, errors, warnings = normalize_manifest(raw, manifest_path)
        else:
            errors, warnings = [], []
        username, password = _credentials(args)
        client = ApiClient(args.base_url, args.timeout)
        user = client.login(username, password)
        print(f"登录成功：{user.get('username') or username} (id={user.get('id')})")

        if args.command == "plan":
            remote = collect_remote_state(client)
            plan = build_plan(manifest, remote, manifest_path)
            plan = merge_manifest_issues(plan, errors, warnings)
            _print_summary("PLAN", plan)
            _write_json(args.report, plan)
            return 0 if not plan["errors"] else 1

        if args.command == "apply":
            if not args.apply or not args.yes:
                raise BatchError("apply 需要同时传 --apply --yes；先用 plan 审阅")
            remote = collect_remote_state(client)
            plan = build_plan(manifest, remote, manifest_path)
            plan = merge_manifest_issues(plan, errors, warnings)
            if plan["errors"]:
                _print_summary("PLAN BLOCKED", plan)
                _write_json(args.report, plan)
                return 1
            run_id = datetime.now().strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:6]
            ledger_path = Path(args.ledger) if args.ledger else ROOT / "logs" / "batch-ops" / f"{run_id}.json"
            try:
                ledger = apply_plan(client, plan, ledger_path)
            except Exception as exc:
                ledger = json.loads(ledger_path.read_text(encoding="utf-8")) if ledger_path.exists() else {
                    "runId": run_id, "actions": [], "status": "FAILED"}
                print(f"APPLY FAILED: {exc}")
                if not args.no_auto_rollback:
                    rb = rollback_ledger(client, ledger)
                    print("自动补偿：")
                    print("  " + "，".join(f"{k}={v}" for k, v in rb["summary"].items()))
                    for row in rb["results"]:
                        if row["status"] in {"MANUAL", "FAILED"}:
                            print(f"  {row['status']} {row['kind']}: {row.get('reason', '')}")
                _write_json(args.report, {"mode": "APPLY_FAILED", "error": str(exc), "ledger": ledger})
                return 1
            print(f"APPLY SUCCESS ledger={ledger_path}")
            _print_summary("APPLY", {"summary": {
                "actions": len(ledger["actions"]),
                "courses": sum(1 for a in ledger["actions"] if a["kind"] == "course_create"),
                "resources": sum(1 for a in ledger["actions"] if a["kind"] == "resource_create"),
                "classes": sum(1 for a in ledger["actions"] if a["kind"] == "class_create"),
            }})
            _write_json(args.report, ledger)
            return 0

        if args.command == "verify":
            remote = collect_remote_state(client)
            plan = build_plan(manifest, remote, manifest_path)
            plan = merge_manifest_issues(plan, errors, warnings)
            if plan["errors"]:
                _print_summary("VERIFY BLOCKED", plan)
                _write_json(args.report, plan)
                return 1
            result = verify_manifest(client, manifest, plan)
            _print_summary("VERIFY", result)
            _write_json(args.report, result)
            return 0 if result["summary"]["failed"] == 0 else 1

        if args.command == "rollback":
            ledger = _load_ledger(args.ledger)
            if args.base_url:
                ledger["baseUrl"] = args.base_url
            result = rollback_ledger(client, ledger, dry_run=args.dry_run)
            _print_summary("ROLLBACK", result)
            _write_json(args.report, result)
            return 0 if result["summary"]["failed"] == 0 else 1

        parser.error(f"未知命令：{args.command}")
        return 2
    except BatchError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1
