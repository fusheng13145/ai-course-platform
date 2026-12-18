#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
AI 助教系统 · RAG 幻觉率 / 准确率评测脚本（零第三方依赖，标准库即可运行）

用法：
  1) 单次评测（先启动后端，确保 knowledge_points 已录入对应课程的知识库）：
     python evaluate.py --base http://localhost:8080/api \
         --username admin --password '你的密码' \
         --course 1 --topk 5 --tag hybrid --out results/run-hybrid.json
   * --tag 仅为结果标签（如 hybrid / bm25 / vector），便于多模式合并对比；
   * 检索模式（hybrid / bm25 / vector）由 EngineHub :8600 的知识库引擎侧配置，本端
     Java 消费侧仅经 RAG_ENABLED 开关对接，不在后端持有该模式切换键。

  2) 合并多模式结果，生成 Markdown 对比报告：
     python evaluate.py --merge results/run-bm25.json results/run-hybrid.json results/run-vector.json \
         --out results/report.md

  3) 可选 LLM-as-judge（语义级判定幻觉/正确性，OpenAI 兼容端点，如 DeepSeek）：
     设置环境变量 LLM_JUDGE_URL / LLM_JUDGE_KEY / LLM_JUDGE_MODEL 后自动启用。

指标说明：
  - recall@k      ：参考答案关键词在检索命中片段（name+description）中的覆盖率 → 检索召回质量
  - coverage      ：参考答案关键词在生成答案中的覆盖率 → 答案要点完整度（客观近似准确率）
  - refused_ratio ：答案中诚实声明「知识库未涵盖」等拒答的比例 → 低幻觉倾向信号
  - judge_correct / judge_hallucination：启用 LLM-as-judge 时的语义判定（0/1 均值）
