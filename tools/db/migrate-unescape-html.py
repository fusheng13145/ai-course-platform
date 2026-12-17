#!/usr/bin/env python3
"""讨论/通知历史数据 HTML 实体反转义（R-01 一次性修复）。

背景：旧实现写入时 `HtmlUtils.htmlEscape`、读出又 escape 一次，库里的正文已被实体串污染
（`&lt;`、`&amp;`），关键词搜索也搜不到原文。新口径是「原文入库、原样返回、前端插值转义」，
存量数据需要反转义。

安全默认：**不带 --apply 只做只读盘点（dry-run）**，打印各表命中行数与样例；
带 --apply 才会先 mysqldump 备份到 data/backups/（冷备根），再 UPDATE，最后复核剩余实体行数。
注意：无法区分「用户本来就想显示 &lt;」与「被转义污染」，所以必须人工确认 dry-run 报告。

用法：
    python tools/db/migrate-unescape-html.py
    python tools/db/migrate-unescape-html.py --apply
"""
from __future__ import annotations

import argparse
import datetime
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TABLES = {
    "discussion_topics": ("title", "content"),
    "discussion_posts": ("content",),
    "notifications": ("title", "content"),
}
ENTITY_CHAIN = [
    ("&lt;", "<"),
    ("&gt;", ">"),
    ("&quot;", '"'),
    ("&#39;", "'"),
    ("&#x27;", "'"),
    ("&amp;", "&"),  # 必须最后：先还原 &amp; 会把 &amp;lt; 变成 &lt; 再被误还原
]


def load_env() -> dict[str, str]:
    env: dict[str, str] = {}
    for path in (ROOT / ".env", ROOT / ".env.example"):
        if not path.exists():
            continue
        for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            k, v = line.split("=", 1)
            env.setdefault(k.strip(), v.strip().strip('"').strip("'"))
    return env


def mysql_cmd(env: dict[str, str], db: str | None = None) -> list[str]:
    if not shutil.which("mysql"):
        sys.exit("找不到 mysql 客户端（需在 PATH 中）")
    user = env.get("MYSQL_USER", "root")
    pwd = env.get("MYSQL_ROOT_PASSWORD", "")
    return [
        "mysql", "--protocol=TCP",
        "-h", env.get("MYSQL_HOST", "127.0.0.1"),
        "-P", env.get("MYSQL_PORT", "3306"),
        "-u", user, "-N", "-B",
    ] + ([f"-p{pwd}"] if pwd else []) + [db or env.get("MYSQL_DATABASE", "ai_course_platform")]


def run(env: dict[str, str], sql: str, db: str | None = None) -> str:
    proc = subprocess.run(mysql_cmd(env, db) + ["-e", sql], capture_output=True, text=True, encoding="utf-8")
    if proc.returncode != 0:
        sys.exit(f"mysql 执行失败：{proc.stderr.strip()}")
    return proc.stdout


def count_rows(env: dict[str, str], table: str, cols: tuple[str, ...]) -> int:
    cond = " OR ".join(f"`{c}` LIKE '%&%'" for c in cols)
    out = run(env, f"SELECT COUNT(*) FROM `{table}` WHERE {cond};").strip()
    return int(out or 0)


def sample(env: dict[str, str], table: str, cols: tuple[str, ...], limit: int = 5) -> str:
    cond = " OR ".join(f"`{c}` LIKE '%&%'" for c in cols)
    fields = "id, " + ", ".join(f"LEFT(`{c}`, 80)" for c in cols)
    return run(env, f"SELECT {fields} FROM `{table}` WHERE {cond} LIMIT {limit};")


def unescape_expr(col: str) -> str:
    expr = f"`{col}`"
    for entity, raw in ENTITY_CHAIN:
        # SQL 字符串里的单引号要写成两个；否则 REPLACE(...,'&#39;',''') 直接语法错误
        safe_raw = raw.replace("'", "''")
        expr = f"REPLACE({expr}, '{entity}', '{safe_raw}')"
    return expr


def backup(env: dict[str, str]) -> Path:
    if not shutil.which("mysqldump"):
        sys.exit("找不到 mysqldump，无法安全备份，已中止")
    # 备份写冷备根（docs/部署文档.md §4），不再落仓库根 backups/，避免与运行期数据根分叉。
    outdir = ROOT / "data" / "backups"
    outdir.mkdir(parents=True, exist_ok=True)
    path = outdir / f"before-html-unescape-{datetime.datetime.now():%Y%m%d-%H%M%S}.sql"
    pwd = env.get("MYSQL_ROOT_PASSWORD", "")
    cmd = [
        "mysqldump", "--protocol=TCP", "--single-transaction",
        "-h", env.get("MYSQL_HOST", "127.0.0.1"),
        "-P", env.get("MYSQL_PORT", "3306"),
        "-u", env.get("MYSQL_USER", "root"),
    ] + ([f"-p{pwd}"] if pwd else []) + [
        env.get("MYSQL_DATABASE", "ai_course_platform"),
        *TABLES.keys(),
    ]
    with path.open("w", encoding="utf-8") as fh:
        proc = subprocess.run(cmd, stdout=fh, stderr=subprocess.PIPE, text=True)
    if proc.returncode != 0:
        path.unlink(missing_ok=True)
        sys.exit(f"mysqldump 失败：{proc.stderr.strip()}")
    return path


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true", help="实际执行（默认只做 dry-run 盘点）")
    args = parser.parse_args()
    env = load_env()

    total = 0
    for table, cols in TABLES.items():
        n = count_rows(env, table, cols)
        total += n
        print(f"[dry-run] {table}: {n} 行含 HTML 实体")
        if n:
            print(sample(env, table, cols))
    print(f"[dry-run] 合计 {total} 行；{'开始执行' if args.apply else '未改任何数据'}")

    if not args.apply:
        print("确认无误后运行：python tools/db/migrate-unescape-html.py --apply")
        return
    if total == 0:
        print("无需迁移")
        return

    bk = backup(env)
    print(f"[backup] {bk}")

    for table, cols in TABLES.items():
        assignments = ", ".join(f"`{c}` = {unescape_expr(c)}" for c in cols)
        cond = " OR ".join(f"`{c}` LIKE '%&%'" for c in cols)
        run(env, f"UPDATE `{table}` SET {assignments} WHERE {cond};")
        print(f"[apply] {table} 已更新")

    left = sum(count_rows(env, t, c) for t, c in TABLES.items())
    print(f"[verify] 剩余含实体行数：{left}（应为 0）")
    if left:
        sys.exit(1)


if __name__ == "__main__":
    main()
