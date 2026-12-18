# -*- coding: utf-8 -*-
"""OpenAI 兼容上游故障模拟服务（X-06 真实网络层演练用）。

替代 Mockito：后端的真实 RestClient/WebClient 会真的发 HTTP 请求到这里，故障注入发生在
传输层（状态码、空体、抖动、慢响应、断连），因此演练覆盖的是真实网络栈与重试逻辑。

模式（运行时切换，无需重启后端）：
    ok          正常返回一条 choices
    auth401     HTTP 401（凭据被拒，不重试）
    quota429    HTTP 429（额度/限流，不重试）
    server500   HTTP 500（按传输失败重试至上限）
    empty       HTTP 200 但 choices 为空数组（EMPTY_RESPONSE）
    flaky       前 2 次 500，第 3 次成功（验证有界重试能恢复）
    slow        睡 N 秒后返回（验证读超时）

接口：
    POST /control  {"mode": "auth401", "slow_seconds": 6}
    GET  /control  当前模式与命中计数
    POST /v1/chat/completions   OpenAI 兼容补全（支持 stream=true 的 SSE）
"""

from __future__ import annotations

import argparse
import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MODES = {"ok", "auth401", "quota429", "server500", "empty", "flaky", "slow"}

STATE = {"mode": "ok", "slow_seconds": 6, "flaky_failures": 2, "hits": 0, "failures": 0}
LOCK = threading.Lock()

ANSWER = "这是演练上游返回的答案：TCP 通过三次握手建立连接。"


def _reset_flaky() -> None:
    with LOCK:
        STATE["failures"] = 0


def _next_outcome() -> tuple[int, str, str | None]:
    """返回 (HTTP 状态, 响应体, content-type)。"""
    with LOCK:
        STATE["hits"] += 1
        mode = STATE["mode"]
    if mode == "auth401":
        return 401, json.dumps({"error": {"message": "invalid api key"}}), "application/json"
    if mode == "quota429":
        return 429, json.dumps({"error": {"message": "rate limit / insufficient balance"}}), "application/json"
    if mode == "server500":
        return 500, json.dumps({"error": {"message": "internal error"}}), "application/json"
    if mode == "slow":
        time.sleep(STATE["slow_seconds"])
        return 200, _ok_body(), "application/json"
    if mode == "empty":
        return 200, json.dumps({"choices": []}), "application/json"
    if mode == "flaky":
        with LOCK:
            STATE["failures"] += 1
            failed = STATE["failures"] <= STATE["flaky_failures"]
        if failed:
            return 500, json.dumps({"error": {"message": "temporary failure"}}), "application/json"
        return 200, _ok_body(), "application/json"
    return 200, _ok_body(), "application/json"


def _ok_body() -> str:
    return json.dumps({
        "id": "drill-1",
        "object": "chat.completion",
        "model": "drill-model",
        "choices": [{"index": 0, "message": {"role": "assistant", "content": ANSWER},
                     "finish_reason": "stop"}],
        "usage": {"prompt_tokens": 12, "completion_tokens": 18, "total_tokens": 30},
    }, ensure_ascii=False)


def _sse(payload: dict) -> bytes:
    return ("data: " + json.dumps(payload, ensure_ascii=False) + "\n\n").encode("utf-8")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):  # 静默：演练脚本自己记录
        return

    def _send(self, status: int, body: str, content_type: str = "application/json") -> None:
        raw = body.encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self):
        if self.path.rstrip("/") == "/control":
            with LOCK:
                self._send(200, json.dumps({"mode": STATE["mode"], "hits": STATE["hits"],
                                            "failures": STATE["failures"]}, ensure_ascii=False))
            return
        if self.path.rstrip("/") in ("/health", ""):
            self._send(200, json.dumps({"status": "ok"}))
            return
        self._send(404, json.dumps({"error": "not found"}))

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b"{}"
        path = self.path.rstrip("/")
        if path == "/control":
            payload = json.loads(raw.decode("utf-8") or "{}")
            with LOCK:
                mode = payload.get("mode")
                if mode is not None:
                    if mode not in MODES:
                        self._send(400, json.dumps({"error": f"unknown mode {mode}"}))
                        return
                    STATE["mode"] = mode
                    STATE["failures"] = 0
                    STATE["hits"] = 0
                if "slow_seconds" in payload:
                    STATE["slow_seconds"] = int(payload["slow_seconds"])
                if "flaky_failures" in payload:
                    STATE["flaky_failures"] = int(payload["flaky_failures"])
                snapshot = {"mode": STATE["mode"], "slow_seconds": STATE["slow_seconds"],
                            "flaky_failures": STATE["flaky_failures"]}
            self._send(200, json.dumps(snapshot))
            return
        if not path.endswith("/chat/completions"):
            self._send(404, json.dumps({"error": "not found"}))
            return

        try:
            body = json.loads(raw.decode("utf-8") or "{}")
        except ValueError:
            body = {}
        streaming = bool(body.get("stream"))
        status, text, ctype = _next_outcome()
        if status != 200:
            self._send(status, text, ctype)
            return
        if not streaming:
            self._send(200, text, ctype)
            return

        # SSE：首帧 delta + 结束帧，保持与 OpenAI 兼容客户端一致
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Connection", "close")
        self.end_headers()
        for piece in ("这是演练", "上游的流式", "答案。"):
            self.wfile.write(_sse({"choices": [{"index": 0, "delta": {"content": piece}}]}))
            self.wfile.flush()
        self.wfile.write(b"data: [DONE]\n\n")
        self.wfile.flush()


def main() -> int:
    parser = argparse.ArgumentParser(description="OpenAI 兼容上游故障模拟服务")
    parser.add_argument("--port", type=int, default=18500)
    parser.add_argument("--mode", default="ok", choices=sorted(MODES))
    parser.add_argument("--slow-seconds", type=int, default=6)
    args = parser.parse_args()
    STATE["mode"] = args.mode
    STATE["slow_seconds"] = args.slow_seconds
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print(f"[llm-outage-mock] listening 127.0.0.1:{args.port} mode={args.mode}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())