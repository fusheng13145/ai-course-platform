# -*- coding: utf-8 -*-
"""只读：打印 ai_call_logs 表结构（不打印任何口令）。"""

import pathlib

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


with connect() as conn, conn.cursor() as cur:
    cur.execute("SHOW COLUMNS FROM ai_call_logs")
    for row in cur.fetchall():
        print(row["Field"], "->", row["Type"])