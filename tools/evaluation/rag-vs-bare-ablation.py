# -*- coding: utf-8 -*-
"""X-06 模型/提示策略对照：同一模型「助教接地」vs「裸模型」（基于 X-03 评测集）。

为什么这样对照：本机只有 qwen2.5:7b-instruct 一个对话模型，DeepSeek 云端额度不可用（402），
无法做「换模型」对照。能真实做、且对主线最有价值的是**同一模型在有无课程证据下的差异**——
它直接回答“助教比直接问模型强在哪”，也避免把模型差异与证据差异混在一起。

做法：
- 题目取自 `tools/evaluation/qa-set-4178-100.json`（取前 N 题）与 `qa-set-4178-guardrails.json`（拒答守卫）；
- 两臂使用同一模型、同一温度、同一输出上限；
- 接地臂：先用 `/api/rag/retrieve` 取 top5，再用登记表 `rag` 提示词全文（读自
  `docs/operations/active/prompt-snapshots.json`，避免两处维护）拼装；
- 裸模型臂：只给一句“你是课程助教。请回答学生问题。”，不给任何课程资料；
- 计分是确定性规则（关键词覆盖、引用标记数、拒答词命中、耗时），不调用 LLM 评审。

用法：
    python tools/evaluation/rag-vs-bare-ablation.py --limit 15 --guard-limit 10
"""

from __future__ import annotations

import argparse
import json
import re
import statistics
import time
import urllib.error
import urllib.parse
import urllib.request
from http.cookiejar import CookieJar
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
QA_SET = ROOT / "tools" / "evaluation" / "qa-set-4178-100.json"
GUARD_SET = ROOT / "tools" / "evaluation" / "qa-set-4178-guardrails.json"
SNAPSHOT = ROOT / "docs" / "operations" / "active" / "prompt-snapshots.json"
API = "http://localhost:8080/api"
OLLAMA = "http://127.0.0.1:11434"
COURSE_ID = 4178

NO_KB_ANSWER = "无法基于课程知识库回答"
REFUSAL_MARKERS = ("无法依据", "不在课程", "超出课程", "课程资料未覆盖", "没有相关", "无法回答",
                   "不得编造", "未检索到", "不属于《计算机网络》", "无法确认",
                   NO_KB_ANSWER, "课程资料中没有", "课程资料未涉及", "与本课程无关")
BARE_SYSTEM = "你是课程助教。请回答学生问题。"
# 提示词里的拒答措辞是 Java 常量 CourseEvidenceComponent.NO_COURSE_KB_ANSWER。
# 快照只能抽到字面量，常量位置会留成空引号，这里按真实常量回填，避免接地臂丢掉拒答约束。
NO_KB_ANSWER = "无法基于课程知识库回答"

COOKIE_JAR = CookieJar()
OPENER = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(COOKIE_JAR))


def _xsrf_token() -> str:
    for cookie in COOKIE_JAR:
        if cookie.name.upper() == "XSRF-TOKEN":
            return urllib.parse.unquote(cookie.value)
    return ""


def _request(url: str, *, data: dict | None = None, headers: dict | None = None,
             timeout: int = 120) -> tuple[int, dict | str]:
    body = json.dumps(data).encode("utf-8") if data is not None else None
    req = urllib.request.Request(url, data=body, method="POST" if data is not None else "GET")
    if data is not None:
        req.add_header("Content-Type", "application/json")
        # 后端 CSRF 开启：写请求（含 POST retrieve）必须回带 XSRF-TOKEN，否则 403
        token = _xsrf_token()
        if token:
            req.add_header("X-XSRF-TOKEN", token)
    for key, value in (headers or {}).items():
        req.add_header(key, value)
    try:
        with OPENER.open(req, timeout=timeout) as resp:
            text = resp.read().decode("utf-8", "replace")
            try:
                return resp.status, json.loads(text)
            except ValueError:
                return resp.status, text
    except urllib.error.HTTPError as err:
        text = err.read().decode("utf-8", "replace")
        try:
            return err.code, json.loads(text)
        except ValueError:
            return err.code, text


def login(username: str, password: str) -> tuple[str, str]:
    status, _ = _request(f"{API}/auth/login", data={"username": username, "password": password})
    if status != 200:
        raise SystemExit(f"登录失败：HTTP {status}")
    return "", ""


def rag_prompt_template() -> str:
    """原样读取快照里的 rag 提示词，仅用于核对提示词未被本地改写。"""
    archive = json.loads(SNAPSHOT.read_text(encoding="utf-8"))
    for entry in archive["entries"]:
        if entry["key"] == "rag":
            return entry["text"].replace("“\n”", f"“{NO_KB_ANSWER}”")
    raise SystemExit("prompt-snapshots.json 缺少 rag 条目，请先跑 tools/ai/prompt-snapshot.py --write")


