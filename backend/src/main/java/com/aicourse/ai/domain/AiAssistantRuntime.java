package com.aicourse.ai.domain;

import com.aicourse.ai.infrastructure.llm.LLMProvider;

/**
 * 单次问答使用的助手运行时快照。
 *
 * <p>provider 为 null 表示沿用全局路由供应商；非空时按助手 API 配置调用。
 * 快照在请求线程内构造，避免异步链路再查库或读 ThreadLocal。</p>
 */
public record AiAssistantRuntime(
        Long id,
        String name,
        String systemPrompt,
        Double temperature,
        Integer maxTokens,
        Integer historyLimit,
        LLMProvider provider
) {
}
