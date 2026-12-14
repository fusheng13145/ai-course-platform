"""云端优先 + 本机 Ollama 兜底的单元测试（不触碰真实网络）。

覆盖：402 欠费 / 429 限流 / 401 凭据被拒 / Key 缺失 → 回落；5xx 与超时 → 原样上抛；
显式 AI_PROVIDER=ollama 时直连本地、不触碰云端。
"""
import pytest


class FakeHttpError(Exception):
    def __init__(self, status_code):
        super().__init__(f"HTTP {status_code}")
        self.response = type("Resp", (), {"status_code": status_code})()


@pytest.fixture()
def backend_mod(monkeypatch):
    from aicourse_ai.retrieval.docgraph import generation as backend

    monkeypatch.setattr(backend.config, "ai_provider", lambda: "deepseek")
    calls = {"cloud": 0, "local": 0}

    def cloud(*_a, **_k):
        calls["cloud"] += 1
        return "cloud-answer"

    def local(*_a, **_k):
        calls["local"] += 1
        return "local-answer"

    monkeypatch.setattr(backend, "_openai_chat", cloud)
    monkeypatch.setattr(backend, "_ollama_chat", local)
    return backend, calls


@pytest.mark.parametrize("status", [401, 402, 403, 429])
def test_credential_or_quota_failure_falls_back(backend_mod, monkeypatch, status):
    backend, calls = backend_mod

    def boom(*_a, **_k):
        calls["cloud"] += 1
        raise FakeHttpError(status)

    monkeypatch.setattr(backend, "_openai_chat", boom)
    assert backend.call_llm("hi") == "local-answer"
    assert calls["local"] == 1


def test_missing_key_falls_back(backend_mod, monkeypatch):
    backend, calls = backend_mod

    def boom(*_a, **_k):
        calls["cloud"] += 1
        raise RuntimeError("DeepSeek 配置不完整：缺少 DEEPSEEK_API_KEY")

    monkeypatch.setattr(backend, "_openai_chat", boom)
    assert backend.call_llm("hi") == "local-answer"
    assert calls["local"] == 1


def test_upstream_error_does_not_fall_back(backend_mod, monkeypatch):
    backend, calls = backend_mod

    def boom(*_a, **_k):
        calls["cloud"] += 1
        raise FakeHttpError(503)

    monkeypatch.setattr(backend, "_openai_chat", boom)
    with pytest.raises(FakeHttpError):
        backend.call_llm("hi")
    assert calls["local"] == 0


def test_connection_error_falls_back_offline(backend_mod, monkeypatch):
    """离线演示的常态：DNS 解析失败属于 ConnectionError，应回落本地而不是抽取式降级。"""
    backend, calls = backend_mod
    import requests

    def boom(*_a, **_k):
        calls["cloud"] += 1
        raise requests.exceptions.ConnectionError("getaddrinfo failed")

    monkeypatch.setattr(backend, "_openai_chat", boom)
    assert backend.call_llm("hi") == "local-answer"
    assert calls["local"] == 1


def test_timeout_does_not_fall_back(backend_mod, monkeypatch):
    """超时已经让用户等过一次，再跑 7B 会把等待翻倍，保持 503。"""
    backend, calls = backend_mod
    import requests

    def boom(*_a, **_k):
        calls["cloud"] += 1
        raise requests.exceptions.ConnectTimeout("timed out")

    monkeypatch.setattr(backend, "_openai_chat", boom)
    with pytest.raises(requests.exceptions.Timeout):
        backend.call_llm("hi")
    assert calls["local"] == 0


def test_cloud_ok_does_not_touch_local(backend_mod):
    backend, calls = backend_mod
    assert backend.call_llm("hi") == "cloud-answer"
    assert calls == {"cloud": 1, "local": 0}


def test_explicit_ollama_skips_cloud(backend_mod, monkeypatch):
    backend, calls = backend_mod
    monkeypatch.setattr(backend.config, "ai_provider", lambda: "ollama")
    assert backend.call_llm("hi") == "local-answer"
    assert calls == {"cloud": 0, "local": 1}


def test_generate_answer_falls_back_to_ollama_on_401(monkeypatch):
    """语料生成层用自己的 call_deepseek/call_ollama，不能只看 docgraph 的 call_llm。"""
    from aicourse_ai.retrieval.corpus import llm as rag_llm
    from aicourse_ai.retrieval.corpus import service as ke

    monkeypatch.setenv("AI_PROVIDER", "deepseek")
    monkeypatch.setenv("DEEPSEEK_API_KEY", "sk-test")
    monkeypatch.setattr(rag_llm, "call_deepseek", lambda *a, **k: (_ for _ in ()).throw(FakeHttpError(401)))
    monkeypatch.setattr(rag_llm, "call_ollama", lambda *a, **k: "local-answer")

    contexts = [{"document_name": "进程与线程", "snippet": "进程是资源分配单位，线程是调度单位。"}]
    answer, mode = ke.generate_answer("进程和线程的区别？", contexts)
    assert mode == "LLM"
    assert answer == "local-answer"


def test_generate_answer_timeout_stays_extractive(monkeypatch):
    import httpx
    from aicourse_ai.retrieval.corpus import llm as rag_llm
    from aicourse_ai.retrieval.corpus import service as ke

    monkeypatch.setenv("AI_PROVIDER", "deepseek")
    monkeypatch.setenv("DEEPSEEK_API_KEY", "sk-test")
    monkeypatch.setattr(
        rag_llm, "call_deepseek",
        lambda *a, **k: (_ for _ in ()).throw(httpx.ReadTimeout("slow")),
    )
    monkeypatch.setattr(rag_llm, "call_ollama", lambda *a, **k: "local-answer")

    contexts = [{"document_name": "进程与线程", "snippet": "进程是资源分配单位，线程是调度单位。"}]
    answer, mode = ke.generate_answer("进程和线程的区别？", contexts)
    assert mode == "EXTRACTIVE"
    assert "根据课程资料" in answer
