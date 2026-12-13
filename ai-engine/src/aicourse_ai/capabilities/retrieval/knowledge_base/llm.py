"""知识库生成后端：LLM 端点、云端/本地调用与运行期可用性。

检索与索引留在 ``service.py``；本模块只负责“把上下文交给哪个模型、失败如何记录”。
这样路由与检索测试可以替换传输层，而不用触碰索引状态。
"""

from __future__ import annotations

import logging
import os
import threading
import time
from typing import Optional

logger = logging.getLogger(__name__)

# 云端 LLM 的“真实可用性”状态：只看密钥是否非空会把 401 报成健康。
# 这里记录实际调用结果，供 /health 与 HyDE 就绪判断使用；密钥轮换后需重启引擎。
_LLM_STATE_LOCK = threading.Lock()
_LLM_AUTH_REJECTED = False
_LLM_LAST_ERROR = ""
_LLM_LAST_ERROR_AT = 0.0
_LLM_LAST_OK_AT = 0.0


def _record_llm_failure(exc: Exception) -> None:
    """记录云端调用失败；401/403 或响应体明示鉴权失败时视为凭据被拒。"""
    global _LLM_AUTH_REJECTED, _LLM_LAST_ERROR, _LLM_LAST_ERROR_AT
    response = getattr(exc, "response", None)
    status = getattr(response, "status_code", None)
    body = ""
    try:
        body = (response.text or "").strip()[:200]
    except Exception:
        body = ""
    lowered = body.lower()
    auth_hint = any(word in lowered for word in (
        "authentication", "unauthorized", "invalid api key", "api key is invalid",
        "permission denied", "凭据", "鉴权",
    ))
    with _LLM_STATE_LOCK:
        if status in (401, 403) or auth_hint:
            _LLM_AUTH_REJECTED = True
        _LLM_LAST_ERROR = (
            f"HTTP {status}: {body}" if status else f"{type(exc).__name__}: {exc}"
        )[:300]
        _LLM_LAST_ERROR_AT = time.time()


def _record_llm_success() -> None:
    """云端生成真实成功：清除凭据失败与最近错误。Ollama 兜底成功不得调用本函数。"""
    global _LLM_AUTH_REJECTED, _LLM_LAST_ERROR, _LLM_LAST_ERROR_AT, _LLM_LAST_OK_AT
    with _LLM_STATE_LOCK:
        _LLM_AUTH_REJECTED = False
        _LLM_LAST_ERROR = ""
        _LLM_LAST_ERROR_AT = 0.0
        _LLM_LAST_OK_AT = time.time()


def llm_auth_rejected() -> bool:
    with _LLM_STATE_LOCK:
        return _LLM_AUTH_REJECTED


def llm_usable() -> bool:
    """最近一次真实调用未失败且未被判凭据拒绝；仅用于健康读数与 HyDE 就绪判断。"""
    with _LLM_STATE_LOCK:
        return not _LLM_AUTH_REJECTED and not _LLM_LAST_ERROR


def reset_llm_state() -> None:
    """测试与密钥轮换后的显式复位入口。"""
    global _LLM_AUTH_REJECTED, _LLM_LAST_ERROR, _LLM_LAST_ERROR_AT, _LLM_LAST_OK_AT
    with _LLM_STATE_LOCK:
        _LLM_AUTH_REJECTED = False
        _LLM_LAST_ERROR = ""
        _LLM_LAST_ERROR_AT = 0.0
        _LLM_LAST_OK_AT = 0.0


def llm_chat_url() -> str:
    """LLM 聊天端点：默认 DeepSeek 官方，可经 `DEEPSEEK_BASE_URL` 指向 OpenAI 兼容网关。"""
    base = os.getenv("DEEPSEEK_BASE_URL", "https://api.deepseek.com/v1").strip().rstrip("/")
    return base + "/chat/completions"


def _call_deepseek(api_key: str, question: str, contexts: str) -> Optional[str]:
    import httpx

    model = os.getenv("DEEPSEEK_MODEL", "deepseek-chat")
    payload = {
        "model": model,
        "messages": [
            {"role": "system", "content": (
                "你是一个智能教学助手。请严格依据给定课程资料回答学生问题；"
                "资料不足时明确说明，不要编造。回答使用简体中文，简明、有条理。"
            )},
            {"role": "user", "content": f"课程资料：\n{contexts}\n\n问题：{question}"},
        ],
        "temperature": 0.3,
        "max_tokens": 1024,
    }
    resp = httpx.post(
        llm_chat_url(),
        headers={"Authorization": f"Bearer {api_key}"},
        json=payload,
        timeout=60.0,
    )
    resp.raise_for_status()
    data = resp.json()
    return data["choices"][0]["message"]["content"].strip() or None


