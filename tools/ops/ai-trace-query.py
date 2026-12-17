# -*- coding: utf-8 -*-
"""AI 答案追溯查询（只读）。

回答一个问题：这条 AI 答案是谁、用哪个模型、基于哪些资料片段生成的？

链路：``ai_chat_messages.trace_id`` → ``ai_call_logs.trace_id``（同一次交互可能有多条模型调用）
→ ``sources_json``（RAG 来源快照）→ ``ai_chat_sessions``（会话归属）。

用法（只允许本机开发库，避免误连生产）：

    python tools/ops/ai-trace-query.py --trace 3f2a...
    python tools/ops/ai-trace-query.py --session 0f8c...
    python tools/ops/ai-trace-query.py --trace 3f2a... --json

退出码：0=查到；2=未查到；3=配置/连接失败。
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path
from typing import Any, Iterable

ROOT = Path(__file__).resolve().parents[2]
LOCAL_HOSTS = ("127.0.0.1", "localhost", "::1")

MESSAGE_SQL = """
SELECT id, session_id, role, content, trace_id, sources_json, corpus_version, created_at
FROM ai_chat_messages
WHERE {where}
ORDER BY id ASC
LIMIT %s
"""

CALL_SQL = """
SELECT id, user_id, course_id, scene, trace_id, provider, model,
       prompt_tokens, completion_tokens, duration_ms, success, error_msg, created_at
