#!/usr/bin/env python3
"""
RAG 语料重放：版本控制里的语料 -> EngineHub :8600（知识库能力）
====================================================================
**8002 已于批次 3B-2 退役，legacy 三端口已于 2026-12-04 退役**：知识库 9 个端点
现由 EngineHub :8600 的 `/api/v1/rag/*` 前缀承载，调用方路径零改动。
语料落盘位置为统一运行根 `data/aicourse-platform/engine/knowledge_base/`（由
`AICOURSE_ENGINE_DATA_DIR` 派生；`RAG_DATA_DIR` 可单独覆盖）。
本脚本把版本控制里的语料重放到引擎，使换机器/清目录后 AI 问答仍能命中真实索引。

缺省语料是"当前态"：`tools/db/data/rag_corpus.json` 中非 4178 的文档
（课程 1 的演示语料）+ `tools/db/data/rag_corpus_4178_textbook.json`
（4178 教材 9 章）。**不会重放旧 4178 的 10 篇演示摘要**，避免把已被替换的旧语料灌回来。

用法：
    python tools/db/seed-rag-corpus.py [course_id ...]   # 缺省重放当前态全部课程
前置：EngineHub 已启动（地址用 RAG_BASE_URL 覆盖，缺省 http://localhost:8600）。
显式指定单一语料：RAG_CORPUS_FILE=tools\db\data\rag_corpus.json（旧版演示语料，含 4178 十篇）
幂等：同名文档内容一致则跳过，不一致则 PUT 覆盖；范围内的每门课程都会重建向量索引。
"""
import json
import os
import sys
import urllib.request
from pathlib import Path

# Windows 管道环境下 Python 会用 GBK 重定向 stdout，统一固定为 UTF-8
for _s in (sys.stdout, sys.stderr):
    try:
        _s.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

ROOT = Path(__file__).resolve().parents[2]
# 知识库随 EngineHub :8600 提供（RAG_BASE_URL 仍可覆盖）
RAG_BASE = os.getenv("RAG_BASE_URL", "http://localhost:8600").rstrip("/")
DEMO_CORPUS = ROOT / "tools" / "db" / "data" / "rag_corpus.json"
TEXTBOOK_CORPUS = ROOT / "tools" / "db" / "data" / "rag_corpus_4178_textbook.json"
CORPUS_OVERRIDE = os.getenv("RAG_CORPUS_FILE")
HTTP_TIMEOUT = int(os.getenv("RAG_HTTP_TIMEOUT", "300"))


def load_current_documents() -> tuple[list[dict], str]:
    """缺省读当前态（旧语料中的非 4178 文档 + 4178 教材版），也可被环境变量整体覆盖。"""
    if CORPUS_OVERRIDE:
        path = Path(CORPUS_OVERRIDE).expanduser()
        if not path.exists():
            sys.exit(f"缺少语料文件：{path}")
        return json.loads(path.read_text(encoding="utf-8"))["documents"], path.name

    for path in (DEMO_CORPUS, TEXTBOOK_CORPUS):
        if not path.exists():
            sys.exit(f"缺少语料文件：{path}")
    demo = json.loads(DEMO_CORPUS.read_text(encoding="utf-8"))["documents"]
    textbook = json.loads(TEXTBOOK_CORPUS.read_text(encoding="utf-8"))["documents"]
    documents = [d for d in demo if d["course_id"] != 4178] + textbook
    return documents, f"{DEMO_CORPUS.name}(非4178) + {TEXTBOOK_CORPUS.name}"


def call(method: str, path: str, payload: dict | None = None) -> dict | list:
    data = None
    if payload is not None:
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(f"{RAG_BASE}{path}", data=data,
                                 headers={"Content-Type": "application/json"},
                                 method=method)
    return json.loads(urllib.request.urlopen(req, timeout=HTTP_TIMEOUT).read().decode("utf-8"))


def main() -> None:
    documents, corpus_label = load_current_documents()
    wanted = [int(a) for a in sys.argv[1:]]
    if wanted:
        documents = [d for d in documents if d["course_id"] in wanted]
    if not documents:
        sys.exit(f"{corpus_label} 内没有课程 {wanted} 的语料")

    live = {(d["course_id"], d["document_name"]): d
            for d in call("GET", "/api/v1/rag/documents")}
    created = updated = skipped = 0
    for doc in documents:
        key = (doc["course_id"], doc["document_name"])
        current = live.get(key)
        if current is None:
            call("POST", "/api/v1/rag/documents", doc)
            created += 1
        elif current["content"] != doc["content"]:
            call("PUT", f"/api/v1/rag/documents/{current['id']}", {"content": doc["content"]})
            updated += 1
        else:
            skipped += 1

    # 文档写入会让该课程索引过期（rag_engine._invalidate_course_index），一律重建；
    # 未写入的课程也 rebuild 一次，使"清过索引"的库回到可用状态。
    for course_id in sorted({d["course_id"] for d in documents}):
        result = call("POST", f"/api/v1/rag/index/build/{course_id}")
        print(f"[course {course_id}] indexed_chunks={result.get('indexed_chunks')} "
              f"success={result.get('success')}"
              + (f" error={result.get('error')}" if result.get("error") else ""))

    print(f"[rag] 语料 {len(documents)} 篇：新建 {created}、更新 {updated}、一致跳过 {skipped}"
          f"（{corpus_label} @ {RAG_BASE}）")


if __name__ == "__main__":
    main()
