# -*- coding: utf-8 -*-
"""只读排查 ai_call_logs 中超阈值场景的失败/延迟分布（不打印任何口令）。"""

import os
import re
from pathlib import Path

import pymysql

ROOT = Path(__file__).resolve().parents[2]


def load_env() -> dict:
    env = {}
    env_path = ROOT / ".env"
    if not env_path.exists():
        return env
    for line in env_path.read_text(encoding="utf-8", errors="replace").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        env[key.strip()] = value.strip().strip('"').strip("'")
    return env


def connect():
    env = load_env()
    user = env.get("MYSQL_APP_USER") or "root"
    pwd = env.get("MYSQL_APP_PASSWORD") if user != "root" else env.get("MYSQL_ROOT_PASSWORD")
    return pymysql.connect(host="127.0.0.1", port=3306, user=user, password=pwd,
                           database=env.get("MYSQL_DATABASE", "ai_course_platform"),
                           charset="utf8mb4", cursorclass=pymysql.cursors.DictCursor)


def q(cur, sql, args=None):
    cur.execute(sql, args or ())
    return cur.fetchall()


def main() -> None:
    conn = connect()
    with conn:
        with conn.cursor() as cur:
            print("== 场景总体（30 天）")
            for row in q(cur, """
                SELECT scene, COUNT(*) calls, ROUND(AVG(success),3) successRate,
                       ROUND(AVG(duration_ms)) avgMs, MAX(duration_ms) maxMs,
                       SUM(fallback_used=1) fallbacks
                FROM ai_call_logs
                WHERE created_at >= NOW() - INTERVAL 30 DAY
                GROUP BY scene ORDER BY calls DESC"""):
                print(row)

            print("\n== 按模型/供应商拆分（仅三个 BREACH 场景）")
            for row in q(cur, """
                SELECT scene, provider, model, COUNT(*) calls, ROUND(AVG(success),3) successRate,
                       ROUND(AVG(duration_ms)) avgMs, MAX(duration_ms) maxMs,
                       SUM(fallback_used=1) fallbacks,
                       MIN(created_at) first_at, MAX(created_at) last_at
                FROM ai_call_logs
                WHERE created_at >= NOW() - INTERVAL 30 DAY
                  AND scene IN ('LEARNING_ADVICE','QA_STREAM','WEAK_POINTS')
                GROUP BY scene, provider, model ORDER BY scene, calls DESC"""):
                print(row)

            print("\n== 失败原因分布（error_code/error 前缀）")
            for row in q(cur, """
                SELECT scene, LEFT(COALESCE(error_msg,''),40) code, COUNT(*) n,
                       MIN(created_at) first_at, MAX(created_at) last_at
                FROM ai_call_logs
                WHERE created_at >= NOW() - INTERVAL 30 DAY AND success = 0
                  AND scene IN ('LEARNING_ADVICE','QA_STREAM','WEAK_POINTS')
                GROUP BY scene, code ORDER BY n DESC LIMIT 20"""):
                print(row)

            print("\n== 耗时分位（成功/失败分开）")
            for row in q(cur, """
                SELECT scene, success, COUNT(*) n,
                       ROUND(AVG(duration_ms)) avgMs,
                       ROUND(MIN(duration_ms)) minMs,
                       ROUND(MAX(duration_ms)) maxMs
                FROM ai_call_logs
                WHERE created_at >= NOW() - INTERVAL 30 DAY
                  AND scene IN ('LEARNING_ADVICE','QA_STREAM','WEAK_POINTS')
                GROUP BY scene, success ORDER BY scene, success"""):
                print(row)

            print("\n== 最近 10 条失败样本")
            for row in q(cur, """
                SELECT id, scene, provider, model, duration_ms, LEFT(COALESCE(error_msg,''),120) msg, created_at
                FROM ai_call_logs
                WHERE created_at >= NOW() - INTERVAL 30 DAY AND success = 0
                  AND scene IN ('LEARNING_ADVICE','QA_STREAM','WEAK_POINTS')
                ORDER BY id DESC LIMIT 10"""):
                print(row)


if __name__ == "__main__":
    main()
