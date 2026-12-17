#!/usr/bin/env python3
"""三指标（R-K1 图谱准确率 / R-K2 问答正确率 / R-K3 满意度）汇总脚本。

输入（全部要求真人填写，AI 不得代填）：
  --kg      tools/evaluation/kpi-kg-rater-sheet-4178.csv      （114 条，A/B/C 三栏）
  --qa      tools/evaluation/kpi-qa-rater-sheet-4178.csv      （100 题，A/B/C 三栏）
  --survey  tools/evaluation/survey-responses-4178.csv        （S01…，Q1–Q10 + 开放题）

判定符号：✓(正确/1)  △(部分/0.5)  ✗(错误/0)；也接受“正确/部分/错误”“对/部分对/错”。
统计口径：
  R-K1 = 多数票判 ✓ 的条数 / 114，达标线 ≥85%；要求 114 条 A/B/C 三栏全部填写。
  R-K2 = 多数票判 ✓ 的题数 / 100，达标线 ≥90%；要求 100 题 A/B/C 三栏全部填写。
  R-K3 = (4+5 分人数) / 有效样本，达标线 ≥85%；有效样本 ≥30（剔除全选同一档或含空值/非法值）。
未填完或样本不足时一律输出“未完成”，不得宣称达标。
"""
from __future__ import annotations

import argparse
import csv
import json
import sys
from collections import Counter
from pathlib import Path

OK = {"✓", "√", "正确", "对", "是", "1", "1.0", "yes", "Y"}
PART = {"△", "部分", "部分正确", "部分对", "0.5"}
BAD = {"✗", "×", "错误", "错", "否", "0", "0.0", "no", "N"}
EMPTY = {"", "-", "—", "待填", "NA", "N/A"}


def norm_judge(v: str):
    s = (v or "").strip()
    if s in EMPTY:
        return None
    if s in OK:
        return "✓"
    if s in PART:
        return "△"
    if s in BAD:
        return "✗"
    return "?"


def majority(a: str, b: str, c: str):
    votes = [a, b, c]
    if any(v is None or v == "?" for v in votes):
        return None
    cnt = Counter(votes)
    top = cnt.most_common()
    if len(top) == 1 or top[0][1] >= 2:
        # 三人全同或两人同票：多数决
        return top[0][0]
    return "争议"


def summarize_raters(csv_path: Path, label: str, threshold: float):
    with csv_path.open("r", encoding="utf-8-sig", newline="") as f:
        rows = list(csv.DictReader(f))
    total = len(rows)
    complete = 0
    missing_cols = 0
    per_rater = {"A": Counter(), "B": Counter(), "C": Counter()}
    majority_cnt = Counter()
    unresolved = 0
    for r in rows:
        vals = [norm_judge(r.get(f"判定{k}", "")) for k in ("A", "B", "C")]
        for k, v in zip(("A", "B", "C"), vals):
            per_rater[k][v or "空"] += 1
        if all(v in ("✓", "△", "✗") for v in vals):
            complete += 1
            for k, v in zip(("A", "B", "C"), vals):
                pass
            m = majority(*vals)
            majority_cnt[m] += 1
            if m in ("争议", None):
                unresolved += 1
        else:
            missing_cols += 1
            majority_cnt["未完成"] += 1
    resolved = complete - unresolved
    ok_n = majority_cnt.get("✓", 0)
    acc = ok_n / total if total else 0.0
    ready = complete == total and total > 0
    passed = ready and unresolved == 0 and acc >= threshold
    if not ready:
        status = f"未完成（三栏填写完整 {complete}/{total}，缺 {missing_cols}）"
    elif not passed:
        status = f"已完成但未达标（准确率 {acc:.1%} < {threshold:.0%}）"
    else:
        status = f"达标（{acc:.1%} ≥ {threshold:.0%}）"
    out = {
        "label": label,
        "total": total,
        "complete": complete,
        "incomplete": missing_cols,
        "majority": dict(majority_cnt),
        "unresolved_disputes": unresolved,
        "accuracy": round(acc, 4),
        "threshold": threshold,
        "status": status,
        "per_rater": {k: dict(v) for k, v in per_rater.items()},
    }
    return out, rows


