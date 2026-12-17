#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把本地开发库整理成《计算机网络》4178 单课演示库。

设计口径：
- 只面向 127.0.0.1 开发库，显式拒绝 prod / 远程库；
- 默认 dry-run，`--apply` 才写入；`--no-clean` 可跳过非 4178 课程清理；
- 先清理非 4178 课程与 E2E/压测残留，再灌入固定的 4178 全功能演示数据；
- seed SQL 中的 INSERT 以 INSERT IGNORE 执行，重复运行不会主键冲突；
- 脚本末尾做结构校验：课程唯一、课程定义唯一、讨论已绑章节、无 PRESENT 签到状态。

用法：
    python tools/db/legacy/seed-network-demo.py
    python tools/db/legacy/seed-network-demo.py --apply
    python tools/db/legacy/seed-network-demo.py --apply --no-clean
    python tools/db/legacy/seed-network-demo.py --verify-only
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path
from typing import Iterable

import pymysql
from pymysql.cursors import DictCursor

ROOT = Path(__file__).resolve().parent.parent
SEED_SQL = ROOT / "scripts" / "sql" / "seed-network-demo-20261210.sql"
CLEANUP_SQL = ROOT / "scripts" / "sql" / "cleanup-non-network-20261210.sql"
COURSE_ID = 4178
DEFINITION_ID = 7
TEACHING_CLASS_ID = 76


def load_env() -> dict[str, str]:
    vals: dict[str, str] = {}
    env_path = ROOT / ".env"
    if env_path.exists():
        for line in env_path.read_text(encoding="utf-8", errors="ignore").splitlines():
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, value = line.split("=", 1)
            vals[key.strip()] = value.strip().strip('"').strip("'")
    return vals


def connect(env: dict[str, str]) -> pymysql.Connection:
    profile = " ".join(
        env.get(k, "") for k in ("APP_ENV", "SPRING_PROFILES_ACTIVE", "SPRING_PROFILES_INCLUDE")
    ).lower()
    if "prod" in profile:
        raise SystemExit("拒绝执行：APP_ENV/SPRING_PROFILES_ACTIVE 含 prod")
    host = env.get("MYSQL_HOST", "127.0.0.1")
    if host not in ("127.0.0.1", "localhost", "::1"):
        raise SystemExit(f"拒绝执行：只允许本机开发库，当前 MYSQL_HOST={host}")
    password = env.get("MYSQL_ROOT_PASSWORD", "")
    if not password:
        raise SystemExit("缺少 MYSQL_ROOT_PASSWORD，无法连接开发库")
    conn = pymysql.connect(
        host=host,
        port=int(env.get("MYSQL_PORT", "3306")),
        user="root",
        password=password,
        database=env.get("MYSQL_DATABASE", "ai_course_platform"),
        charset="utf8mb4",
        cursorclass=DictCursor,
        autocommit=False,
    )
    with conn.cursor() as cur:
        cur.execute("SELECT DATABASE() AS db, @@hostname AS host")
        row = cur.fetchone()
    print(f"[seed] 已连接开发库：{row['db']} @ {row['host']}")
    return conn


def split_sql(sql: str) -> list[str]:
    """按分号切 SQL，忽略注释与单/双/反引号字符串内部的符号。"""
    statements: list[str] = []
    buf: list[str] = []
    i = 0
    quote = ""
    line_comment = False
    block_comment = False
    n = len(sql)
    while i < n:
        ch = sql[i]
        nxt = sql[i + 1] if i + 1 < n else ""

        if line_comment:
            if ch == "\n":
                line_comment = False
                buf.append(ch)
            i += 1
            continue
        if block_comment:
            if ch == "*" and nxt == "/":
                block_comment = False
                i += 2
            else:
                i += 1
            continue
        if quote:
            buf.append(ch)
            if ch == quote:
                if nxt == quote:
                    buf.append(nxt)
                    i += 2
                    continue
                backslashes = 0
                j = i - 1
                while j >= 0 and sql[j] == "\\":
                    backslashes += 1
                    j -= 1
                if backslashes % 2 == 0:
                    quote = ""
            i += 1
            continue

        if ch == "-" and nxt == "-":
            line_comment = True
            i += 2
            continue
        if ch == "#":
            line_comment = True
            i += 1
            continue
        if ch == "/" and nxt == "*":
            block_comment = True
            i += 2
            continue
        if ch in ("'", '"', "`"):
            quote = ch
            buf.append(ch)
            i += 1
            continue
        if ch == ";":
            stmt = "".join(buf).strip()
            if stmt:
                statements.append(stmt)
            buf = []
            i += 1
            continue
        buf.append(ch)
        i += 1

    stmt = "".join(buf).strip()
    if stmt:
        statements.append(stmt)
    return statements


