# -*- coding: utf-8 -*-
"""只读：核对 ai_call_logs 写入时间与数据库 NOW() 的时区偏移（JVM 与 MySQL 时区不一致会打架）。"""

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
    cur.execute("SELECT NOW() AS db_now, @@global.time_zone AS gtz, @@session.time_zone AS stz")
    print(cur.fetchone())
    cur.execute("SELECT id, scene, success, created_at FROM ai_call_logs ORDER BY id DESC LIMIT 6")
    for row in cur.fetchall():
        print(row)
    cur.execute("SELECT TIMESTAMPDIFF(SECOND, MAX(created_at), NOW()) AS lag_seconds FROM ai_call_logs")
    print(cur.fetchone())