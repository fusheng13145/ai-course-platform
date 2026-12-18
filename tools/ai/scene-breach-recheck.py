# -*- coding: utf-8 -*-
"""真实复测：三个 BREACH 场景（WEAK_POINTS / LEARNING_ADVICE / QA_STREAM）当前成功率与耗时。"""

import json
import time
import urllib.parse
import urllib.request
from http.cookiejar import CookieJar

API = "http://localhost:8080/api"
jar = CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def xsrf() -> str:
    for c in jar:
        if c.name.upper() == "XSRF-TOKEN":
            return urllib.parse.unquote(c.value)
    return ""


def req(method: str, url: str, payload: dict | None = None, stream: bool = False):
    data = json.dumps(payload).encode() if payload is not None else None
    r = urllib.request.Request(url, data=data, method=method)
    if data is not None:
        r.add_header("Content-Type", "application/json")
    r.add_header("X-XSRF-TOKEN", xsrf())
    started = time.time()
    try:
        with opener.open(r, timeout=180) as resp:
            body = resp.read().decode("utf-8", "replace")
            return resp.status, body, time.time() - started
    except urllib.error.HTTPError as err:
        return err.code, err.read().decode("utf-8", "replace"), time.time() - started


print("login:", req("POST", f"{API}/auth/login", {"username": "student", "password": "123456"})[0])
for path in ("/ai/analysis/weak-points?courseId=4178", "/ai/advice/learning?courseId=4178"):
    status, body, secs = req("GET", API + path)
    print(f"{path} -> {status} {secs:.1f}s {body[:160]}")

# 流式问答是 GET + SSE：读几个事件后主动关闭连接，观察后端如何记这一条
query = urllib.parse.urlencode({"question": "TCP 三次握手的第三个报文是什么", "courseId": 4178})
r = urllib.request.Request(f"{API}/ai/qa/stream?{query}", method="GET")
r.add_header("Accept", "text/event-stream")
started = time.time()
try:
    with opener.open(r, timeout=120) as resp:
        events = 0
        while events < 3:
            line = resp.readline()
            if not line:
                break
            if line.strip():
                events += 1
        print(f"/ai/qa/stream -> {resp.status} 前 {events} 个事件耗时 {time.time() - started:.1f}s（随后主动断开）")
except urllib.error.HTTPError as err:
    print(f"/ai/qa/stream -> {err.code} {time.time() - started:.1f}s {err.read().decode('utf-8', 'replace')[:160]}")