def is_control(stmt: str) -> bool:
    upper = stmt.lstrip().upper()
    return (
        upper.startswith("START TRANSACTION")
        or upper == "COMMIT"
        or upper.startswith("SET FOREIGN_KEY_CHECKS")
        or upper.startswith("SET NAMES")
    )


def make_idempotent(stmt: str) -> str:
    if re.match(r"^INSERT\s+INTO\s+", stmt, flags=re.IGNORECASE):
        return re.sub(r"^INSERT\s+INTO\s+", "INSERT IGNORE INTO ", stmt, count=1,
                      flags=re.IGNORECASE)
    return stmt


def run_script(conn: pymysql.Connection, path: Path, idempotent: bool) -> tuple[int, int]:
    text = path.read_text(encoding="utf-8")
    statements = [x for x in split_sql(text) if not is_control(x)]
    skipped = 0
    executed = 0
    with conn.cursor() as cur:
        for idx, stmt in enumerate(statements, 1):
            try:
                cur.execute(make_idempotent(stmt) if idempotent else stmt)
                executed += 1
            except pymysql.err.IntegrityError as exc:
                if idempotent and exc.args and exc.args[0] == 1062:
                    skipped += 1
                    continue
                raise RuntimeError(f"{path.name} 第 {idx} 条语句失败：{stmt[:160]}") from exc
            except Exception as exc:
                raise RuntimeError(f"{path.name} 第 {idx} 条语句失败：{stmt[:160]}") from exc
    return executed, skipped


def scalar(conn: pymysql.Connection, sql: str) -> int:
    with conn.cursor() as cur:
        cur.execute(sql)
        row = cur.fetchone()
        return int(next(iter(row.values())))


def course_id_tables(conn: pymysql.Connection) -> Iterable[str]:
    with conn.cursor() as cur:
        cur.execute(
            """SELECT table_name FROM information_schema.columns
               WHERE table_schema=DATABASE() AND column_name='course_id'
               ORDER BY table_name"""
        )
        for row in cur.fetchall():
            yield str(row.get("table_name") or row.get("TABLE_NAME"))


