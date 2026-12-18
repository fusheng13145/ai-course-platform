package com.aicourse.ai.infrastructure.llm;

import com.aicourse.ai.domain.AIService;
import java.util.List;
import java.util.Map;

/**
 * 大语言模型（LLM）供应商抽象
 * <p>
 * 将底层模型调用从 {@code AIService} 中解耦，使系统可在 DeepSeek / OpenAI / 通义千问(Qwen)
 * 等供应商之间自由切换，而无需改动业务代码。新增模型只需新增一个 {@link LLMProvider} 实现
 * 并在配置 {@code ai.provider} 中登记即可。
 */
public interface LLMProvider {

    /**
     * 执行一次对话补全（无结构化约束）
     *
     * @param messages     角色-内容消息列表（role/content）
     * @param temperature  采样温度，可空（使用供应商默认）
     * @return 模型返回的文本
     */
    String complete(List<Map<String, String>> messages, Double temperature);

    /**
     * 执行一次对话补全，并要求模型以 JSON 对象形式返回（用于结构化输出）
     *
     * @param messages     角色-内容消息列表（role/content）
     * @param temperature  采样温度，可空
     * @param jsonSchema   可选的 JSON Schema 描述（作为 system 提示的一部分，引导模型输出）
     * @return 模型返回的 JSON 文本
     */
    String completeJson(List<Map<String, String>> messages, Double temperature, String jsonSchema);

    /**
     * 执行一次流式对话补全（SSE 逐 token 推送）
     * <p>
     * 与 {@link #complete} 不同，本方法以 SSE（Server-Sent Events）方式流式返回，
     * 每个 Flux 事件为一个 content delta 片段，前端可实时渲染打字机效果。
     * 实现类需在请求体中设置 {@code "stream": true} 并解析 SSE {@code data:} 行。
     *
     * @param messages     角色-内容消息列表（role/content）
     * @param temperature  采样温度，可空
     * @return 流式内容增量（由 reactor.core.publisher.Flux 封装）
     */
    reactor.core.publisher.Flux<String> stream(List<Map<String, String>> messages, Double temperature);

    /**
     * 供应商标识（如 deepseek / openai / qwen）
     */
    String name();

    /**
     * 当前实际使用的模型名（如 deepseek-chat / qwen2.5:7b-instruct）。
     *
     * <p>用于 AI 调用审计：同一个供应商可能切换模型，只记 provider 无法回答“这条答案是谁生成的”。
     * 未配置/无法确定时返回 {@code null}，不阻断调用。</p>
     */
    default String model() {
        return null;
    }

    /**
     * 是否已正确配置（如 API Key 非空）。未配置时业务层应返回清晰的提示而非伪造内容。
     */
    boolean isConfigured();

    /**
     * 取走并清除本线程最近一次调用的实际路由结果（是否回落本机 Ollama、实际供应商/模型）。
     * <p>默认返回 {@code null} 表示该供应商未提供路由归因；路由型供应商覆盖本方法。</p>
     */
    default LLMRoutingTrace consumeRoutingTrace() {
        return null;
    }
}
