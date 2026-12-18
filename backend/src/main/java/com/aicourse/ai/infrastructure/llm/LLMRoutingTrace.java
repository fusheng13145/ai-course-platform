package com.aicourse.ai.infrastructure.llm;

/** 一次同步/结构化调用的实际路由结果：用于 ai_call_logs 记录真实供应商、模型与回落归因。 */
public record LLMRoutingTrace(
        String primaryProvider,
        String actualProvider,
        String actualModel,
        boolean fallbackUsed,
        String fallbackReason) {
}