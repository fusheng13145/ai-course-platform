# -*- coding: utf-8 -*-
"""X-06 真实网络层故障演练（替代 Mockito 故障注入）。

链路：本脚本 → 后端 `/api/ai/qa/ask` → OpenAiCompatibleProvider（真实 RestClient）
→ 本机模拟上游 `tools/ai/llm-outage-mock.py`（真实 TCP/HTTP）→ 结果落 `ai_call_logs`。

与 `LLMDegradationDrillTest` 的区别：那是类内 mock 注入；本脚本的失败发生在 socket 层
（真实状态码、空体、抖动、慢响应），因此验证的是重试、超时、类别映射、云端→本机回落
这些真实代码路径。

前置：后端以演练配置启动（见 docs/operations/active/x06-network-outage-drill-20261218.md）：

    AI_PROVIDER=deepseek
    DEEPSEEK_API_KEY=sk-drill-not-a-real-key
    DEEPSEEK_BASE_URL=http://127.0.0.1:18500/v1
    AI_READ_TIMEOUT=3
    AI_MAX_RETRIES=2

用法：
    python tools/ai/llm-outage-drill.py --report docs/operations/active/x06-network-drill-result.json
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MOCK = ROOT / "tools" / "ai" / "llm-outage-mock.py"
MOCK_PORT = 18500
API = "http://localhost:8080/api"
COURSE_ID = 4178

CASES = [
    # (mode, 说明, 期望 HTTP 状态集合, 期望 ai_call_logs 中出现的关键字)
    ("ok", "正常上游：答案来自演练上游", {200}, "drill"),
    ("auth401", "凭据被拒：回落本机 Ollama 或 503 凭据文案", {200, 503}, "CREDENTIAL_REJECTED"),
    ("quota429", "额度/限流：回落本机 Ollama 或 503 额度文案", {200, 503}, "QUOTA_OR_THROTTLED"),
    ("server500", "上游 5xx：有界重试后失败，不回落", {503}, "重试"),
    ("empty", "200 但空 choices：EMPTY_RESPONSE，不回落", {503}, "空"),
    ("flaky", "抖动两跳后恢复：重试成功", {200}, "drill"),
    ("slow", "读超时：503，不回落", {503}, "超时"),
]


def _post_json(url: str, payload: dict, cookie: str = "", xsrf: str = "") -> tuple[int, str]:
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(url, data=data, method="POST")
    req.add_header("Content-Type", "application/json")
    if cookie:
        req.add_header("Cookie", cookie)
    if xsrf:
        req.add_header("X-XSRF-TOKEN", xsrf)
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            return resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as err:
        return err.code, err.read().decode("utf-8", "replace")


def _get_json(url: str, cookie: str = "") -> tuple[int, str]:
    req = urllib.request.Request(url, method="GET")
    if cookie:
        req.add_header("Cookie", cookie)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return resp.status, resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as err:
        return err.code, err.read().decode("utf-8", "replace")


def load_dotenv() -> dict:
    """读取仓库根 .env（值只在内存中用于启动子进程，从不打印）。"""
    values: dict[str, str] = {}
    path = ROOT / ".env"
    if not path.exists():
        return values
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        text = line.strip()
        if not text or text.startswith("#") or "=" not in text:
            continue
        key, value = text.split("=", 1)
        values[key.strip()] = value.strip().strip('"').strip("'")
    return values


def stop_port(port: int) -> None:
    """停掉占用端口的进程（只本机演练用）。"""
    subprocess.run(
        ["powershell", "-NoProfile", "-Command",
         f"$c = Get-NetTCPConnection -LocalPort {port} -State Listen -ErrorAction SilentlyContinue |"
         f" Select-Object -First 1; if ($c) {{ Stop-Process -Id $c.OwningProcess -Force }}"],
        check=False, capture_output=True,
    )
    time.sleep(3)


def start_backend(dotenv: dict) -> subprocess.Popen:
    """以演练配置启动后端（直连 spring-boot:run，进程环境优先于 .env）。

    不走 start-all.py：那里 `env.update(dotenv)` 会用 .env 覆盖进程环境，
    DEEPSEEK_BASE_URL 会被改回云端地址，演练就打到真实云上去了。
    """
    env = dict(os.environ)
    env.update(dotenv)
    env.update({
        "AI_PROVIDER": "deepseek",
        "DEEPSEEK_API_KEY": "sk-drill-not-a-real-key",
        "DEEPSEEK_BASE_URL": f"http://127.0.0.1:{MOCK_PORT}/v1",
        "DEEPSEEK_MODEL": "drill-model",
        "AI_READ_TIMEOUT": "3",
        "AI_MAX_RETRIES": "2",
    })
    env.setdefault("SPRING_DATASOURCE_PASSWORD",
                   dotenv.get("MYSQL_APP_PASSWORD") or dotenv.get("MYSQL_ROOT_PASSWORD", ""))
    log = ROOT / "logs" / "test-runs" / "20261218-backend-x06-network-drill.out.log"
    log.parent.mkdir(parents=True, exist_ok=True)
    handle = log.open("w", encoding="utf-8", errors="replace")
    mvn = os.environ.get("MAVEN_HOME")
    mvn_cmd = str(Path(mvn) / "bin" / "mvn.cmd") if mvn else "mvn"
    return subprocess.Popen(
        [mvn_cmd, "-q", "-DskipTests", "spring-boot:run"],
        cwd=ROOT / "backend", env=env, stdout=handle, stderr=subprocess.STDOUT,
    )


def wait_ready(timeout_sec: int = 240) -> bool:
    deadline = time.time() + timeout_sec
    while time.time() < deadline:
        try:
            status, _ = _get_json(f"{API}/auth/me")
            if status in (200, 401, 403):
                return True
        except Exception:
            pass
        time.sleep(2)
    return False


def login(username: str, password: str) -> tuple[str, str]:
    data = json.dumps({"username": username, "password": password}).encode("utf-8")
    req = urllib.request.Request(f"{API}/auth/login", data=data, method="POST")
    req.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(req, timeout=30) as resp:
        cookie = "; ".join(
            c.split(";", 1)[0] for c in resp.headers.get_all("Set-Cookie") or [] if "=" in c
        )
    xsrf = ""
    for part in cookie.split("; "):
        if part.startswith("XSRF-TOKEN="):
            xsrf = part.split("=", 1)[1]
    return cookie, xsrf


def latest_call(scene: str) -> dict:
    """读最近一条 ai_call_logs（只连本机开发库，不打印口令）。"""
    sys.path.insert(0, str(ROOT / "tools" / "ops"))
    import importlib.util

    spec = importlib.util.spec_from_file_location("ai_trace_query", ROOT / "tools" / "ops" / "ai-trace-query.py")
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    env = module.load_env()
    conn = module.connect(env)
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT scene, provider, model, success, error_msg, fallback_used, fallback_reason,"
                " retrieval_mode, source_count, duration_ms, created_at"
                " FROM ai_call_logs WHERE scene = %s ORDER BY id DESC LIMIT 1",
                (scene,),
            )
            return cur.fetchone() or {}
    finally:
        conn.close()


def main() -> int:
    parser = argparse.ArgumentParser(description="X-06 真实网络层故障演练")
    parser.add_argument("--report", default="docs/operations/active/x06-network-drill-result.json")
    parser.add_argument("--username", default="student")
    parser.add_argument("--password", default="123456")
    parser.add_argument("--admin-password", default="123456")
    parser.add_argument("--start-backend", action="store_true",
                        help="按演练配置重启后端（进程环境优先，绕过 .env 覆盖）")
    args = parser.parse_args()

    mock = subprocess.Popen([sys.executable, str(MOCK), "--port", str(MOCK_PORT)],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    results: list[dict] = []
    backend = None
    try:
        if args.start_backend:
            stop_port(8080)
            backend = start_backend(load_dotenv())
            if not wait_ready():
                raise SystemExit("后端在 240s 内未就绪，演练终止")
            print("[setup] 后端已以演练配置启动", flush=True)
        for _ in range(20):
            status, _ = _get_json(f"http://127.0.0.1:{MOCK_PORT}/health")
            if status == 200:
                break
            time.sleep(0.3)
        cookie, xsrf = login(args.username, args.password)
        # 运行时把供应商切到 deepseek：system_configs['ai.provider'] 会覆盖启动配置，
        # 不切换则流量走本机 Ollama，演练对不上真实云端链路。
        admin_cookie, admin_xsrf = login("admin", args.admin_password)
        status, body = _post_json(f"{API}/admin/ai/provider", {"provider": "deepseek"},
                                  admin_cookie, admin_xsrf)
        print(f"[setup] 切换供应商 deepseek -> HTTP {status} {body[:120]}", flush=True)
        if status != 200:
            raise SystemExit("供应商切换失败，终止演练")
        for mode, desc, expected_status, expected_marker in CASES:
            _post_json(f"http://127.0.0.1:{MOCK_PORT}/control", {"mode": mode})
            started = time.time()
            status, body = _post_json(
                f"{API}/ai/qa/ask",
                {"courseId": COURSE_ID, "question": "三次握手为什么需要三次？"},
                cookie, xsrf,
            )
            elapsed = round(time.time() - started, 2)
            call = latest_call("QA_ASK")
            call = {k: (str(v) if hasattr(v, "isoformat") else v) for k, v in call.items()}
            record = {
                "mode": mode,
                "description": desc,
                "httpStatus": status,
                "elapsedSec": elapsed,
                "expectedStatus": sorted(expected_status),
                "statusOk": status in expected_status,
                "callLog": call,
                "bodyHead": body[:300],
            }
            blob = json.dumps(record, ensure_ascii=False)
            record["markerOk"] = expected_marker in blob
            record["passed"] = record["statusOk"] and record["markerOk"]
            results.append(record)
            print(f"[{mode}] HTTP {status} {elapsed}s fallback={call.get('fallback_used')} "
                  f"success={call.get('success')} err={(call.get('error_msg') or '')[:60]} "
                  f"-> {'PASS' if record['passed'] else 'FAIL'}", flush=True)
            time.sleep(1)
    finally:
        mock.terminate()
        try:
            mock.wait(timeout=5)
        except subprocess.TimeoutExpired:
            mock.kill()
        if backend is not None:
            subprocess.run(
                ["powershell", "-NoProfile", "-Command",
                 "Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -like '*spring-boot:run*' }"
                 " | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }"],
                check=False, capture_output=True,
            )

    passed = sum(1 for r in results if r["passed"])
    report = {
        "generatedAt": datetime.now().isoformat(timespec="seconds"),
        "target": f"{API}/ai/qa/ask",
        "upstream": f"http://127.0.0.1:{MOCK_PORT}/v1",
        "cases": results,
        "passed": passed,
        "total": len(results),
    }
    out = ROOT / args.report
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"[llm-outage-drill] {passed}/{len(results)} passed -> {out.relative_to(ROOT)}")
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())