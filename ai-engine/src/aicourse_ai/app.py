"""统一 AI 引擎的组合根。

对外是一个进程、一个端口，内部按 HTTP 前缀把请求原样分发给三个能力子应用：

* ``/api/v1/graph``       -> 课程知识图谱
* ``/api/v1/deepgraph``   -> 文档图谱检索
* ``/api/v1/rag``         -> 课程语料知识库检索（与文档图谱共用子应用）
* ``/api/v1/fine-tune``   -> LoRA 微调
* ``/weights``            -> LoRA 权重下载

为什么按前缀分发而不是 ``Mount``：各能力路由本身已经写全路径，``Mount`` 会剥掉前缀，
导致子应用内部的路由 404；直接调用子应用 ASGI 可调用对象可以完整保留各能力的
认证、限流、异常信封与 lifespan 语义。组合根只负责装配，不承载业务逻辑。
"""

from __future__ import annotations

import importlib
import json
import os
import sys
import traceback
from contextlib import AsyncExitStack
from typing import Any, Callable, Dict, List, Tuple

DEFAULT_PORT = int(os.getenv("AI_ENGINE_PORT", os.getenv("ENGINE_HUB_PORT", "8600")))

# 能力开关：被跳过的能力不 import，省内存；健康检查会明确标记 skipped。
_SKIP = {
    name.strip().lower()
    for name in (
        os.getenv("AI_ENGINE_SKIP", "") or os.getenv("ENGINE_HUB_SKIP", "") or ""
    ).split(",")
    if name.strip()
}

# 前缀 -> (能力名, 模块名)
_ROUTES: Tuple[Tuple[str, str, str], ...] = (
    ("/api/v1/graph", "kg", "aicourse_ai.capabilities.knowledge_graph.app"),
    ("/api/v1/deepgraph", "deepgraph", "aicourse_ai.capabilities.retrieval.document_graph.app"),
    ("/api/v1/rag", "deepgraph", "aicourse_ai.capabilities.retrieval.document_graph.app"),
    ("/api/v1/fine-tune", "ft", "aicourse_ai.capabilities.fine_tuning.app"),
    ("/weights", "ft", "aicourse_ai.capabilities.fine_tuning.app"),
)

_LOAD_ERRORS: Dict[str, str] = {}


def _load_app(module_name: str) -> Any:
    """导入能力子应用；单能力失败只降级自身，不阻塞其它能力。"""
    try:
        module = importlib.import_module(module_name)
        return getattr(module, "app")
    except Exception as exc:  # noqa: BLE001 - 能力缺失按降级处理
        detail = f"{type(exc).__name__}: {exc}"
        _LOAD_ERRORS[module_name] = detail
        print(f"[ai-engine] 能力 {module_name} 加载失败（该能力降级）：{detail}")
        return None


_APPS_BY_MODULE: Dict[str, Any] = {}
for _prefix, _capability, _module in _ROUTES:
    if _capability in _SKIP:
        continue
    if _module not in _APPS_BY_MODULE:
        _APPS_BY_MODULE[_module] = _load_app(_module)

_DISPATCH: List[Tuple[str, str, Any]] = []
for _prefix, _capability, _module in _ROUTES:
    if _capability in _SKIP:
        continue
    _app = _APPS_BY_MODULE.get(_module)
    if _app is not None:
        _DISPATCH.append((_prefix, _capability, _app))


def _hub_health() -> Dict[str, Any]:
    services = []
    for capability in ("kg", "deepgraph", "rag", "ft"):
        modules = [m for _, c, m in _ROUTES if c == capability]
        skipped = capability in _SKIP
        ready = (not skipped) and all(_APPS_BY_MODULE.get(m) is not None for m in modules)
        services.append({
            "capability": capability,
            "ready": ready,
            "skipped": skipped,
            "error": next((_LOAD_ERRORS[m] for m in modules if m in _LOAD_ERRORS), None),
        })
    all_ready = all(s["ready"] for s in services if not s["skipped"])
    return {
        "code": 200,
        # 保留旧字段值，Java/编排器与旧监控无需改解析；新增 engine 字段标明新实现。
        "mode": "ENGINE_HUB",
        "engine": "AI_ENGINE",
        "namespace": os.getenv("PROJECT_NAMESPACE", "aicourse-platform"),
        "status": "ok" if all_ready else "degraded",
        "port": DEFAULT_PORT,
        "services": services,
    }


# 兼容旧测试/旧探针的私有函数名。
_health = _hub_health


async def _send_json(send: Callable, status: int, payload: Dict[str, Any]) -> None:
    body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    await send({
        "type": "http.response.start",
        "status": status,
        "headers": [(b"content-type", b"application/json; charset=utf-8"),
                    (b"content-length", str(len(body)).encode("ascii"))],
    })
    await send({"type": "http.response.body", "body": body})


class AIEngine:
    """ASGI 分发器：``/health`` 自答，其余按前缀原样转给能力子应用。"""

    def __init__(self, dispatch: List[Tuple[str, str, Any]]) -> None:
        self._dispatch = dispatch

    async def _lifespan(self, receive: Callable, send: Callable) -> None:
        async with AsyncExitStack() as stack:
            for _, _, sub in self._dispatch:
                context = getattr(getattr(sub, "router", None), "lifespan_context", None)
                if context is None:
                    continue
                try:
                    await stack.enter_async_context(context(sub))
                except Exception as exc:  # noqa: BLE001
                    print(f"[ai-engine] 子能力 lifespan 进入失败：{exc}")
            while True:
                message = await receive()
                if message["type"] == "lifespan.startup":
                    await send({"type": "lifespan.startup.complete"})
                elif message["type"] == "lifespan.shutdown":
                    await send({"type": "lifespan.shutdown.complete"})
                    return

    async def __call__(self, scope: Dict[str, Any], receive: Callable, send: Callable) -> None:
        if scope["type"] == "lifespan":
            await self._lifespan(receive, send)
            return

        if scope["type"] != "http":
            await _send_json(send, 404, {"code": 404, "message": "AI 引擎仅承载 HTTP 能力"})
            return

        path = scope.get("path") or "/"
        if path in ("/health", "/api/v1/hub/health", "/api/v1/engine/health"):
            await _send_json(send, 200, _hub_health())
            return

        for prefix, _, sub in self._dispatch:
            if path == prefix or path.startswith(prefix + "/"):
                # 关键：path 不剥前缀，子应用路由本身是全路径。
                await sub(scope, receive, send)
                return

        await _send_json(send, 404, {
            "code": 404,
            "message": "AI 引擎无此前缀能力",
            "prefixes": [p for p, _, _ in self._dispatch],
        })


app = AIEngine(_DISPATCH)


def main() -> None:
    import uvicorn

    print(f"[ai-engine] 端口 {DEFAULT_PORT}；已挂载前缀：{[p for p, _, _ in _DISPATCH]}")
    for module, detail in _LOAD_ERRORS.items():
        print(f"[ai-engine] 降级：{module} -> {detail}")
    uvicorn.run(app, host=os.getenv("AI_ENGINE_HOST", "0.0.0.0"), port=DEFAULT_PORT, log_level="info")


if __name__ == "__main__":
    try:
        main()
    except Exception:  # pragma: no cover
        traceback.print_exc()
        sys.exit(1)