"""
import argparse
import csv
import json
import os
import re
import sys
import time
import urllib.request
import urllib.parse
import http.cookiejar
from datetime import datetime

QA_SET = os.path.join(os.path.dirname(os.path.abspath(__file__)), "qa-set.json")
DEFAULT_BASE = "http://localhost:8080/api"
# 生成阶段的默认路径：产品问答（Java 侧检索 + LLM 生成，落 ai_call_logs）。
# /rag/ask 是 Python 抽取式代理，输出 EXTRACTIVE 模板，不是产品答案。
ASK_PATH = "/ai/qa/ask"

# ---------- 网络层：Cookie 支持 + JSON 请求 ----------

class ApiClient:
    def __init__(self, base, username=None, password=None, timeout=90):
        self.base = base.rstrip("/")
        self.timeout = timeout
        self.cookies = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(self.cookies))
        self.csrf_token = None
        if username and password:
            self.login(username, password)

    def _headers(self, extra=None):
        h = {"Content-Type": "application/json", "Accept": "application/json"}
        if self.csrf_token:
            h["X-XSRF-TOKEN"] = self.csrf_token
        if extra:
            h.update(extra)
        return h

    def _parse_csrf(self):
        for c in self.cookies:
            if c.name.lower() in ("xsrf-token", "x-xsrf-token"):
                self.csrf_token = c.value

    def login(self, username, password):
        body = json.dumps({"username": username, "password": password}).encode("utf-8")
        req = urllib.request.Request(
            f"{self.base}/auth/login", data=body, headers=self._headers(), method="POST")
        try:
            with self.opener.open(req, timeout=self.timeout) as resp:
                raw = resp.read().decode("utf-8", errors="replace")
                self._parse_csrf()
                return raw
        except urllib.error.HTTPError as e:
            msg = e.read().decode("utf-8", errors="replace")
            sys.exit(f"[登录失败] HTTP {e.code}: {msg[:300]}\n"
                     "请检查 --username/--password 与 CSRF_ENABLED 配置（若已启用 CSRF，脚本会自动携带 XSRF Cookie）。")

    def post(self, path, params=None, body=None):
        url = f"{self.base}{path}"
        if params:
            url += "?" + urllib.parse.urlencode(params)
        data = json.dumps(body).encode("utf-8") if body is not None else b"{}"
        req = urllib.request.Request(url, data=data, headers=self._headers(), method="POST")
        with self.opener.open(req, timeout=self.timeout) as resp:
            return json.loads(resp.read().decode("utf-8", errors="replace"))

# ---------- 评测核心 ----------

def load_qa(path=None):
    path = path or QA_SET
    with open(path, "r", encoding="utf-8") as f:
        data = json.load(f)
    if not isinstance(data, dict) or not isinstance(data.get("questions"), list):
        raise ValueError(f"评测集格式错误（缺少 questions 数组）：{path}")
    return data

def load_qa_many(paths):
    """合并多个评测集（如 100 题主集 + 拒答守卫集）；ID 必须全局唯一。"""
    if isinstance(paths, str):
        paths = [paths]
    paths = [p for p in (paths or [QA_SET]) if p]
    if len(paths) == 1:
        return load_qa(paths[0])
    sets, questions, seen = [], [], set()
    for p in paths:
        data = load_qa(p)
        sets.append(os.path.abspath(p))
        for q in data["questions"]:
            qid = q.get("id")
            if not qid:
                raise ValueError(f"评测集存在缺少 id 的题目：{p}")
            if qid in seen:
                raise ValueError(f"评测集题目 ID 重复：{qid}（{p}）")
            seen.add(qid)
            questions.append(q)
    meta = dict(sets and load_qa(paths[0]).get("meta") or {})
    meta["title"] = " + ".join(load_qa(p).get("meta", {}).get("title", os.path.basename(p)) for p in paths)
    meta["total"] = len(questions)
    meta["sets"] = sets
    meta["review_required"] = any(load_qa(p).get("meta", {}).get("review_required", True) for p in paths)
    return {"meta": meta, "questions": questions}

def load_ratings(path):
    """读取人工评分结果：JSON（list/dict）或 CSV（id,correct,faithful）。

    correct/faithful 取 0/1；未提供时返回空字典，报告中人工指标记为 null，
    不得用自动覆盖率冒充人工评分。
    """
    if not path:
        return {}
    rows = []
    if path.lower().endswith(".csv"):
        with open(path, "r", encoding="utf-8-sig", newline="") as f:
            rows = list(csv.DictReader(f))
    else:
        with open(path, "r", encoding="utf-8") as f:
            raw = json.load(f)
        if isinstance(raw, dict):
            raw = raw.get("ratings") or raw.get("rows") or []
        rows = raw if isinstance(raw, list) else []
    out = {}
    for row in rows:
        if not isinstance(row, dict):
            continue
        qid = str(row.get("id") or row.get("question_id") or "").strip()
        if not qid:
            continue
        item = {}
        for key in ("correct", "faithful", "faithfulness"):
            val = row.get(key)
            if val is None or val == "":
                continue
            try:
                item["correct" if key == "correct" else "faithful"] = int(val)
            except (TypeError, ValueError):
                continue
        if item:
            out[qid] = item
    return out

def norm(s):
    return re.sub(r"\s+", "", s or "")

def keyword_hits(text, keywords):
    t = norm(text)
    return [k for k in keywords if norm(k) in t]

def result_text(result):
    """兼容 Java 契约（documentName/snippet）与旧形态（name/description 等）。

    只认 name/description 会让 Java 路径的 recall 恒为 0：后端返回的是
    documentName/snippet（见 RagController 的 retrieve 响应）。
    """
    if not isinstance(result, dict):
        return ""
    keys = ("name", "description", "documentName", "snippet",
            "content", "text", "title", "file_name")
    return " ".join(str(result.get(k) or "") for k in keys)


def recall_at_k(retrieve_results, keywords):
    """参考答案关键词在 topK 检索片段中的覆盖率。"""
    corpus = " ".join(result_text(r) for r in retrieve_results)
    hits = keyword_hits(corpus, keywords)
    return len(hits) / max(len(keywords), 1), hits

def first_relevant_rank(retrieve_results, keywords):
    """返回首个包含任一关键词的检索片段位次（1-based）；未命中返回 None。"""
    for idx, row in enumerate(retrieve_results or [], 1):
        if keyword_hits(result_text(row), keywords):
            return idx
    return None

def reciprocal_rank(retrieve_results, keywords):
    rank = first_relevant_rank(retrieve_results, keywords)
    return (1.0 / rank) if rank else 0.0

def refusal_correct(question, answer):
    """按题目 expected_refusal 标注判定拒答是否正确；无标注返回 None。

    超纲题必须既声明资料未涵盖、又没有继续给出实际解答（如代码块/实现步骤）；
    「先拒答再给答案」不能记为正确拒答。
    """
    expected = question.get("expected_refusal")
    if expected is None:
        return None
    refused = refused_signal(answer)
    if expected:
        return refused and not answer_leak_after_refusal(answer)
    return not refused

def answer_coverage(answer, keywords):
    hits = keyword_hits(answer, keywords)
    return len(hits) / max(len(keywords), 1), hits

# 只收「明确说知识库没有」的强信号；"没有找到" 会命中正常叙述
# （例：DNS 答案里的"本地缓存中没有找到对应 IP"），造成假阳性（2026-12-05 实测）。
REFUSED_MARKS = ["知识库未涵盖", "未收录", "未涵盖",
                 "暂未收录", "没有收录", "不在知识库", "未在知识库",
                 # 产品路径的标准拒答话术（后端正向固定输出这两句），此前漏配导致“正确拒答被算成未拒答”
                 "无法基于课程知识库回答", "无法根据课程资料回答"]
REFUSED_RE = re.compile(
    r"(知识库|课程资料|教材|提供的资料|资料中)[^。！？\n]{0,60}"
    r"(?:未|没有|并未|没)[^。！？\n]{0,10}(?:涵盖|收录|涉及|包含|提供|提到|提及)"
    r"|(?:根据|依据|基于)[^。！？\n]{0,16}(?:资料|知识库|教材)[^。！？\n]{0,16}"
    r"(?:无法|不能|未)[^。！？\n]{0,12}(?:回答|得知|确定|判断|提供)"
    r"|无法(?:依据|使用|根据|直接使用)[^。！？\n]{0,16}(?:资料|知识库|教材)"
)

def refused_signal(answer):
    # 只看首句：先正常作答、后文才补“资料未提到”不是拒答
    head = re.split(r"[。！？\n]", answer or "", maxsplit=1)[0][:180]
    return any(m in head for m in REFUSED_MARKS) or bool(REFUSED_RE.search(head))

def answer_leak_after_refusal(answer):
    """拒答后仍继续输出代码/方法/实现步骤时视为泄漏，不计为正确拒答。"""
    text = answer or ""
    return bool(re.search(
        r"```|^\s*(?:def|class)\s+\w+|"
        r"(?:下面|以下)(?:是|给出|提供)[^。\n]{0,30}(?:实现|代码|算法|步骤)|"
        r"(?:不过|但是|但)[，,\s]*(?:我|我们)?(?:可以|能|仍然|还是)?[^。\n]{0,20}"
        r"(?:提供|给出|补充|回答|解释|实现)|"
        r"通常[^。\n]{0,30}(?:方法|步骤|可以|使用|做法)",
        text, re.M))

def llm_judge(question, answer, reference):
    """LLM-as-judge：语义判定答案正确性（0/1）与幻觉（0/1）。"""
    url = os.environ.get("LLM_JUDGE_URL", "").strip()
    key = os.environ.get("LLM_JUDGE_KEY", "").strip()
    model = os.environ.get("LLM_JUDGE_MODEL", "deepseek-chat")
    if not url:
        return None
    prompt = (
        "你是严谨的 QA 判卷员。判断模型回答是否依据参考要点正确作答。\n"
        f"问题：{question}\n模型回答：{answer}\n参考要点：{reference}\n"
        "只输出 JSON：{\"correct\":0或1,\"hallucination\":0或1,\"reason\":\"一句话\"}\n"
        "correct=1 表示回答正确/基本正确；hallucination=1 表示回答包含参考要点之外且与知识相悖的捏造事实。")
    body = json.dumps({"model": model, "messages": [
        {"role": "system", "content": "你只输出 JSON。"},
        {"role": "user", "content": prompt}], "temperature": 0}).encode("utf-8")
    req = urllib.request.Request(url, data=body, headers={
        "Content-Type": "application/json",
        "Authorization": f"Bearer {key}" if key else ""})
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            data = json.loads(resp.read().decode("utf-8", errors="replace"))
        content = data["choices"][0]["message"]["content"]
        m = re.search(r"\{.*\}", content, re.S)
        if not m:
            return None
        j = json.loads(m.group(0))
        return {"correct": int(j.get("correct", 0)),
                "hallucination": int(j.get("hallucination", 0)),
                "reason": j.get("reason", "")[:80]}
    except Exception as e:
        print(f"  [judge 调用失败] {e}")
        return None

def evaluate_question(client, q, course_id, topk, use_ask, strategy="rag"):
    """单题评测：检索召回 +（可选）生成答案。strategy=rag|deepgraph。"""
    result = {
        "id": q["id"], "course": q["course"], "domain": q["domain"],
        "difficulty": q["difficulty"], "question": q["question"],
        "keywords": q.get("keywords") or [],
        "retrieval_strategy": strategy,
    }
    expected_refusal = q.get("expected_refusal")
    if expected_refusal is not None:
        result["expected_refusal"] = bool(expected_refusal)
    # 阶段一：检索召回
    r = None
    try:
        path = "/rag/deepgraph/retrieve" if strategy == "deepgraph" else "/rag/retrieve"
        r = client.post(path, params={"query": q["question"],
                                      "courseId": course_id, "topK": topk})
        results = (r.get("data") or {}).get("results", []) or []
    except Exception as e:
        results = []
        result["retrieve_error"] = str(e)[:200]
    recall, recalled = recall_at_k(results, q.get("keywords") or [])
    rank = first_relevant_rank(results, q.get("keywords") or [])
    result["recall@k"] = round(recall, 3)
    result["recalled_keywords"] = recalled
    result["retrieve_count"] = len(results)
    result["retrieve_mode"] = ((r or {}).get("data") or {}).get("mode", "")
    result["first_hit_rank"] = rank
    result["reciprocal_rank"] = round((1.0 / rank) if rank else 0.0, 3)

    if not use_ask:
        return result
    # 阶段二：生成答案
    # 默认走产品问答路径 /ai/qa/ask（Java：引擎检索 + 本端 LLM 生成，并落 ai_call_logs）；
    # /rag/ask 是 Python 抽取式直连代理，输出的是 EXTRACTIVE 模板，不代表产品答案，
    # 只保留给"抽取式对照"批次用（--ask-path /rag/ask）。
    try:
        if ASK_PATH == "/ai/qa/ask":
            a = client.post(ASK_PATH, body={"question": q["question"],
                                            "courseId": str(course_id)})
        else:
            a = client.post(ASK_PATH, params={"question": q["question"],
                                              "courseId": course_id, "topK": topk})
        data = a.get("data") or {}
        answer = data.get("answer", "")
        # 保留全文：人工评审批次要看完整答案，截断会让长答案尾部无法判定。
        result["answer"] = answer
        result["answer_len"] = len(answer)
        # Java 契约字段是 mode（ENGINE/LOCAL/UNAVAILABLE）；Python 直连时另有 gen_mode（LLM/EXTRACTIVE）。
        result["ask_mode"] = data.get("gen_mode") or data.get("mode", "")
    except Exception as e:
        answer = ""
        result["ask_error"] = str(e)[:200]
    cov, cov_hits = answer_coverage(answer, q.get("keywords") or [])
    result["coverage"] = round(cov, 3)
    result["covered_keywords"] = cov_hits
    result["refused"] = refused_signal(answer)
    rc = refusal_correct(q, answer)
    if rc is not None:
        result["refusal_correct"] = rc
    j = llm_judge(q["question"], answer, q.get("reference_answer", ""))
    if j:
        result["judge"] = j
    return result

def summarize_rows(rows, ratings=None):
    """汇总单次评测；无评分的指标保持 None，避免把自动近似冒充人工结论。"""
    ratings = ratings or {}

    def avg_rows(items, key):
        vals = [r[key] for r in items if r.get(key) is not None]
        return round(sum(vals) / len(vals), 3) if vals else None

    answerable = [r for r in rows if r.get("expected_refusal") is not True]
    retrieval_hit_vals = [1.0 if (r.get("recall@k") or 0) > 0 else 0.0 for r in answerable]
    human_correct = [ratings[r["id"]]["correct"] for r in rows
                     if r.get("id") in ratings and "correct" in ratings[r["id"]]]
    human_faithful = [ratings[r["id"]]["faithful"] for r in rows
                      if r.get("id") in ratings and "faithful" in ratings[r["id"]]]
    return {
        "questions": len(rows),
        "answerable_questions": len(answerable),
        "retrieval_hit@k": round(sum(retrieval_hit_vals) / len(retrieval_hit_vals), 3)
        if retrieval_hit_vals else None,
        "recall@k": avg_rows(answerable, "recall@k"),
        "mrr@k": avg_rows(answerable, "reciprocal_rank"),
        "coverage": avg_rows(rows, "coverage"),
        "refused_ratio": avg_rows(rows, "refused"),
        "refusal_accuracy": avg_rows(rows, "refusal_correct"),
        "judge_correct": avg_rows(rows, "judge_correct"),
        "judge_hallucination": avg_rows(rows, "judge_hallucination"),
        "human_correct_rate": round(sum(human_correct) / len(human_correct), 3)
        if human_correct else None,
        "human_faithfulness_rate": round(sum(human_faithful) / len(human_faithful), 3)
        if human_faithful else None,
        "human_rated_count": len(human_correct),
    }

def run_once(args):
    qa_paths = getattr(args, "qa_set", None) or [QA_SET]
    qa = load_qa_many(qa_paths)
    ratings = load_ratings(getattr(args, "ratings", None))
    client = ApiClient(args.base, args.username, args.password, timeout=args.timeout)
    qs = qa["questions"]
    if args.filter:
        wanted = {item.strip() for item in args.filter.split(",") if item.strip()}
        qs = [q for q in qs if q.get("id") in wanted]
        if not qs:
            sys.exit("--filter 未匹配任何题目 ID")
    if args.ask and getattr(args, "strategy", "rag") != "rag":
        sys.exit("--ask 目前仅支持 rag；deepgraph 先提供检索对照，问答对照需等图索引/生成链路就绪")
    print(f"开始评测：{len(qs)} 题 | 课程 courseId={args.course} | topK={args.topk} "
          f"| 标签={args.tag} | 策略={getattr(args, 'strategy', 'rag')} "
          f"| ask={'开' if args.ask else '关'} | judge={'开' if os.environ.get('LLM_JUDGE_URL') else '关'}")
    rows, t0 = [], time.time()
    for i, q in enumerate(qs, 1):
        row = evaluate_question(client, q, args.course, args.topk, args.ask,
                                strategy=getattr(args, "strategy", "rag"))
        if q.get("id") in ratings:
            row["human_rating"] = ratings[q["id"]]
        rows.append(row)
        print(f"  [{i}/{len(qs)}] {q['id']} recall@{args.topk}={row.get('recall@k')}"
              f" mrr={row.get('reciprocal_rank')} coverage={row.get('coverage')}"
              f" refused={row.get('refused')}")
        time.sleep(args.sleep)
    elapsed = round(time.time() - t0, 1)

    summary = summarize_rows(rows, ratings)
    summary.update({
        "tag": args.tag,
        "strategy": getattr(args, "strategy", "rag"),
        "course_id": args.course,
        "topk": args.topk,
        "elapsed_sec": elapsed,
    })
    # 兼容旧报告消费方：judge 字段来自结果行
    judge_rows = [r for r in rows if isinstance(r.get("judge"), dict)]
    if judge_rows:
        for key, out_key in (("correct", "judge_correct"), ("hallucination", "judge_hallucination")):
            vals = [float(r["judge"].get(key, 0)) for r in judge_rows]
            summary[out_key] = round(sum(vals) / len(vals), 3)
    out = {
        "meta": qa["meta"],
        "qa_set": qa_paths if isinstance(qa_paths, str) else list(qa_paths),
        "summary": summary,
        "results": rows,
        "generated_at": datetime.now().isoformat(timespec="seconds"),
    }
    # `tools/evaluation/results/` 被 .gitignore 忽略，干净检出时并不存在；
    # 不建目录会让整轮评测在最后一步崩溃、丢掉全部读数（2026-12-05 实测）。
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8", newline="\n") as f:
        json.dump(out, f, ensure_ascii=False, indent=2)
    print("\n===== 汇总 =====")
    for k, v in summary.items():
        print(f"  {k}: {v}")
    print(f"结果已写入 {args.out}")

def merge(args):
    agg = []
    for p in args.merge:
        with open(p, "r", encoding="utf-8") as f:
            d = json.load(f)
        agg.append(d)
    lines = [
        "# AI 助教系统 · RAG 评测对比报告",
        "",
        f"> 生成时间：{datetime.now().isoformat(timespec='seconds')} ｜ 评测集：{agg[0]['meta']['title'] if agg else ''}",
        "",
        "## 汇总对比",
        "",
        "| 模式 | 题数 | Hit@k | Recall@k | MRR@k | 答案覆盖率 | 拒答准确率 | 诚实拒答率 | Judge正确率 | Judge幻觉率 |",
        "|------|------|-------|----------|-------|------------|------------|------------|-------------|-------------|",
    ]
    for d in agg:
        s = d["summary"]
        lines.append(f"| {s.get('tag','-')} | {s['questions']} | {s.get('retrieval_hit@k','-')} "
                     f"| {s.get('recall@k','-')} | {s.get('mrr@k','-')} "
                     f"| {s.get('coverage','-')} | {s.get('refusal_accuracy','-')} "
                     f"| {s.get('refused_ratio','-')} "
                     f"| {s.get('judge_correct','-')} | {s.get('judge_hallucination','-')} |")
    lines += [
        "",
        "## 指标说明",
        "",
        "- **Hit@k / Recall@k / MRR@k**：基于题目关键词匹配检索片段，属于规则化近似，不是人工答案正确率；",
        "- **答案覆盖率**：参考答案关键词在生成答案中的覆盖率，客观近似准确度；",
        "- **拒答准确率**：仅在题目带 `expected_refusal` 标注时计算；诚实拒答率是答案中出现拒答信号的比例；",
        "- **Judge 正确率 / 幻觉率**：LLM-as-judge 语义判定（启用时才有值）；",
        "- 人工正确率/忠实度来自 `--ratings` 单独输入，未提供时为 null，不得用自动指标替代。",
        "",
        "## 结论模板",
        "",
        "> 待填入：语料 RAG / GraphRAG / 无检索裸模型对照结果、失败案例与适用边界；"
        "未完成真人盲评前不得宣称“问答正确率 ≥90%”。",
    ]
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as f:
        f.write("\n".join(lines))
    print(f"对比报告已写入 {args.out}")

def main():
    ap = argparse.ArgumentParser(description="AI 助教 RAG 评测")
    ap.add_argument("--base", default=DEFAULT_BASE, help="后端 API 基地址（含 /api）")
    ap.add_argument("--username", default=None)
    ap.add_argument("--password", default=os.environ.get("AICOURSE_EVAL_PASSWORD"),
                    help="口令；推荐用环境变量 AICOURSE_EVAL_PASSWORD 传入，避免出现在进程命令行")
    ap.add_argument("--course", type=int, default=1, help="课程 courseId（知识库归属）")
    ap.add_argument("--topk", type=int, default=5)
    ap.add_argument("--tag", default="run", help="本次运行标签（如 hybrid/bm25/vector）")
    ap.add_argument("--strategy", choices=["rag", "deepgraph"], default="rag",
                    help="检索策略：rag=课程语料检索；deepgraph=文档图策略检索")
    ap.add_argument("--qa-set", nargs="+", default=[QA_SET],
                    help="评测集 JSON 路径，可传多个（如 qa-set-4178-100.json qa-set-4178-guardrails.json）")
    ap.add_argument("--ratings", default=None,
                    help="可选人工评分 JSON/CSV（id,correct,faithful）；未提供时人工指标为 null")
    ap.add_argument("--ask", action="store_true", help="同时评测生成答案（默认只测检索召回）")
    ap.add_argument("--ask-path", default="/ai/qa/ask", choices=["/ai/qa/ask", "/rag/ask"],
                    help="生成答案走哪条路径：默认 /ai/qa/ask（产品路径，LLM 生成并落调用日志）；"
                         "/rag/ask 为 Python 抽取式直连，仅作对照")
    ap.add_argument("--filter", default=None, help="按题目ID过滤，逗号分隔")
    ap.add_argument("--sleep", type=float, default=0.2, help="题间间隔秒（防限流）")
    ap.add_argument("--timeout", type=int, default=90)
    ap.add_argument("--out", default=None)
    ap.add_argument("--merge", nargs="+", default=None, help="合并多个结果 JSON 生成报告")
    args = ap.parse_args()
    global ASK_PATH
    ASK_PATH = args.ask_path

    if args.merge:
        if not args.out:
            args.out = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                    "results", "report.md")
        merge(args)
        return
    if not args.out:
        args.out = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                "results", f"run-{args.tag}.json")
    run_once(args)

if __name__ == "__main__":
    main()
