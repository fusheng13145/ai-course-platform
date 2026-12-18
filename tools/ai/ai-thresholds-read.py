# -*- coding: utf-8 -*-
"""读阈值看板：按天窗打印每个场景的 status 与读数（管理员）。

窗口参数形如 `7`、`7@1`（天数@学院ID，后者走院系口径）。
"""

import json
import sys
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


def call(method: str, url: str, payload: dict | None = None) -> dict:
    data = json.dumps(payload).encode() if payload is not None else None
    r = urllib.request.Request(url, data=data, method=method)
    if data is not None:
        r.add_header("Content-Type", "application/json")
    r.add_header("X-XSRF-TOKEN", xsrf())
    with opener.open(r, timeout=120) as resp:
        return json.loads(resp.read().decode())


call("POST", f"{API}/auth/login", {"username": "admin", "password": "123456"})
for spec in (sys.argv[1:] or ["1", "7", "30"]):
    days_text, _, college_text = spec.partition("@")
    days = int(days_text)
    url = f"{API}/admin/statistics/ai-thresholds?days={days}"
    label = f"days={days}"
    if college_text:
        url += f"&collegeId={int(college_text)}"
        label += f" collegeId={int(college_text)}"
    payload = call("GET", url)
    data = payload.get("data")
    rows = data if isinstance(data, list) else (data or {}).get("scenes") or (data or {}).get("items") or []
    print(f"\n== {label}  scenes={len(rows)}")
    for row in rows:
        if isinstance(row, dict):
            print({k: row.get(k) for k in ("scene", "status", "calls", "cancelledCalls", "successRate",
                                           "fallbackRate", "avgDurationMs") if k in row}, row.get("breaches"))