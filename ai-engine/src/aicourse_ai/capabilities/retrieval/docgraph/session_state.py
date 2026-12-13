"""docgraph 策略的进程内会话状态投影。

检索开关与当前课程管道保存在 ``runtime.STATE``；该文件只提供串行写入与请求开关应用，
不承载 HTTP 传输，也不被能力级中间件依赖。
"""

from __future__ import annotations

import os
import threading

from .runtime import STATE

_SESSION_LOCK = threading.RLock()


def _sync_session_state(course_id, pipeline) -> None:
    """把课程管道与检索开关写进进程内运行态 STATE（无 UI 依赖）。"""
    try:
        with _SESSION_LOCK:
            if pipeline is not None:
                STATE["retrieval_pipeline"] = pipeline
                STATE["documents_loaded"] = True
                doc_names = pipeline.get("doc_names") or []
                if doc_names:
                    STATE["doc_names"] = doc_names
                    STATE.setdefault("current_source", doc_names[-1])
            # 开关默认值与产品默认一致（HyDE 默认关、GraphRAG/重排默认开）
            STATE.setdefault("enable_hyde", os.getenv("DG_ENABLE_HYDE", "0") == "1")
            STATE.setdefault("enable_graph_rag", True)
            STATE.setdefault("enable_reranking", True)
            STATE.setdefault("max_contexts", 3)
            STATE.setdefault("answer_mode", "向量检索 + 知识图谱")
    except Exception as exc:
        print(f"[docgraph] session_state 同步告警（不影响检索）: {exc}")


def _apply_flags(req_flags: dict) -> None:
    mapping = {
        "enable_hyde": "enable_hyde",
        "enable_graph_rag": "enable_graph_rag",
        "enable_reranking": "enable_reranking",
    }
    with _SESSION_LOCK:
        for req_key, state_key in mapping.items():
            value = req_flags.get(req_key)
            if value is not None:
                STATE[state_key] = bool(value)
        if req_flags.get("max_contexts") is not None:
            STATE["max_contexts"] = int(req_flags["max_contexts"])