FROM ai_call_logs
WHERE trace_id IN ({marks})
ORDER BY id ASC
"""

SESSION_SQL = """
SELECT session_id, user_id, course_id, title, message_count, created_at, updated_at
FROM ai_chat_sessions
WHERE session_id = %s
"""


def load_env() -> dict[str, str]:
    """读取仓库根 .env；只用于本机开发库连接，不打印任何值。"""
    vals: dict[str, str] = {}
    env_path = ROOT / ".env"
    if not env_path.exists():
        return vals
    for line in env_path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        vals[key.strip()] = value.strip().strip('"').strip("'")
    return vals


def connect(env: dict[str, str]):
    import pymysql
    from pymysql.cursors import DictCursor

    profile = " ".join(
        env.get(k, "") for k in ("APP_ENV", "SPRING_PROFILES_ACTIVE", "SPRING_PROFILES_INCLUDE")
    ).lower()
    if "prod" in profile:
        raise SystemExit("拒绝执行：APP_ENV/SPRING_PROFILES_ACTIVE 含 prod")
    host = env.get("MYSQL_HOST", "127.0.0.1")
    if host not in LOCAL_HOSTS:
        raise SystemExit(f"拒绝执行：只允许本机开发库，当前 MYSQL_HOST={host}")
    password = env.get("MYSQL_ROOT_PASSWORD", "")
    if not password:
        raise SystemExit("缺少 MYSQL_ROOT_PASSWORD，无法连接开发库")
    return pymysql.connect(
        host=host,
        port=int(env.get("MYSQL_PORT", "3306")),
        user="root",
        password=password,
        database=env.get("MYSQL_DATABASE", "ai_course_platform"),
        charset="utf8mb4",
        cursorclass=DictCursor,
        autocommit=False,
    )


def parse_sources(raw: Any) -> list[dict[str, Any]]:
    """把 sources_json 解析为来源列表；空/非法一律返回空列表，绝不因脏数据中断追溯。"""
    if raw is None:
        return []
    if isinstance(raw, bytes):
        raw = raw.decode("utf-8", errors="replace")
    if isinstance(raw, str):
        text = raw.strip()
        if not text:
            return []
        try:
            data = json.loads(text)
        except (TypeError, ValueError):
            return []
    else:
        data = raw
    if isinstance(data, dict):
        data = data.get("sources")
    if not isinstance(data, list):
        return []
    return [item for item in data if isinstance(item, dict)]


def clip(text: Any, limit: int = 240) -> str:
    if text is None:
        return ""
    value = str(text).replace("\r\n", "\n").strip()
    return value if len(value) <= limit else value[:limit] + "…"


def build_report(
    *,
    trace_id: str | None,
    session_id: str | None,
    messages: Iterable[dict[str, Any]],
    calls: Iterable[dict[str, Any]],
    session: dict[str, Any] | None,
) -> dict[str, Any]:
    """把三张表的行拼成一份可读、可 JSON 化的追溯报告（纯函数，便于单测）。"""
    message_rows = []
    for row in messages:
        message_rows.append(
            {
                "id": row.get("id"),
                "session_id": row.get("session_id"),
                "role": row.get("role"),
                "content": row.get("content"),
                "trace_id": row.get("trace_id"),
                "corpus_version": row.get("corpus_version"),
                "created_at": str(row.get("created_at") or ""),
                "sources": parse_sources(row.get("sources_json")),
            }
        )
    call_rows = []
    for row in calls:
        call_rows.append(
            {
                "id": row.get("id"),
                "user_id": row.get("user_id"),
                "course_id": row.get("course_id"),
                "scene": row.get("scene"),
                "trace_id": row.get("trace_id"),
                "provider": row.get("provider"),
                "model": row.get("model"),
                "prompt_tokens": row.get("prompt_tokens"),
                "completion_tokens": row.get("completion_tokens"),
                "duration_ms": row.get("duration_ms"),
                "success": row.get("success"),
                "error_msg": row.get("error_msg"),
                "created_at": str(row.get("created_at") or ""),
            }
        )
    return {
        "query": {"trace_id": trace_id, "session_id": session_id},
        "session": session,
        "messages": message_rows,
        "calls": call_rows,
        "found": bool(message_rows or call_rows),
    }


def render_text(report: dict[str, Any]) -> str:
    """人读版：答案 → 来源 → 调用链。"""
    query = report["query"]
    head = query.get("trace_id") and f"trace={query['trace_id']}" or f"session={query['session_id']}"
    lines = [f"== AI 追溯：{head} =="]
    session = report.get("session")
    if session:
        lines.append(
            "会话：{sid}（user={uid}，course={cid}，title={title}，messages={count}）".format(
                sid=session.get("session_id"),
                uid=session.get("user_id"),
                cid=session.get("course_id"),
                title=session.get("title"),
                count=session.get("message_count"),
            )
        )
    else:
        lines.append("会话：未找到（会话可能已删除，消息与调用日志仍保留）")

    messages = report["messages"]
    if not messages:
        lines.append("消息：未找到")
    for msg in messages:
        lines.append("")
        lines.append(
            f"[{msg['role']}] 消息 #{msg['id']} trace={msg['trace_id'] or '-'} "
            f"corpus={msg['corpus_version'] or '-'} {msg['created_at']}"
        )
        lines.append(f"  内容：{clip(msg['content'], 600)}")
        sources = msg["sources"]
        if sources:
            lines.append(f"  来源 {len(sources)} 条：")
            for src in sources:
                name = src.get("documentName") or src.get("document_name") or "未命名文档"
                doc_id = src.get("documentId") or src.get("document_id") or "-"
                score = src.get("relevanceScore", src.get("relevance_score"))
                lines.append(f"   - [doc {doc_id}] {name}（score={score if score is not None else '-'}）")
                snippet = clip(src.get("snippet"))
                if snippet:
                    lines.append(f"     {snippet}")
        elif msg["role"] == "assistant":
            lines.append("  来源：无（纯 LLM 直答或历史数据未采集）")

    calls = report["calls"]
    lines.append("")
    if not calls:
        lines.append("调用链：未找到（trace_id 为空的历史消息无法反查）")
    else:
        lines.append(f"调用链 {len(calls)} 条：")
        for call in calls:
            lines.append(
                "   - {scene} {provider}/{model} success={ok} {pt}+{ct} tok {ms}ms {err}".format(
                    scene=call["scene"],
                    provider=call["provider"] or "-",
                    model=call["model"] or "-",
                    ok=call["success"],
                    pt=call["prompt_tokens"],
                    ct=call["completion_tokens"],
                    ms=call["duration_ms"],
                    err=f"err={clip(call['error_msg'], 120)}" if call.get("error_msg") else "",
                ).rstrip()
            )
    return "\n".join(lines)


def fetch(conn, trace_id: str | None, session_id: str | None, limit: int) -> tuple[list, list, dict | None]:
    with conn.cursor() as cur:
        if trace_id:
            cur.execute(MESSAGE_SQL.format(where="trace_id = %s"), (trace_id, limit))
        else:
            cur.execute(MESSAGE_SQL.format(where="session_id = %s"), (session_id, limit))
        messages = list(cur.fetchall())

        trace_ids = sorted({row["trace_id"] for row in messages if row.get("trace_id")})
        if trace_id:
            trace_ids = sorted(set(trace_ids) | {trace_id})
        calls: list[dict[str, Any]] = []
        if trace_ids:
            marks = ",".join(["%s"] * len(trace_ids))
            cur.execute(CALL_SQL.format(marks=marks), tuple(trace_ids))
            calls = list(cur.fetchall())

        sid = session_id or (messages[0]["session_id"] if messages else None)
        session = None
        if sid:
            cur.execute(SESSION_SQL, (sid,))
            session = cur.fetchone()
    return messages, calls, session


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="按 traceId 或会话反查 AI 答案、来源与调用链（只读）")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--trace", help="AI 交互追溯ID（32 位十六进制）")
    group.add_argument("--session", help="会话ID（查该会话全部消息及其调用链）")
    parser.add_argument("--limit", type=int, default=20, help="最多返回消息数（默认 20）")
    parser.add_argument("--json", action="store_true", help="输出 JSON（便于脚本消费）")
    args = parser.parse_args(argv)

    env = load_env()
    try:
        conn = connect(env)
    except SystemExit as exc:
        print(exc, file=sys.stderr)
        return 3
    except Exception as exc:  # 连接失败不打印密码/DSN，只给类型与原因
        print(f"连接开发库失败：{type(exc).__name__}: {exc}", file=sys.stderr)
        return 3
    try:
        messages, calls, session = fetch(conn, args.trace, args.session, max(1, args.limit))
    finally:
        conn.close()

    report = build_report(
        trace_id=args.trace,
        session_id=args.session,
        messages=messages,
        calls=calls,
        session=session,
    )
    if args.json:
        print(json.dumps(report, ensure_ascii=False, indent=2, default=str))
    else:
        print(render_text(report))
    return 0 if report["found"] else 2


if __name__ == "__main__":
    raise SystemExit(main())