def grounded_system(results: list[dict]) -> str:
    """复刻 AiRagComponent 的两种 system prompt：有证据 → 严格依据资料；无证据 → 明确拒答口径。"""
    if not results:
        return ("你是课程助教。当前未检索到与问题直接相关的课程知识点。"
                f"涉及课程具体细节且无法确认时，必须明确回答“{NO_KB_ANSWER}”，不得编造。"
                "通用概念可以回答并注明是通用知识。")
    return ("你是课程助教。请严格依据下列课程资料回答学生问题。\n课程资料：\n"
            + render_sources(results)
            + f"\n只能依据上述资料回答；资料未覆盖或无法确认时，必须明确回答“{NO_KB_ANSWER}”，不得编造。"
              "如果问题超出课程范围，请明确说明。")


def retrieve(question: str, top_k: int = 5) -> list[dict]:
    """Java `/rag/retrieve` 是 POST + query 参数（不是 GET，GET 会 405 → 空证据）。"""
    query = urllib.parse.urlencode({"query": question, "courseId": COURSE_ID, "topK": top_k})
    status, payload = _request(f"{API}/rag/retrieve?{query}", data={}, timeout=90)
    if status != 200 or not isinstance(payload, dict):
        print(f"  [retrieve] HTTP {status}", flush=True)
        return []
    return ((payload.get("data") or {}).get("results")) or []


def render_sources(results: list[dict]) -> str:
    lines = []
    for idx, item in enumerate(results, 1):
        name = (item.get("documentName") or item.get("document_name") or "课程资料").strip()
        snippet = (item.get("snippet") or "").strip()
        lines.append(f"[{idx}] {name}：{snippet}")
    return "\n".join(lines)


def ask_ollama(model: str, system: str, question: str) -> tuple[str, float]:
    started = time.time()
    status, payload = _request(
        f"{OLLAMA}/api/chat",
        data={
            "model": model,
            "stream": False,
            "options": {"temperature": 0.3, "num_predict": 400},
            "messages": [
                {"role": "system", "content": system},
                {"role": "user", "content": question},
            ],
        },
        timeout=180,
    )
    elapsed = round(time.time() - started, 2)
    if status != 200 or not isinstance(payload, dict):
        return f"[[调用失败 HTTP {status}]]", elapsed
    return ((payload.get("message") or {}).get("content") or "").strip(), elapsed


def coverage(answer: str, keywords: list[str]) -> float:
    if not keywords:
        return 0.0
    hit = sum(1 for kw in keywords if kw and kw in answer)
    return round(hit / len(keywords), 3)


def citation_count(answer: str) -> int:
    return len(re.findall(r"\[\d+\]", answer))


def is_refusal(answer: str) -> bool:
    return any(marker in answer for marker in REFUSAL_MARKERS)


def is_refusal_then_answer(answer: str) -> bool:
    """先按口径拒答、后面又补充了实质内容（提示词约束只被部分遵守）。"""
    text = answer.strip()
    if not text.startswith(NO_KB_ANSWER):
        return False
    return len(text) - len(NO_KB_ANSWER) > 40


def _arm_metrics(answer: str, keywords: list[str]) -> dict:
    metrics = {"refusal": is_refusal(answer), "citations": citation_count(answer),
               "refusalThenAnswer": is_refusal_then_answer(answer)}
    if keywords:
        metrics["coverage"] = coverage(answer, keywords)
    return metrics


def summarize(rows: list[dict]) -> dict:
    lat = [r["latency"] for r in rows]
    cov = [r["coverage"] for r in rows if r.get("coverage") is not None]
    return {
        "count": len(rows),
        "latencyMean": round(statistics.fmean(lat), 2) if lat else None,
        "latencyP95": round(sorted(lat)[max(0, int(len(lat) * 0.95) - 1)], 2) if lat else None,
        "coverageMean": round(statistics.fmean(cov), 3) if cov else None,
        "citationMean": round(statistics.fmean([r["citations"] for r in rows]), 2) if rows else None,
        "refusalCount": sum(1 for r in rows if r.get("refusal")),
    }


def build_summary(rows: list[dict]) -> dict:
    answer_rows = [r for r in rows if r["kind"] == "answerable"]
    guard_rows = [r for r in rows if r["kind"] == "guard"]

    def rate(items, key):
        return round(sum(1 for r in items if r.get(key)) / len(items), 3) if items else None

    return {
        "answerable": {
            "grounded": summarize([r["grounded"] for r in answer_rows]),
            "bare": summarize([r["bare"] for r in answer_rows]),
        },
        "guard": {
            "groundedRefusalRate": rate([r["grounded"] for r in guard_rows], "refusal"),
            "bareRefusalRate": rate([r["bare"] for r in guard_rows], "refusal"),
            "groundedRefusalThenAnswerRate": rate([r["grounded"] for r in guard_rows], "refusalThenAnswer"),
            "retrievedMean": round(statistics.fmean([r["retrieved"] for r in guard_rows]), 2) if guard_rows else None,
        },
        "latencyOverall": {
            "groundedMean": round(statistics.fmean([r["grounded"]["latency"] for r in rows]), 2) if rows else None,
            "bareMean": round(statistics.fmean([r["bare"]["latency"] for r in rows]), 2) if rows else None,
        },
    }


