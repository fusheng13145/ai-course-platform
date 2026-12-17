# -*- coding: utf-8 -*-
"""课程工具统一命令行入口。

    python tools/course/cli.py validate  --package <dir>
    python tools/course/cli.py import    --package <dir> [--apply]
    python tools/course/cli.py export    --course-id <id> --output <dir>
    python tools/course/cli.py compile   --source <course-source.json> [--check]
    python tools/course/cli.py pipeline  plan|apply|verify --source <course-source.json> ...

`validate` / `import` / `export` 与旧脚本 `tools/course/knowledge-graph-demo-data.py` 行为一致；
`compile` 把课程源编译为数据包 + 建课清单；`pipeline` 串联建课到语料重建的完整链路。
"""
from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.course import package as pkg  # noqa: E402
from tools.course import pipeline as pipe  # noqa: E402
from tools.course import template as tpl  # noqa: E402

PACKAGE_SUBCOMMANDS = {"validate", "import", "export"}


def _add_source_argument(parser: argparse.ArgumentParser) -> None:
    parser.add_argument("--source", type=Path, required=True, help="课程源 JSON 路径")


def _add_pipeline_common(parser: argparse.ArgumentParser, *, need_auth: bool) -> None:
    _add_source_argument(parser)
    pkg._add_mysql_arguments(parser)
    parser.add_argument("--engine-url", default=pipe.DEFAULT_ENGINE_URL)
    parser.add_argument("--report", type=Path, default=None, help="把完整 JSON 报告写到该路径")
    parser.add_argument("--json", action="store_true", help="在标准输出打印完整 JSON 报告")
    if need_auth:
        parser.add_argument("--base-url", default=pipe.DEFAULT_BASE_URL)
        parser.add_argument("--username", default=None, help="教师账号（或环境变量 AI_COURSE_USERNAME）")
        parser.add_argument("--password", default=None, help="教师口令（或环境变量 AI_COURSE_PASSWORD）")


def _build_cli_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="课程知识图谱数据包与建图流水线工具")
    sub = parser.add_subparsers(dest="command", required=True)

    compile_parser = sub.add_parser("compile", help="课程源 → 图谱数据包 + batch-ops 建课清单")
    _add_source_argument(compile_parser)
    compile_parser.add_argument("--check", action="store_true", help="只比较不写；磁盘产物过期则退出码 1")

    pipeline_parser = sub.add_parser("pipeline", help="建图流水线 plan / apply / verify")
    pipe_sub = pipeline_parser.add_subparsers(dest="action", required=True)

    plan_parser = pipe_sub.add_parser("plan", help="只读盘点：校验、质量门禁、远端状态与导入预检")
    _add_pipeline_common(plan_parser, need_auth=True)

    apply_parser = pipe_sub.add_parser("apply", help="写入并执行整条建图链路（需 --yes）")
    _add_pipeline_common(apply_parser, need_auth=True)
    apply_parser.add_argument("--yes", action="store_true", help="确认写入：会写文件、写库并调用远端接口")
    apply_parser.add_argument("--admin-username", default=None)
    apply_parser.add_argument("--admin-password", default=None)

    verify_parser = pipe_sub.add_parser("verify", help="只读汇总校验")
    _add_pipeline_common(verify_parser, need_auth=True)
    return parser


def _run_compile(args: argparse.Namespace) -> int:
    source = tpl.load_source(args.source)
    errors = tpl.validate_source(source)
    if errors:
        print("ERROR: 课程源校验失败：")
        for message in errors:
            print("  - " + message)
        return 1
    artifacts = pipe.sync_artifacts(source, apply=not args.check)
    summary = {
        "source": str(args.source),
        "packageDir": artifacts["packageDir"],
        "manifestPath": artifacts["manifestPath"],
        "changed": artifacts["changed"],
        "stats": artifacts["compiled"]["stats"],
    }
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    if args.check and artifacts["changed"]:
        print("磁盘产物与课程源不一致", file=sys.stderr)
        return 1
    return 0


def _print_report(report: dict, as_json: bool) -> None:
    if as_json:
        print(json.dumps(report, ensure_ascii=False, indent=2))
        return
    print(f"mode: {report['mode']}   verdict: {report['verdict']}")
    for step in report["steps"]:
        print(f"[{step['status']:<5}] {step['id']}: {step['message']}")
    if "courseId" in report:
        print(f"courseId: {report['courseId']}")


def _resolve_admin(args: argparse.Namespace) -> tuple[str, str] | None:
    user = args.admin_username or os.environ.get("AI_COURSE_ADMIN_USERNAME")
    pwd = args.admin_password or os.environ.get("AI_COURSE_ADMIN_PASSWORD")
    if user and pwd:
        return user, pwd
    return None


def _run_pipeline(args: argparse.Namespace) -> int:
    if args.action == "apply" and not args.yes:
        print("ERROR: pipeline apply 会写文件、写库并调用远端接口，请显式加 --yes", file=sys.stderr)
        return 2
    credentials = pipe.resolve_credentials(args.username, args.password)
    if credentials is None:
        print("ERROR: 缺少教师账号：请传 --username/--password 或设置 AI_COURSE_USERNAME/AI_COURSE_PASSWORD", file=sys.stderr)
        return 2
    try:
        mysql = pkg.connection_from_args(args)
    except pkg.PackageError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2
    try:
        teacher_client = pipe.default_client_factory(args.base_url, credentials[0], credentials[1])
    except Exception as exc:  # noqa: BLE001 - 登录失败直接回报
        print(f"ERROR: 登录失败：{exc}", file=sys.stderr)
        return 2

    if args.action == "plan":
        report = pipe.run_plan(
            args.source,
            teacher_client=teacher_client,
            engine_url=args.engine_url,
            mysql=mysql,
            root=ROOT,
        )
        ok = report["verdict"] == "PLAN_READY"
    elif args.action == "verify":
        report = pipe.run_verify(
            args.source,
            teacher_client=teacher_client,
            engine_url=args.engine_url,
            mysql=mysql,
            root=ROOT,
        )
        ok = report["verdict"] == "VERIFY_OK"
    else:
        report = pipe.run_apply(
            args.source,
            teacher_client=teacher_client,
            admin_credentials=_resolve_admin(args),
            engine_url=args.engine_url,
            mysql=mysql,
            root=ROOT,
            base_url=args.base_url,
        )
        ok = report["verdict"] == "APPLY_OK"

    if args.report is not None:
        pipe.write_report(report, args.report)
    _print_report(report, getattr(args, "json", False))
    return 0 if ok else 1


def main(argv: list[str] | None = None) -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    if hasattr(sys.stderr, "reconfigure"):
        sys.stderr.reconfigure(encoding="utf-8")
    args_list = list(sys.argv[1:] if argv is None else argv)
    if args_list and args_list[0] in PACKAGE_SUBCOMMANDS:
        return pkg.main(args_list)
    args = _build_cli_parser().parse_args(args_list)
    if args.command == "compile":
        return _run_compile(args)
    if args.command == "pipeline":
        return _run_pipeline(args)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())