def llm_provider() -> str:
    """生成后端开关：`AI_PROVIDER` 缺省为 deepseek；ollama／local 走本地。"""
    provider = os.getenv("AI_PROVIDER", "deepseek").strip().lower()
    return "ollama" if provider in ("ollama", "local") else "deepseek"


def should_fallback_to_ollama(exc: Exception) -> bool:
    """云端 401/402/403/429 或连接拒绝时回落；超时/5xx 不二次等待。"""
    status = getattr(getattr(exc, "response", None), "status_code", None)
    if status in (401, 402, 403, 429):
        return True
    try:
        import httpx
    except Exception:  # pragma: no cover - 依赖缺失时只能按状态码判定
        return False
    if isinstance(exc, httpx.TimeoutException):
        return False
    return isinstance(exc, httpx.ConnectError)


def ollama_chat_url() -> str:
    """Ollama 原生聊天端点（非 OpenAI 兼容路径）。"""
    base = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434").strip().rstrip("/")
    return base + "/api/chat"


def _trust_env_for(base_url: str) -> bool:
    """本机回环地址绕过系统代理；远程服务保留代理支持。"""
    from urllib.parse import urlparse

    host = (urlparse(base_url.strip()).hostname or "").lower()
    return host not in ("localhost", "127.0.0.1", "::1")


def ollama_trust_env() -> bool:
    return _trust_env_for(os.getenv("OLLAMA_BASE_URL", "http://localhost:11434"))


def _call_ollama(question: str, contexts: str) -> Optional[str]:
    """调用 Ollama `/api/chat`，只取最终答案；thinking 不进入正式答案。"""
    import httpx

    model = os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct")
    payload = {
        "model": model,
        "stream": False,
        "messages": [
            {"role": "system", "content": (
                "你是一个智能教学助手。请严格依据给定课程资料回答学生问题；"
                "资料不足时明确说明，不要编造。回答使用简体中文，简明、有条理。"
            )},
            {"role": "user", "content": f"课程资料：\n{contexts}\n\n问题：{question}"},
        ],
        "options": {"temperature": 0.3},
    }
    think = os.getenv("OLLAMA_THINK", "").strip().lower()
    if think in ("true", "false"):
        payload["think"] = think == "true"
    resp = httpx.post(
        ollama_chat_url(), json=payload, timeout=60.0, trust_env=ollama_trust_env()
    )
    resp.raise_for_status()
    message = resp.json().get("message") or {}
    content = (message.get("content") or "").strip()
    if not content:
        thinking = message.get("thinking") or ""
        logger.warning("Ollama 返回空答案（model=%s, thinking=%d 字符）", model, len(thinking))
        return None
    return content


def llm_health() -> dict:
    """健康检查用的生成后端状态；不改变检索服务自身 status。"""
    provider = llm_provider()
    if provider == "ollama":
        import httpx

        base = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434").strip().rstrip("/")
        model = os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct")
        try:
            resp = httpx.get(base + "/api/tags", timeout=1.0, trust_env=ollama_trust_env())
            resp.raise_for_status()
            names = [m.get("name", "") for m in (resp.json().get("models") or [])]
            installed = model in names or f"{model}:latest" in names
            return {
                "provider": "ollama",
                "model": model,
                "available": installed,
                "detail": "ok" if installed else f"model {model} not installed (ollama pull {model})",
            }
        except Exception as exc:
            return {
                "provider": "ollama",
                "model": model,
                "available": False,
                "detail": f"{type(exc).__name__}: {exc}",
            }

    configured = bool(os.getenv("DEEPSEEK_API_KEY", "").strip())
    with _LLM_STATE_LOCK:
        auth_rejected = _LLM_AUTH_REJECTED
        last_error = _LLM_LAST_ERROR
    available = configured and not auth_rejected and not last_error
    if not configured:
        detail = "DEEPSEEK_API_KEY 未配置"
    elif auth_rejected:
        status_part = last_error.split(":", 1)[0]
        detail = f"凭据被拒（{status_part or '401/403'}）"
    elif last_error:
        detail = f"最近调用失败：{last_error}"
    else:
        detail = "ok"
    return {
        "provider": "deepseek",
        "model": os.getenv("DEEPSEEK_MODEL", "deepseek-chat"),
        "available": available,
        "detail": detail,
        "configured": configured,
        "auth_rejected": auth_rejected,
        "degraded": bool(last_error),
    }