def verify(conn: pymysql.Connection) -> list[str]:
    failures: list[str] = []
    if scalar(conn, "SELECT COUNT(*) FROM courses") != 1:
        failures.append("courses 不是恰好 1 行")
    if scalar(conn, f"SELECT COUNT(*) FROM courses WHERE id={COURSE_ID}") != 1:
        failures.append(f"courses 缺少 {COURSE_ID}")
    if scalar(conn, "SELECT COUNT(*) FROM course_definitions") != 1:
        failures.append("course_definitions 不是恰好 1 行")
    if scalar(conn, f"SELECT COUNT(*) FROM course_definitions WHERE id={DEFINITION_ID}") != 1:
        failures.append(f"course_definitions 缺少 {DEFINITION_ID}")
    if scalar(conn, "SELECT COUNT(*) FROM teaching_classes") != 1:
        failures.append("teaching_classes 不是恰好 1 行")
    if scalar(conn, f"SELECT COUNT(*) FROM teaching_classes WHERE id={TEACHING_CLASS_ID}") != 1:
        failures.append(f"teaching_classes 缺少 {TEACHING_CLASS_ID}")

    for table in course_id_tables(conn):
        bad = scalar(
            conn,
            f"SELECT COUNT(*) FROM `{table}` WHERE course_id IS NOT NULL AND course_id <> {COURSE_ID}",
        )
        if bad:
            failures.append(f"{table} 仍有 {bad} 行非 {COURSE_ID} course_id")

    null_unbound = scalar(conn, "SELECT COUNT(*) FROM discussion_topics WHERE course_id=4178 AND chapter_id IS NULL")
    if null_unbound:
        failures.append(f"discussion_topics 仍有 {null_unbound} 条未绑章节")
    present = scalar(conn, "SELECT COUNT(*) FROM sign_in_records WHERE status='PRESENT'")
    if present:
        failures.append(f"sign_in_records 仍有 {present} 条 PRESENT（应为 SIGNED）")

    expected = {
        "course_enrollments": 60,
        "course_chapters": 30,
        "tasks": 9,
        "exam_papers": 4,
        "questions": 51,
        "resources": 20,
        "discussion_topics": 7,
        "course_groups": 10,
        "group_tasks": 5,
        "sign_ins": 6,
        "votes": 4,
    }
    for table, want in expected.items():
        got = scalar(conn, f"SELECT COUNT(*) FROM `{table}`")
        if got != want:
            failures.append(f"{table} 期望 {want}，实际 {got}")
    return failures


def print_counts(conn: pymysql.Connection) -> None:
    tables = [
        "courses", "course_definitions", "teaching_classes", "course_enrollments",
        "course_chapters", "chapter_items", "tasks", "exam_papers", "questions",
        "resources", "discussion_topics", "course_groups", "group_tasks",
        "sign_ins", "sign_in_records", "votes", "submissions", "exam_sessions",
        "grade_items", "learning_paths", "learning_path_nodes",
    ]
    with conn.cursor() as cur:
        for table in tables:
            cur.execute(f"SELECT COUNT(*) AS n FROM `{table}`")
            print(f"[seed] {table}={cur.fetchone()['n']}")


def main() -> int:
    parser = argparse.ArgumentParser(description="整理 4178 计算机网络单课演示库")
    parser.add_argument("--apply", action="store_true", help="实际写入；不加只打印计划与校验")
    parser.add_argument("--no-clean", action="store_true", help="跳过非 4178 课程清理")
    parser.add_argument("--verify-only", action="store_true", help="只读校验，不写入")
    args = parser.parse_args()

    env = load_env()
    conn = connect(env)
    try:
        print_counts(conn)
        if args.verify_only:
            failures = verify(conn)
            if failures:
                print("[seed] 校验失败：")
                for item in failures:
                    print(f"  - {item}")
                return 1
            print("[seed] 校验通过")
            return 0

        if not args.apply:
            print("[seed] dry-run：将执行清理 + seed；加 --apply 写入。")
            print(f"[seed] seed SQL：{SEED_SQL.relative_to(ROOT)}")
            print(f"[seed] cleanup SQL：{'跳过（--no-clean）' if args.no_clean else CLEANUP_SQL.relative_to(ROOT)}")
            return 0

        with conn.cursor() as cur:
            cur.execute("SET FOREIGN_KEY_CHECKS=0")
        if not args.no_clean:
            executed, skipped = run_script(conn, CLEANUP_SQL, idempotent=False)
            print(f"[seed] 清理完成：执行 {executed} 条，跳过 {skipped} 条")
        executed, skipped = run_script(conn, SEED_SQL, idempotent=True)
        print(f"[seed] seed 完成：执行 {executed} 条，重复跳过 {skipped} 条")
        conn.commit()
        print_counts(conn)
        failures = verify(conn)
        if failures:
            print("[seed] 校验失败：")
            for item in failures:
                print(f"  - {item}")
            return 1
        print("[seed] 校验通过；演示库已整理为仅 4178。")
        return 0
    except Exception:
        conn.rollback()
        raise
    finally:
        with conn.cursor() as cur:
            cur.execute("SET FOREIGN_KEY_CHECKS=1")
        conn.close()


if __name__ == "__main__":
    raise SystemExit(main())
