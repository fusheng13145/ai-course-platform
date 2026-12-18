# -*- coding: utf-8 -*-
"""检索探针：打印 4178 课程对给定问题的 top-k 命中标题与片段首行。"""

import json
import sys
import urllib.parse
import urllib.request
from http.cookiejar import CookieJar

API = "http://localhost:8080/api"
COURSE_ID = 4178
jar = CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def xsrf() -> str:
    for cookie in jar:
        if cookie.name.upper() == "XSRF-TOKEN":
            return urllib.parse.unquote(cookie.value)
    return ""


def post(url: str, payload: dict) -> dict:
    req = urllib.request.Request(url, data=json.dumps(payload).encode(), method="POST")
    req.add_header("Content-Type", "application/json")
    req.add_header("X-XSRF-TOKEN", xsrf())
    with opener.open(req, timeout=90) as resp:
        return json.loads(resp.read().decode())


post(f"{API}/auth/login", {"username": "student", "password": "123456"})
for question in sys.argv[1:] or ["OSI 七层模型包含哪几层", "TCP 三次握手过程"]:
    query = urllib.parse.urlencode({"query": question, "courseId": COURSE_ID, "topK": 5})
    payload = post(f"{API}/rag/retrieve?{query}", {})
    data = payload.get("data") or {}
    print(f"\n== {question}  mode={data.get('retrieval') or data.get('mode')} n={len(data.get('results') or [])}")
    for item in data.get("results") or []:
        title = item.get("documentName") or item.get("document_name") or "(无标题)"
        score = item.get("relevanceScore") if item.get("relevanceScore") is not None else item.get("relevance_score")
        text = (item.get("snippet") or item.get("content") or item.get("text") or "").replace("\n", " ")
        print(f"  - {title} score={score} len={len(text)} :: {text[:120]}")