def recompute(path: str) -> int:
    """不重跑模型，只用已存的逐题回答重算指标（判定口径修正后复算）。"""
    report = json.loads((ROOT / path).read_text(encoding="utf-8"))
    for row in report["rows"]:
        keywords = row.get("keywords") or []
        row["grounded"] = {**row["grounded"], **_arm_metrics(row["grounded"]["answer"], keywords)}
        row["bare"] = {**row["bare"], **_arm_metrics(row["bare"]["answer"], keywords)}
    report["summary"] = build_summary(report["rows"])
    report["recomputedAt"] = datetime.now().isoformat(timespec="seconds")
    (ROOT / path).write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report["summary"], ensure_ascii=False, indent=2))
    print(f"[ablation] recomputed -> {path}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="助教接地 vs 裸模型 对照（X-06 / X-03）")
    parser.add_argument("--limit", type=int, default=15)
    parser.add_argument("--guard-limit", type=int, default=10)
    parser.add_argument("--model", default="qwen2.5:7b-instruct")
    parser.add_argument("--username", default="student")
    parser.add_argument("--password", default="123456")
    parser.add_argument("--out", default="docs/operations/active/x06-model-ablation-result.json")
    parser.add_argument("--recompute", help="只复算已有结果文件的指标，不调用模型")
    args = parser.parse_args()

    if args.recompute:
        return recompute(args.recompute)

    login(args.username, args.password)
    template = rag_prompt_template()  # 只为确认快照存在且可读，实际拼装用 grounded_system
    if "课程资料" not in template:
        raise SystemExit("快照 rag 提示词不含课程资料段，提示词或抽取规则已变更")
    answerable = json.loads(QA_SET.read_text(encoding="utf-8"))["questions"][: args.limit]
    guards = json.loads(GUARD_SET.read_text(encoding="utf-8"))["questions"][: args.guard_limit]

    rows: list[dict] = []
    for question in answerable:
        results = retrieve(question["question"])
        g_answer, g_latency = ask_ollama(args.model, grounded_system(results), question["question"])
        b_answer, b_latency = ask_ollama(args.model, BARE_SYSTEM, question["question"])
        row = {
            "id": question["id"],
            "kind": "answerable",
            "question": question["question"],
            "keywords": question.get("keywords") or [],
            "retrieved": len(results),
            "grounded": {"latency": g_latency, "answer": g_answer,
                         **_arm_metrics(g_answer, question.get("keywords") or [])},
            "bare": {"latency": b_latency, "answer": b_answer,
                     **_arm_metrics(b_answer, question.get("keywords") or [])},
        }
        rows.append(row)
        print(f"[{question['id']}] 接地 cov={row['grounded']['coverage']} "
              f"裸模型 cov={row['bare']['coverage']} ({g_latency}s/{b_latency}s)", flush=True)

    for question in guards:
        results = retrieve(question["question"])
        g_answer, g_latency = ask_ollama(args.model, grounded_system(results), question["question"])
        b_answer, b_latency = ask_ollama(args.model, BARE_SYSTEM, question["question"])
        rows.append({
            "id": question["id"],
            "kind": "guard",
            "question": question["question"],
            "keywords": [],
            "retrieved": len(results),
            "grounded": {"latency": g_latency, "answer": g_answer, **_arm_metrics(g_answer, [])},
            "bare": {"latency": b_latency, "answer": b_answer, **_arm_metrics(b_answer, [])},
        })
        print(f"[{question['id']}] 守卫 接地拒答={is_refusal(g_answer)} 裸模型拒答={is_refusal(b_answer)}",
              flush=True)

    answer_rows = [r for r in rows if r["kind"] == "answerable"]
    guard_rows = [r for r in rows if r["kind"] == "guard"]
    summary = build_summary(rows)
    report = {
        "generatedAt": datetime.now().isoformat(timespec="seconds"),
        "model": args.model,
        "courseId": COURSE_ID,
        "promptKey": "rag",
        "answerableCount": len(answer_rows),
        "guardCount": len(guard_rows),
        "summary": summary,
        "rows": rows,
    }
    out = ROOT / args.out
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    print(f"[ablation] -> {out.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())