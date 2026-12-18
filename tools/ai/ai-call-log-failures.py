# -*- coding: utf-8 -*-
"""只读探针：按「场景 × 供应商 × 错误摘要」统计失败调用（默认最近 N 小时）。

用法：
    python tools/ai/ai-call-log-failures.py [hours]
"""

import pathlib
import sys
from collections import Counter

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
    hours = int(sys.argv[1]) if len(sys.argv) > 1 else 24
    cfg = env()
    user = cfg.get("MYSQL_APP_USER") or "root"
    password = cfg.get("MYSQL_APP_PASSWORD") or cfg.get("MYSQL_ROOT_PASSWORD")
    conn = pymysql.connect(host="127.0.0.1", port=3306, user=user, password=password,
                           database=cfg.get("MYSQL_DATABASE", "ai_course_platform"),
                           charset="utf8mb4", cursorclass=pymysql.cursors.DictCursor)
    try:
        with conn.cursor() as cur:
            cur.execute(
                """
                SELECT scene, provider, model, trace_id, error_msg
                FROM ai_call_logs
                WHERE success = 0 AND created_at >= NOW() - INTERVAL %s HOUR
                """,
                (hours,),
            )
            rows = cur.fetchall()
    finally:
        conn.close()

    counter = Counter()
    traces = {}
    for row in rows:
        msg = (row["error_msg"] or "").strip().replace("\n", " ")
        if "cancel" in msg.lower():
            kind = "CANCEL"
        elif "401" in msg:
            kind = "HTTP_401"
        elif "无法连接" in msg or "I/O error" in msg:
            kind = "NETWORK"
        elif "超时" in msg or "timeout" in msg.lower():
            kind = "TIMEOUT"
        else:
            kind = msg[:60]
        counter[(row["scene"], row["provider"], kind)] += 1
        tid = row["trace_id"] or f"row-{row['scene']}"
        traces.setdefault(tid, []).append(row)

    print(f"失败行 {len(rows)} 条 / trace {len(traces)} 个（最近 {hours} 小时）")
    for (scene, provider, kind), n in counter.most_common(20):
        print({"scene": scene, "provider": provider, "kind": kind, "rows": n})
    failed_only = [t for t, rs in traces.items() if all(r["trace_id"] for r in rs)]
    print(f"带 trace_id 的失败 trace 数：{len(failed_only)}")


if __name__ == "__main__":
    sys.exit(main())