def summarize_survey(csv_path: Path, min_samples: int = 30, threshold: float = 0.85):
    with csv_path.open("r", encoding="utf-8-sig", newline="") as f:
        rows = list(csv.DictReader(f))
    total_rows = len(rows)
    valid = []
    invalid_reasons = Counter()
    for r in rows:
        rid = (r.get("编号") or "").strip()
        if not rid:
            continue
        scores = []
        bad = False
        for i in range(1, 11):
            v = (r.get(f"Q{i}") or "").strip()
            if v == "" or v in EMPTY:
                bad = True
                break
            try:
                n = int(float(v))
            except ValueError:
                bad = True
                break
            if n < 1 or n > 5:
                bad = True
                break
            scores.append(n)
        if bad:
            invalid_reasons["未填完或非法值"] += 1
            continue
        if len(set(scores)) == 1:
            invalid_reasons["全选同一档"] += 1
            continue
        valid.append((rid, scores, (r.get("开放题（最不满意的一处，必填）") or r.get("开放题") or "").strip()))
    n = len(valid)
    per_q = []
    if n:
        for i in range(10):
            col = [s[i] for _, s, _ in valid]
            per_q.append({
                "q": f"Q{i+1}",
                "mean": round(sum(col) / n, 2),
                "satisfied_rate": round(sum(1 for x in col if x >= 4) / n, 3),
            })
    overall_q13 = round(sum(q["satisfied_rate"] for q in per_q[:3]) / 3, 4) if n else 0.0
    overall_q1q10 = round(sum(q["satisfied_rate"] for q in per_q) / 10, 4) if n else 0.0
    overall_mean = round(sum(sum(s) for _, s, _ in valid) / (10 * n), 2) if n else 0.0
    open_count = sum(1 for _, _, o in valid if o)
    ready = n >= min_samples and open_count == n
    passed = ready and overall_q13 >= threshold
    if n < min_samples:
        status = f"未完成（有效样本 {n}/{min_samples}）"
    elif open_count < n:
        status = f"未完成（有效样本 {n}，开放题缺失 {n - open_count} 份）"
    elif not passed:
        status = f"已完成但未达标（总体满意度 {overall_q13:.1%} < {threshold:.0%}）"
    else:
        status = f"达标（总体满意度 {overall_q13:.1%} ≥ {threshold:.0%}）"
    return {
        "label": "R-K3 满意度",
        "rows": total_rows,
        "valid_samples": n,
        "min_samples": min_samples,
        "invalid": dict(invalid_reasons),
        "open_answers": open_count,
        "per_question": per_q,
        "overall_satisfaction_q1_q3": overall_q13,
        "overall_satisfaction_q1_q10": overall_q1q10,
        "overall_mean": overall_mean,
        "threshold": threshold,
        "status": status,
    }


def main() -> int:
    root = Path(__file__).resolve().parents[2]
    ap = argparse.ArgumentParser(description="三指标真人数据汇总（未填完一律输出未完成）")
    ap.add_argument("--kg", default=str(root / "tools/evaluation/kpi-kg-rater-sheet-4178.csv"))
    ap.add_argument("--qa", default=str(root / "tools/evaluation/kpi-qa-rater-sheet-4178.csv"))
    ap.add_argument("--survey", default=str(root / "tools/evaluation/survey-responses-4178.csv"))
    ap.add_argument("--json-out", default="")
    args = ap.parse_args()

    kg, _ = summarize_raters(Path(args.kg), "R-K1 知识图谱准确率", 0.85)
    qa, _ = summarize_raters(Path(args.qa), "R-K2 问答正确率", 0.90)
    sv = summarize_survey(Path(args.survey), 30, 0.85)
    result = {"generated_by": "tools/evaluation/kpi-summary.py", "k1": kg, "k2": qa, "k3": sv}
    print(json.dumps(result, ensure_ascii=False, indent=2))
    if args.json_out:
        Path(args.json_out).write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main())