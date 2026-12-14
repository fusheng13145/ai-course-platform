#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""RAG 检索评测回归门禁。

比较两次 ``retrieval-hit-eval.py`` 的输出：召回率与关键词命中率不得低于冻结基线，
调用失败数不得增加，题目数不得减少。它是“评估链路”的最小回归闸门，不是答案正确率结论。

口径：
- 召回率 = `/retrieve` 返回 sources 非空的题数 / 总题数；
- 关键词命中率 = top_k 正文出现题目关键词的题数 / 总题数，**规则化近似**；
- 两者都只作回归信号；R-K2 的最终结论仍需人工或标注集判定。

用法：
    python tools/evaluation/rag-regression.py
    python tools/evaluation/rag-regression.py --current tools/calibration/retrieval-hit-eval-4178.json
    python tools/evaluation/rag-regression.py --tolerance 0.02

退出码：0 无回归；1 有回归；2 输入错误。
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_BASELINE = ROOT / "evaluation" / "baselines" / "retrieval-hit-4178-baseline.json"
DEFAULT_CURRENT = ROOT / "calibration" / "retrieval-hit-eval-4178.json"


def load_report(path: Path) -> Dict[str, Any]:
    with path.open("r", encoding="utf-8") as f:
        data = json.load(f)
    if not isinstance(data, dict):
        raise ValueError(f"{path} 不是 JSON 对象")
    return data


def _rate(value: Any) -> float:
    try:
        return float(value or 0)
    except (TypeError, ValueError):
        return 0.0


def _int(value: Any) -> int:
    try:
        return int(value or 0)
    except (TypeError, ValueError):
        return 0


def compare(current: Dict[str, Any], baseline: Dict[str, Any], tolerance: float = 0.0) -> Dict[str, Any]:
    """返回回归判定与逐项差值；tolerance 只放宽比率类指标。"""
    problems: List[str] = []
    rows: List[Dict[str, Any]] = []

    if current.get("course_id") != baseline.get("course_id"):
        problems.append(f"课程不一致：基线 {baseline.get('course_id')} / 当前 {current.get('course_id')}")
    if current.get("top_k") != baseline.get("top_k"):
        problems.append(f"top_k 不一致：基线 {baseline.get('top_k')} / 当前 {current.get('top_k')}")

    base_total = _int(baseline.get("total"))
    cur_total = _int(current.get("total"))
    rows.append({
        "key": "total", "label": "题目数", "baseline": base_total, "current": cur_total,
        "delta": cur_total - base_total, "status": "PASS" if cur_total >= base_total else "FAIL",
    })
    if cur_total < base_total:
        problems.append(f"题目数减少：基线 {base_total} / 当前 {cur_total}")

    for key, label in (("recall_rate", "召回率"), ("keyword_hit_rate", "关键词命中率")):
        base_value = _rate(baseline.get(key))
        cur_value = _rate(current.get(key))
        delta = cur_value - base_value
        ok = cur_value + tolerance >= base_value
        rows.append({
            "key": key, "label": label, "baseline": base_value, "current": cur_value,
            "delta": delta, "status": "PASS" if ok else "FAIL",
        })
        if not ok:
            problems.append(
                f"{label}下降：基线 {base_value * 100:.1f}% / 当前 {cur_value * 100:.1f}%"
                f"（容忍 {tolerance * 100:.1f} 个百分点）"
            )

    base_errors = _int(baseline.get("errors"))
    cur_errors = _int(current.get("errors"))
    rows.append({
        "key": "errors", "label": "调用失败", "baseline": base_errors, "current": cur_errors,
        "delta": cur_errors - base_errors, "status": "PASS" if cur_errors <= base_errors else "FAIL",
    })
    if cur_errors > base_errors:
        problems.append(f"调用失败增加：基线 {base_errors} / 当前 {cur_errors}")

    return {"ok": not problems, "problems": problems, "rows": rows}


def _format(value: Any, key: str) -> str:
    if key in ("recall_rate", "keyword_hit_rate"):
        return f"{float(value) * 100:.1f}%"
    return str(value)


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="RAG 检索评测回归门禁")
    parser.add_argument("--current", type=Path, default=DEFAULT_CURRENT)
    parser.add_argument("--baseline", type=Path, default=DEFAULT_BASELINE)
    parser.add_argument("--tolerance", type=float, default=0.0,
                        help="比率类指标允许下降的绝对值，默认 0")
    args = parser.parse_args(argv)

    try:
        current = load_report(args.current)
        baseline = load_report(args.baseline)
    except Exception as exc:  # noqa: BLE001
        print(f"[FATAL] 读取评测结果失败：{exc}")
        return 2

    result = compare(current, baseline, max(0.0, args.tolerance))
    print(f"基线：{args.baseline}")
    print(f"当前：{args.current}")
    print("")
    print(f"{'指标':<14}{'基线':>10}{'当前':>10}{'差值':>10}  判定")
    for row in result["rows"]:
        delta = row["delta"]
        if row["key"] in ("recall_rate", "keyword_hit_rate"):
            delta_text = f"{delta * 100:+.1f}pp"
        else:
            delta_text = f"{delta:+d}"
        print(f"{row['label']:<14}{_format(row['baseline'], row['key']):>10}"
              f"{_format(row['current'], row['key']):>10}{delta_text:>10}  {row['status']}")

    if result["ok"]:
        print("\n[PASS] 无回归")
        return 0
    print("\n[FAIL] 检出回归：")
    for problem in result["problems"]:
        print(f"  - {problem}")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
