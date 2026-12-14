#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""脏数据回流评估：已下线/已确认脏的语料不得再被召回。

它不是“答案正确率”评测，而是**负向召回门禁**：对每个脏语料案例发一条针对性查询，
只要返回的来源里出现 ``forbidden_source_contains`` 中任一模式，就判 FAIL。
案例来源：``tools/evaluation/dirty-corpus-cases.json``，每新增一个下线/清理事故就冻结一条案例，
先复现 RED，再修数据或状态，最后复跑转 GREEN。

用法：
    python tools/evaluation/rag-dirty-corpus.py
    python tools/evaluation/rag-dirty-corpus.py --base-url http://127.0.0.1:8600
    python tools/evaluation/rag-dirty-corpus.py --out tools/calibration/dirty-corpus-4178.json

退出码：0 全部通过；1 有脏数据被召回/调用失败；2 输入错误。
"""

from __future__ import annotations

import argparse
import json
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Sequence

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CASES = ROOT / "evaluation" / "dirty-corpus-cases.json"
DEFAULT_OUT = ROOT / "calibration" / "dirty-corpus-4178.json"


def extract_sources(body: Any) -> List[Dict[str, Any]]:
    """兼容 EngineHub 的 results / data.sources / sources 三种响应形态。"""
    if not isinstance(body, dict):
        return []
    for path in (("results",), ("data", "sources"), ("sources",)):
        node: Any = body
        for key in path:
            if not isinstance(node, dict) or key not in node:
                node = None
                break
            node = node[key]
        if isinstance(node, list):
            return [s for s in node if isinstance(s, dict)]
    return []


def source_text(src: Dict[str, Any]) -> str:
    return " ".join(
        str(src.get(k) or "")
        for k in ("document_name", "snippet", "content", "text", "title", "file_name")
    )


def evaluate(
    cases: Dict[str, Any],
    retrieve: Callable[[int, str, int], Any],
    top_k: int = 10,
) -> Dict[str, Any]:
    """执行负向召回检查；retrieve(course_id, query, top_k) 返回引擎响应。"""
    course_id = int(cases.get("course_id") or 0)
    rows: List[Dict[str, Any]] = []
    problems: List[str] = []
    for case in cases.get("cases") or []:
        cid = str(case.get("id") or "")
        query = str(case.get("query") or "")
        patterns = [str(p) for p in (case.get("forbidden_source_contains") or []) if str(p)]
        if not cid or not query or not patterns:
            problems.append(f"{cid or '<无 id>'}: 案例缺少 query/forbidden_source_contains")
            rows.append({"id": cid, "status": "INVALID", "leaked": False})
            continue
        try:
            sources = extract_sources(retrieve(course_id, query, top_k))[:top_k]
        except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError) as exc:
            problems.append(f"{cid}: 检索调用失败 {exc}")
            rows.append({"id": cid, "status": "ERROR", "leaked": False, "error": str(exc)})
            continue
        except Exception as exc:  # noqa: BLE001
            problems.append(f"{cid}: 检索异常 {type(exc).__name__}: {exc}")
            rows.append({"id": cid, "status": "ERROR", "leaked": False, "error": str(exc)})
            continue

        leaked_sources = []
        for src in sources:
            text = source_text(src)
            if any(p in text for p in patterns):
                leaked_sources.append(text[:200])
        leaked = bool(leaked_sources)
        rows.append({
            "id": cid,
            "status": "FAIL" if leaked else "PASS",
            "leaked": leaked,
            "source_count": len(sources),
            "leaked_sources": leaked_sources,
            "reason": case.get("reason"),
        })
        if leaked:
            problems.append(f"{cid}: 脏语料仍被召回（{len(leaked_sources)} 条来源命中禁用模式）")

    return {
        "ok": not problems,
        "course_id": course_id,
        "top_k": top_k,
        "total": len(rows),
        "failed": sum(1 for r in rows if r["status"] == "FAIL"),
        "errors": sum(1 for r in rows if r["status"] == "ERROR"),
        "problems": problems,
        "rows": rows,
    }


def http_retrieve(base_url: str) -> Callable[[int, str, int], Any]:
    def _retrieve(course_id: int, query: str, top_k: int) -> Any:
        payload = json.dumps(
            {"course_id": course_id, "query": query, "top_k": top_k},
            ensure_ascii=False,
        ).encode("utf-8")
        req = urllib.request.Request(
            f"{base_url.rstrip('/')}/api/v1/rag/retrieve",
            data=payload,
            method="POST",
            headers={"Content-Type": "application/json"},
        )
        with urllib.request.urlopen(req, timeout=60) as resp:
            return json.loads(resp.read().decode("utf-8"))

    return _retrieve


def load_cases(path: Path) -> Dict[str, Any]:
    with path.open("r", encoding="utf-8") as f:
        data = json.load(f)
    if not isinstance(data, dict):
        raise ValueError(f"{path} 不是 JSON 对象")
    if not data.get("course_id"):
        raise ValueError(f"{path} 缺少 course_id")
    if not isinstance(data.get("cases"), list):
        raise ValueError(f"{path} 缺少 cases 数组")
    return data


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="脏数据回流负向召回门禁")
    parser.add_argument("--cases", type=Path, default=DEFAULT_CASES)
    parser.add_argument("--base-url", default="http://127.0.0.1:8600")
    parser.add_argument("--top-k", type=int, default=10)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--require-cases", action="store_true",
                        help="案例数为 0 时判失败（门禁场景用）")
    args = parser.parse_args(argv)

    try:
        cases = load_cases(args.cases)
    except Exception as exc:  # noqa: BLE001
        print(f"[FATAL] 读取案例失败：{exc}")
        return 2

    if args.require_cases and not cases["cases"]:
        print("[FAIL] 没有脏语料案例，负向门禁无法证明任何事")
        return 1

    result = evaluate(cases, http_retrieve(args.base_url), max(1, args.top_k))
    result["generated_at"] = __import__("datetime").datetime.now().isoformat(timespec="seconds")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    print(f"案例：{args.cases}（{result['total']} 条，top_k={result['top_k']}）")
    for row in result["rows"]:
        print(f"  [{row['status']}] {row['id']}  sources={row.get('source_count', '-')}")
    if result["ok"]:
        print(f"\n[PASS] 未召回任何已下线/脏语料；报告：{args.out}")
        return 0
    print("\n[FAIL] 检出脏数据回流：")
    for problem in result["problems"]:
        print(f"  - {problem}")
    print(f"报告：{args.out}")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
