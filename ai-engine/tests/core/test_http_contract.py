"""共享 HTTP 边界的契约测试。

三个能力 app 都调用 ``core.http`` 的装配函数，这里直接钉住它们共同遵守的
最小语义：内部认证、健康探针豁免、未处理异常降级为 503/UNAVAILABLE。
"""
from __future__ import annotations

from fastapi import FastAPI
from fastapi.testclient import TestClient

from aicourse_ai.core.http import install_internal_auth, install_unhandled_degrade


def _app() -> FastAPI:
    app = FastAPI()
    install_internal_auth(app)
    install_unhandled_degrade(app, "能力内部错误")

    @app.get("/api/v1/demo/health")
    def health():
        return {"code": 200}

    @app.get("/api/v1/demo/ok")
    def ok():
        return {"code": 200}

    @app.get("/api/v1/demo/boom")
    def boom():
        raise RuntimeError("boom")

    return app


def test_internal_auth_rejects_missing_or_wrong_key(monkeypatch):
    monkeypatch.setenv("INTERNAL_API_KEY", "guard-key")
    with TestClient(_app()) as client:
        missing = client.get("/api/v1/demo/ok")
        wrong = client.get("/api/v1/demo/ok", headers={"X-Internal-Key": "not-it"})
        good = client.get("/api/v1/demo/ok", headers={"X-Internal-Key": "guard-key"})

    assert missing.status_code == 401
    assert wrong.status_code == 401
    assert missing.json()["mode"] == "UNAVAILABLE"
    assert missing.json()["code"] == 401
    assert good.status_code == 200


def test_internal_auth_health_is_exempt(monkeypatch):
    monkeypatch.setenv("INTERNAL_API_KEY", "guard-key")
    with TestClient(_app()) as client:
        health = client.get("/api/v1/demo/health")

    assert health.status_code == 200


def test_internal_auth_is_optional_without_key(monkeypatch):
    monkeypatch.delenv("INTERNAL_API_KEY", raising=False)
    with TestClient(_app()) as client:
        assert client.get("/api/v1/demo/ok").status_code == 200


def test_unhandled_exception_returns_degraded_503(monkeypatch):
    monkeypatch.delenv("INTERNAL_API_KEY", raising=False)
    with TestClient(_app(), raise_server_exceptions=False) as client:
        resp = client.get("/api/v1/demo/boom")

    assert resp.status_code == 503
    body = resp.json()
    assert body["code"] == 503
    assert body["mode"] == "UNAVAILABLE"
    assert body["error"] == "能力内部错误"
