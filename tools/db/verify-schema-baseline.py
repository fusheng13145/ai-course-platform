# -*- coding: utf-8 -*-
"""D-01：验证压缩结构基线能独立重建出与当前迁移链一致的库结构。

用法（仓库根）：
    python tools/db/verify-schema-baseline.py [--baseline PATH] [--database ai_course_platform]

判定：在临时库执行基线 SQL，比较表/列/索引/触发器/例程集合与目标库一致；临时库随后删除。
不打印口令；MYSQL_ROOT_PASSWORD 从 .env 读取并仅放入子进程环境变量。
"""
from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MYSQL = Path(r"C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe")


def load_env(root: Path) -> dict[str, str]:
    env: dict[str, str] = {}
    p = root / ".env"
    if not p.exists():
        return env
    for line in p.read_text(encoding="utf-8").splitlines():
        s = line.strip()
        if s and not s.startswith("#") and "=" in s:
            k, v = s.split("=", 1)
            env[k.strip()] = v.strip().strip('"').strip("'")
    return env


def run_mysql(sql: str, db: str | None = None) -> str:
    env = os.environ.copy()
    env["MYSQL_PWD"] = load_env(ROOT).get("MYSQL_ROOT_PASSWORD", "")
    cmd = [str(MYSQL), "-uroot", "--batch", "--skip-column-names", "--default-character-set=utf8mb4"]
    if db:
        cmd.append(db)
    p = subprocess.run(cmd, input=sql.encode("utf-8"), stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=env)
    if p.returncode != 0:
        raise RuntimeError(p.stderr.decode("utf-8", "replace")[:500])
    return p.stdout.decode("utf-8", "replace")


def schema_signature(db: str) -> dict[str, list[str]]:
    q = f"""
    SELECT 'col', TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, IFNULL(COLUMN_DEFAULT,'<NULL>'), IFNULL(EXTRA,'')
    FROM information_schema.COLUMNS WHERE TABLE_SCHEMA='{db}' AND TABLE_NAME<>'flyway_schema_history' ORDER BY TABLE_NAME, ORDINAL_POSITION;
    SELECT 'idx', TABLE_NAME, INDEX_NAME, NON_UNIQUE, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)
    FROM information_schema.STATISTICS WHERE TABLE_SCHEMA='{db}' AND TABLE_NAME<>'flyway_schema_history' GROUP BY TABLE_NAME, INDEX_NAME, NON_UNIQUE ORDER BY TABLE_NAME, INDEX_NAME;
    SELECT 'trg', TRIGGER_NAME, EVENT_MANIPULATION, EVENT_OBJECT_TABLE, ACTION_TIMING
    FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA='{db}' ORDER BY TRIGGER_NAME;
    SELECT 'rtn', ROUTINE_NAME, ROUTINE_TYPE FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA='{db}' ORDER BY ROUTINE_NAME;
    """
    # mysql --batch without -e needs stdin; run sequential statements via single input
    out = run_mysql(q, db)
    groups: dict[str, list[str]] = {"col": [], "idx": [], "trg": [], "rtn": []}
    for line in out.splitlines():
        parts = line.split("\t")
        if parts:
            groups.setdefault(parts[0], []).append("\t".join(parts[1:]))
    return groups


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--baseline", default=str(ROOT / "backend/src/main/resources/db/baseline/V1__baseline.sql"))
    ap.add_argument("--database", default="ai_course_platform")
    args = ap.parse_args()
    baseline = Path(args.baseline)
    if not baseline.exists():
        print(f"FAIL baseline missing: {baseline}")
        return 2
    sql = baseline.read_text(encoding="utf-8")
    tmp = "aicourse_baseline_verify"
    try:
        run_mysql(f"DROP DATABASE IF EXISTS {tmp}; CREATE DATABASE {tmp} CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;")
        run_mysql(sql, tmp)
        expected = schema_signature(args.database)
        actual = schema_signature(tmp)
        ok = True
        for key in ("col", "idx", "trg", "rtn"):
            if expected[key] != actual[key]:
                ok = False
                missing = sorted(set(expected[key]) - set(actual[key]))[:5]
                extra = sorted(set(actual[key]) - set(expected[key]))[:5]
                print(f"MISMATCH {key}: missing={missing} extra={extra}")
            else:
                print(f"OK {key}: {len(expected[key])}")
        print("RESULT", "PASS" if ok else "FAIL")
        return 0 if ok else 1
    finally:
        try:
            run_mysql(f"DROP DATABASE IF EXISTS {tmp};")
        except Exception:
            pass


if __name__ == "__main__":
    sys.exit(main())