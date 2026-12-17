# -*- coding: utf-8 -*-
"""SC-11 院系推广只读就绪审计。

读取当前 MySQL 的启用院系与启用课程，对照「3 院系 / 10 课程」输出规模差距；
真实教师采纳率/SLA 必须由试点运行采集，本脚本不伪造、不写入任何数据。
"""
from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_TARGETS = {"colleges": 3, "courses": 10}


def evaluate_pilot(colleges, courses, college_target=3, course_target=10, confirmed=None):
    """纯函数：根据启用院系/课程清单评估试点规模就绪度。"""
    active_colleges = [
        c for c in (colleges or [])
        if str(c.get("status", "ACTIVE")).upper() == "ACTIVE"
    ]
    active_courses = [
        c for c in (courses or [])
        if str(c.get("status", "")).upper() == "ACTIVE"
        and int(c.get("is_active", 1) or 0) == 1
    ]
    college_ids = {c.get("id") for c in active_colleges if c.get("id") is not None}
    covered_college_ids = {
        c.get("college_id") for c in active_courses if c.get("college_id") in college_ids
    }
    gaps = []
    if len(active_colleges) < college_target:
        gaps.append(f"启用院系 {len(active_colleges)}/{college_target}，还差 {college_target - len(active_colleges)} 个")
    if len(active_courses) < course_target:
        gaps.append(f"启用课程 {len(active_courses)}/{course_target}，还差 {course_target - len(active_courses)} 门")
    gaps.append("真实院系确认表未全部 confirmed" if not confirmed else "真实院系确认表已提交")
    scale_ready = len(active_colleges) >= college_target and len(active_courses) >= course_target
    if scale_ready and confirmed:
        status = "PILOT_SCALE_READY"
    elif scale_ready:
        status = "PILOT_SCALE_MET_CONFIRM_PENDING"
    else:
        status = "PILOT_PREP_IN_PROGRESS"
    return {
        "targets": {"colleges": college_target, "courses": course_target},
        "actual": {
            "active_colleges": len(active_colleges),
            "active_courses": len(active_courses),
            "colleges_with_active_courses": len(covered_college_ids),
        },
        "scale_ready": scale_ready,
        "confirmed": bool(confirmed),
        "adoption": "NOT_MEASURED",
        "sla": "NOT_MEASURED",
        "status": status,
        "gaps": gaps,
    }


def _read_env_file(path: Path) -> dict:
    values = {}
    if not path.exists():
        return values
    for raw in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip().strip('"').strip("'")
    return values


def load_config():
    env_file = _read_env_file(ROOT / ".env")
    host = os.environ.get("MYSQL_HOST") or env_file.get("MYSQL_HOST") or "127.0.0.1"
    port = int(os.environ.get("MYSQL_PORT") or env_file.get("MYSQL_PORT") or 3306)
    user = os.environ.get("MYSQL_USER") or env_file.get("MYSQL_USER") or "root"
    password = (
        os.environ.get("MYSQL_ROOT_PASSWORD")
        or env_file.get("MYSQL_ROOT_PASSWORD")
        or os.environ.get("MYSQL_PASSWORD")
        or env_file.get("MYSQL_PASSWORD")
        or ""
    )
    database = os.environ.get("MYSQL_DATABASE") or env_file.get("MYSQL_DATABASE") or "ai_course_platform"
    return {"host": host, "port": port, "user": user, "password": password, "database": database}


def fetch_scale(config):
    import pymysql

    conn = pymysql.connect(
        host=config["host"], port=config["port"], user=config["user"],
        password=config["password"], database=config["database"],
        charset="utf8mb4", connect_timeout=5,
    )
    try:
        with conn.cursor(pymysql.cursors.DictCursor) as cur:
            cur.execute("SELECT id, code, name, status FROM colleges ORDER BY id")
            colleges = list(cur.fetchall())
            cur.execute(
                "SELECT id, code, name, college_id, status, is_active FROM courses ORDER BY id"
            )
            courses = list(cur.fetchall())
        return colleges, courses
    finally:
        conn.close()


def load_confirmed_cohort():
    path = ROOT / "docs" / "operations" / "pilot" / "pilot-cohorts.json"
    if not path.exists():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        print(f"[pilot] 确认表读取失败：{exc}", file=sys.stderr)
        return None
    colleges = data.get("colleges") or []
    return data if colleges and all(bool(c.get("confirmed")) for c in colleges) else None


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="SC-11 院系推广只读就绪审计")
    parser.add_argument("--json", action="store_true", help="输出 JSON")
    args = parser.parse_args(argv)
    try:
        colleges, courses = fetch_scale(load_config())
    except Exception as exc:  # noqa: BLE001 - CLI 需要把连接失败转成非零退出
        print(f"[pilot] 无法读取数据库（只读审计未执行）：{type(exc).__name__}: {exc}", file=sys.stderr)
        return 2
    result = evaluate_pilot(
        colleges, courses,
        college_target=DEFAULT_TARGETS["colleges"],
        course_target=DEFAULT_TARGETS["courses"],
        confirmed=load_confirmed_cohort() is not None,
    )
    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        a = result["actual"]
        print(f"SC-11 试点就绪：{result['status']}")
        print(f"院系：{a['active_colleges']}/{result['targets']['colleges']}，"
              f"课程：{a['active_courses']}/{result['targets']['courses']}，"
              f"有课院系：{a['colleges_with_active_courses']}")
        print("SLA：未采集（需试点运行）；教师采纳率：未采集（需真实院系）")
        for gap in result["gaps"]:
            print(f"- {gap}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())