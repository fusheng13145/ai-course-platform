"""HyDE 查询扩展：生成假设答案，只替换向量支路的查询文本。

失败必须回退原 query，绝不把空串当查询；连续失败会短时熔断，避免每次检索都白等
一个外网往返。缓存与熔断状态只属于本模块，检索主流程不感知。
"""
from __future__ import annotations

import logging
import os
import threading
import time
from collections import OrderedDict
from typing import Optional

from . import llm as backend
from . import settings

logger = logging.getLogger(__name__)

_HYDE_PROMPT = (
    "以课程教材的口吻，写一段不超过 150 字的解释段落，直接回答下面的问题。"
    "只输出段落正文：不要分点、不要复述问题、不要写“根据资料”这类开场。"
)

# HyDE 是检索里唯一的外网 LLM 调用（本机实测约 300ms）。同一问题在短 TTL 内复用
# 假设答案，不改变单次检索语义；缓存键带 provider，切换模型不会串结果。
_CACHE: "OrderedDict[tuple[str, str], tuple[float, str]]" = OrderedDict()
_CACHE_LOCK = threading.Lock()
_CACHE_MAX = max(16, int(os.getenv("RAG_HYDE_CACHE_MAX", "512")))
_CACHE_TTL = max(0.0, float(os.getenv("RAG_HYDE_CACHE_TTL", "300")))

# HyDE 熔断：密钥失效（401）或持续超时时，每次检索都白等一个外网往返。
# 连续失败达到阈值后冷却一段时间，期间直接回退原 query；成功后立即恢复。
_FAIL_COUNT = 0
_FAIL_UNTIL = 0.0
_FAIL_LOCK = threading.Lock()
_FAIL_THRESHOLD = max(1, int(os.getenv("RAG_HYDE_FAIL_THRESHOLD", "3")))
_FAIL_COOLDOWN = max(1.0, float(os.getenv("RAG_HYDE_FAIL_COOLDOWN", "60")))


def llm_ready() -> bool:
    """HyDE 能否真调 LLM。DeepSeek 看密钥且未被实际调用判 401/403；
    Ollama 需显式放行（见 `settings.hyde_allow_ollama`）。"""
    if not settings.hyde_enabled():
        return False
    if backend.llm_provider() == "deepseek":
        return bool(os.getenv("DEEPSEEK_API_KEY", "").strip()) and backend.llm_usable()
    return settings.hyde_allow_ollama()


def generate(query: str) -> Optional[str]:
    """生成假设答案（Hypothetical Document Embeddings）。

    返回 None 表示未启用或生成失败——调用方必须原样退回原 query。
    """
    text = (query or "").strip()
    if not text or not llm_ready():
        return None
    global _FAIL_COUNT, _FAIL_UNTIL
    now = time.monotonic()
    with _FAIL_LOCK:
        if now < _FAIL_UNTIL:
            return None
    cache_key = (backend.llm_provider(), text)
    if _CACHE_TTL > 0:
        with _CACHE_LOCK:
            cached = _CACHE.get(cache_key)
            if cached and now - cached[0] < _CACHE_TTL:
                _CACHE.move_to_end(cache_key)
                return cached[1]
            if cached:
                _CACHE.pop(cache_key, None)
    try:
        import httpx

        if backend.llm_provider() == "deepseek":
            payload = {
                "model": os.getenv("DEEPSEEK_MODEL", "deepseek-chat"),
                "messages": [
                    {"role": "system", "content": _HYDE_PROMPT},
                    {"role": "user", "content": text},
                ],
                "temperature": 0.3,
                "max_tokens": 256,
            }
            resp = httpx.post(
                backend.llm_chat_url(),
                headers={"Authorization": f"Bearer {os.getenv('DEEPSEEK_API_KEY', '').strip()}"},
                json=payload,
                timeout=settings.hyde_timeout(),
            )
            resp.raise_for_status()
            content = (resp.json()["choices"][0]["message"]["content"] or "").strip()
        else:
            payload = {
                "model": os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct"),
                "stream": False,
                "messages": [
                    {"role": "system", "content": _HYDE_PROMPT},
                    {"role": "user", "content": text},
                ],
                "options": {"temperature": 0.3, "num_predict": 256},
            }
            resp = httpx.post(backend.ollama_chat_url(), json=payload,
                              timeout=settings.hyde_timeout(),
                              trust_env=backend.ollama_trust_env())
            resp.raise_for_status()
            # 思考内容不进假设答案（与生成链路同口径）
            content = ((resp.json().get("message") or {}).get("content") or "").strip()
        value = content[:600] or None
        if value:
            if backend.llm_provider() == "deepseek":
                backend.record_success()
            with _FAIL_LOCK:
                _FAIL_COUNT = 0
                _FAIL_UNTIL = 0.0
            if _CACHE_TTL > 0:
                with _CACHE_LOCK:
                    _CACHE[cache_key] = (now, value)
                    _CACHE.move_to_end(cache_key)
                    while len(_CACHE) > _CACHE_MAX:
                        _CACHE.popitem(last=False)
        return value
    except Exception as exc:
        # 不记 dep_error：HyDE 是增强项，单次失败不代表引擎故障
        if backend.llm_provider() == "deepseek":
            backend.record_failure(exc)
        with _FAIL_LOCK:
            _FAIL_COUNT += 1
            if _FAIL_COUNT >= _FAIL_THRESHOLD:
                _FAIL_UNTIL = time.monotonic() + _FAIL_COOLDOWN
                _FAIL_COUNT = 0
        logger.debug("HyDE 生成失败，回退原 query：%s: %s", type(exc).__name__, exc)
        return None


def hyde_status() -> dict:
    return {"enabled": settings.hyde_enabled(), "llm_ready": llm_ready(),
            "timeout_sec": settings.hyde_timeout(), "provider": backend.llm_provider()}


def reset_state() -> None:
    global _FAIL_COUNT, _FAIL_UNTIL
    with _CACHE_LOCK:
        _CACHE.clear()
        _FAIL_COUNT = 0
        _FAIL_UNTIL = 0.0
