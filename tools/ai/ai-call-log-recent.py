# -*- coding: utf-8 -*-
"""只读：列出指定时间窗内的 ai_call_logs 明细，用于核对一次请求是否落多行。"""

import pathlib
import sys

import pymysql

ROOT = pathlib.Path(__file__).resolve().parents[2]


def connect():
    env = {}
    for line in (ROOT / ".env").read_text(encoding="utf-8", errors="replace").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            key, _, value = line.partition("=")
            env[key.strip()] = value.strip().strip('"').strip("'")
    user = env.get("MYSQL_APP_USER") or "root"
    pwd = env.get("MYSQL_APP_PASSWORD") if user != "root" else env.get("MYSQL_ROOT_PASSWORD")
    return pymysql.connect(host="127.0.0.1", port=3306, user=user, password=pwd,
                           database=env.get("MYSQL_DATABASE", "ai_course_platform"),
                           charset="utf8mb4", cursorclass=pymysql.cursors.DictCursor)


minutes = int(sys.argv[1]) if len(sys.argv) > 1 else 30
with connect() as conn, conn.cursor() as cur:
    cur.execute("""
        SELECT id, scene, provider, model, success, fallback_used, fallback_reason,
               duration_ms, LEFT(COALESCE(error_msg,''),60) msg, trace_id, created_at
        FROM ai_call_logs
        WHERE created_at >= NOW() - INTERVAL %s MINUTE
        ORDER BY id DESC LIMIT 40""", (minutes,))
    for row in cur.fetchall():
        print(row)