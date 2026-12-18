"""只读探针：列出课程与所属学院，用于院系级阈值视图的真实联调（口令只读自 .env，从不打印）。

用法：
    python tools/ai/college-probe.py
"""
import pathlib
import sys

import pymysql

ROOT = pathlib.Path(__file__).resolve().parents[2]


def env(path=ROOT / ".env"):
    values = {}
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        values[key.strip()] = value.strip().strip('"').strip("'")
    return values


def main():
    cfg = env()
    user = cfg.get("MYSQL_APP_USER") or "root"
    password = cfg.get("MYSQL_APP_PASSWORD") or cfg.get("MYSQL_ROOT_PASSWORD")
    conn = pymysql.connect(host="127.0.0.1", port=3306, user=user, password=password,
                           database=cfg.get("MYSQL_DATABASE", "ai_course_platform"),
                           charset="utf8mb4", cursorclass=pymysql.cursors.DictCursor)
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT id, name, college_id FROM courses ORDER BY id")
            for row in cur.fetchall():
                print({"courseId": row["id"], "name": row["name"], "collegeId": row["college_id"]})
            cur.execute("SELECT id, name FROM colleges ORDER BY id")
            for row in cur.fetchall():
                print({"collegeId": row["id"], "college": row["name"]})
    finally:
        conn.close()


if __name__ == "__main__":
    sys.exit(main())