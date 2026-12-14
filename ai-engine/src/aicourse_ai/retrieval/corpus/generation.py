"""基于检索上下文生成回答，并给出可识别的降级状态。

三态语义：
- ``LLM``         云端/本地模型生成成功；
- ``EXTRACTIVE``  无密钥或调用失败，但有检索资料——抽取式兜底；
- ``UNAVAILABLE`` LLM 不可用且无检索资料——可识别的失败，answer 置空。
"""
from __future__ import annotations

import logging
import os

from . import llm as backend

logger = logging.getLogger(__name__)


def generate_answer(question: str, contexts: list[dict]) -> tuple[str, str]:
    """基于检索上下文生成回答。返回 (answer, mode_tag)。"""
    joined = "\n\n".join(
        f"[资料{i + 1}] {r['document_name']}：{r['snippet']}"
        for i, r in enumerate(contexts)
    ) or "（无检索资料）"

    provider = backend.llm_provider()
    if provider == "ollama":
        try:
            answer = backend.call_ollama(question, joined)
            if answer:
                return answer, "LLM"
            logger.warning("Ollama 未产出最终答案，降级为抽取式回答（model=%s）",
                           os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct"))
        except Exception as exc:
            # 与 DeepSeek 同一条降级语义：失败只留痕，不阻断契约响应。
            logger.warning("Ollama 调用失败，降级为抽取式回答：%s: %s",
                           type(exc).__name__, exc)
    else:
        api_key = os.getenv("DEEPSEEK_API_KEY", "").strip()
        if api_key:
            try:
                answer = backend.call_deepseek(api_key, question, joined)
                if answer:
                    backend.record_success()
                    return answer, "LLM"
                # 200 但空内容同样是不成功的生成，留痕后走抽取式
                logger.warning("LLM 返回空内容，降级为抽取式回答（model=%s）",
                               os.getenv("DEEPSEEK_MODEL", "deepseek-chat"))
            except Exception as exc:
                backend.record_failure(exc)
                # 必须留痕：401（密钥失效）/超时/配额用尽/DNS 失败的处置完全不同，
                # 若一律 `pass`，「真实 LLM 从未成功」这类故障在日志里无从定位。
                # 降级本身不阻断契约响应（抽取式兜底照常返回）。
                logger.warning("LLM 调用失败：%s: %s", type(exc).__name__, exc)
                if backend.should_fallback_to_ollama(exc):
                    try:
                        answer = backend.call_ollama(question, joined)
                        if answer:
                            logger.warning("云端生成不可用（%s），已回落本机 Ollama（model=%s）",
                                           type(exc).__name__,
                                           os.getenv("OLLAMA_MODEL", "qwen2.5:7b-instruct"))
                            return answer, "LLM"
                    except Exception as exc2:
                        logger.warning("本机 Ollama 兜底也失败：%s: %s",
                                       type(exc2).__name__, exc2)
                logger.warning("降级为抽取式回答")
        else:
            # 未配密钥是预期内的部署形态（Java 侧 RAG_ENABLED=false 亦回退纯 LLM），
            # 记 info 而非 warning，避免与真实故障混成一类。
            logger.info("未配置 DEEPSEEK_API_KEY，直接使用抽取式回答")

    # 抽取式兜底：取最相关块的首句拼接
    picks = [r["snippet"].strip() for r in contexts[:3] if r.get("snippet", "").strip()]
    if picks:
        return "根据课程资料：" + "；".join(p[:120] for p in picks), "EXTRACTIVE"
    # LLM 不可用且无检索资料：返回可识别的失败（空 answer + UNAVAILABLE 标记），
    # 绝不返回看起来像成功的占位字符串。
    return "", "UNAVAILABLE"
