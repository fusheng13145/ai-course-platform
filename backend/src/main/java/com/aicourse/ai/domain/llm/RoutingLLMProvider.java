package com.aicourse.ai.domain.llm;

import com.aicourse.ai.infrastructure.llm.*;
import com.aicourse.governance.model.SystemConfig;
import com.aicourse.ai.domain.AIService;
import com.aicourse.shared.web.exception.LLMUnavailableException;
import com.aicourse.governance.domain.SystemConfigService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;

/**
 * 路由型 LLM 供应商（支持运行时热切换）
 * <p>
 * 持有全部底层供应商实现（DeepSeek / OpenAI / Qwen / Ollama），在每次调用时依据
 * {@code system_configs} 中 {@code ai.provider} 的当前值（缺省回退启动配置 {@code ai.provider}）动态选择，
 * 从而实现「管理员在配置页切换模型 → 立即生效、无需重启」。各底层供应商仍由
 * {@link LLMProviderConfig} 以单例方式构建并注入本类，业务层 {@code AIService} 仅依赖 {@link LLMProvider} 接口。
 * <p>
 * <b>云端优先 + 本地兜底</b>：当解析到的供应商是云端（当前配置口径为 DeepSeek），且失败原因是
 * 「未配置 Key / 凭据被拒（401/403）/ 额度不足或限流（402/429）」时，自动回落本机 Ollama，
 * 让离线演示与欠费场景仍可用；网络不可达、超时、空响应仍原样抛 503——这类失败回落只会把
 * 一次超时变成两次等待，且会掩盖真实上游故障。
 */
@Component
@Slf4j
public class RoutingLLMProvider implements LLMProvider {

    private static final String CFG_PROVIDER = "ai.provider";
    private static final ThreadLocal<LLMRoutingTrace> LAST_TRACE = new ThreadLocal<>();

    private final LLMProvider deepSeek;
    private final LLMProvider openAi;
    private final LLMProvider qwen;
    private final LLMProvider ollama;
    private final SystemConfigService systemConfigService;
    private final String defaultProvider;

    public RoutingLLMProvider(DeepSeekProvider deepSeek,
                             OpenAiProvider openAi,
                             QwenProvider qwen,
                             OllamaProvider ollama,
                             SystemConfigService systemConfigService,
                             @Value("${ai.provider:deepseek}") String defaultProvider) {
        this.deepSeek = deepSeek;
        this.openAi = openAi;
        this.qwen = qwen;
        this.ollama = ollama;
        this.systemConfigService = systemConfigService;
        this.defaultProvider = defaultProvider;
    }

    /**
     * 解析当前应启用的底层供应商（实时读取配置，实现热切换）
     */
    private LLMProvider resolve() {
        String key = defaultProvider;
        try {
            String cfg = systemConfigService.getConfigValue(CFG_PROVIDER);
            if (cfg != null && !cfg.isBlank()) {
                key = cfg.trim().toLowerCase();
            }
        } catch (Exception e) {
            log.debug("读取 ai.provider 失败，回退启动配置: {}", e.getMessage());
        }
        return switch (key) {
            case "openai" -> openAi;
            case "qwen", "qwen2", "dashscope" -> qwen;
            case "ollama", "local" -> ollama;
            default -> deepSeek;
        };
    }

    /**
     * 是否应回落到本机 Ollama：仅「Key 缺失 / 凭据被拒 / 额度或限流」三类。
     * 云端未配置 Ollama（无模型/地址）时不回落，避免把配置问题变成更难排查的 503。
     */
    private boolean shouldFallbackToOllama(LLMProvider primary, Throwable error) {
        if (primary != deepSeek || !(error instanceof LLMUnavailableException ex)) {
            return false;
        }
        LLMUnavailableException.Kind kind = ex.kind();
        boolean quotaOrCredential = kind == LLMUnavailableException.Kind.NOT_CONFIGURED
                || kind == LLMUnavailableException.Kind.CREDENTIAL_REJECTED
                || kind == LLMUnavailableException.Kind.QUOTA_OR_THROTTLED;
        if (!quotaOrCredential) {
            return false;
        }
        boolean ready = ollama.isConfigured();
        if (ready) {
            log.warn("云端 DeepSeek 不可用（{}），回落本机 Ollama：{}", kind, ex.getMessage());
        } else {
            log.warn("云端 DeepSeek 不可用（{}），但本机 Ollama 未配置，保持 503", kind);
        }
        return ready;
    }

    @Override
    public String name() {
        return "router(" + resolve().name() + ")";
    }

    /** 当前实际选中的底层模型名；解析失败返回 null。 */
    @Override
    public String model() {
        try {
            return resolve().model();
        } catch (Exception e) {
            log.debug("读取 LLM 模型名失败，按未知处理: {}", e.getMessage());
            return null;
        }
    }

    /** 当前配置选中的底层供应商（不含降级判断）。 */
    public String activeProviderName() {
        return resolve().name();
    }

    /** 主供应商自身是否已具备可用凭据（区别于 isConfigured 的“含降级可用”）。 */
    public boolean primaryConfigured() {
        return resolve().isConfigured();
    }

    /** 主供应商不可用、但本机 Ollama 可用时为 true，调用会实际走降级。 */
    public boolean fallbackActive() {
        return !resolve().isConfigured() && ollama.isConfigured();
    }

    @Override
    public boolean isConfigured() {
        return resolve().isConfigured() || ollama.isConfigured();
    }

    @Override
    public String complete(List<Map<String, String>> messages, Double temperature) {
        LLMProvider primary = resolve();
        LAST_TRACE.remove();
        try {
            String out = primary.complete(messages, temperature);
            setTrace(primary, primary, false, null);
            return out;
        } catch (LLMUnavailableException e) {
            if (shouldFallbackToOllama(primary, e)) {
                try {
                    String out = ollama.complete(messages, temperature);
                    setTrace(primary, ollama, true, e);
                    return out;
                } catch (RuntimeException fallbackFailure) {
                    setTrace(primary, ollama, true, e);
                    throw fallbackFailure;
                }
            }
            setTrace(primary, primary, false, null);
            throw e;
        } catch (RuntimeException e) {
            setTrace(primary, primary, false, null);
            throw e;
        }
    }

    @Override
    public String completeJson(List<Map<String, String>> messages, Double temperature, String jsonSchema) {
        LLMProvider primary = resolve();
        LAST_TRACE.remove();
        try {
            String out = primary.completeJson(messages, temperature, jsonSchema);
            setTrace(primary, primary, false, null);
            return out;
        } catch (LLMUnavailableException e) {
            if (shouldFallbackToOllama(primary, e)) {
                try {
                    String out = ollama.completeJson(messages, temperature, jsonSchema);
                    setTrace(primary, ollama, true, e);
                    return out;
                } catch (RuntimeException fallbackFailure) {
                    setTrace(primary, ollama, true, e);
                    throw fallbackFailure;
                }
            }
            setTrace(primary, primary, false, null);
            throw e;
        } catch (RuntimeException e) {
            setTrace(primary, primary, false, null);
            throw e;
        }
    }

    @Override
    public Flux<String> stream(List<Map<String, String>> messages, Double temperature) {
        return Flux.defer(() -> {
            LLMProvider primary = resolve();
            LAST_TRACE.remove();
            // 主供应商根本没配 Key 时，OpenAI 兼容实现会返回空流；先回落本机 Ollama，
            // 否则空流会被前端当成“正常结束但零 token”，最终只显示通用失败。
            if (!primary.isConfigured() && ollama.isConfigured()) {
                log.warn("主供应商 {} 未配置，流式请求回落本机 Ollama", primary.name());
                LAST_TRACE.set(new LLMRoutingTrace(primary.name(), ollama.name(), safeModel(ollama),
                        true, "NOT_CONFIGURED：主供应商未配置"));
                return ollama.stream(messages, temperature);
            }
            java.util.concurrent.atomic.AtomicBoolean emitted = new java.util.concurrent.atomic.AtomicBoolean(false);
            return primary.stream(messages, temperature)
                    .doOnNext(token -> emitted.set(true))
                    .doOnComplete(() -> setTrace(primary, primary, false, null))
                    .onErrorResume(e -> {
                        // X-06-4 演练结论：已输出部分 token 后若再回落，用户会看到两段拼接答案。
                        // 因此仅“尚未输出任何 token”时回落；已输出则如实报错，由 SSE 错误帧收口。
                        if (!emitted.get() && shouldFallbackToOllama(primary, e)) {
                            try {
                                return ollama.stream(messages, temperature)
                                        .doOnComplete(() -> setTrace(primary, ollama, true, e));
                            } catch (RuntimeException fallbackFailure) {
                                log.warn("回落本机 Ollama 流式调用初始化失败: {}", fallbackFailure.getMessage());
                                setTrace(primary, ollama, true, e);
                                return Flux.error(fallbackFailure);
                            }
                        }
                        if (emitted.get()) {
                            log.warn("流式调用已输出部分内容，不再回落本机 Ollama：{}", e.getMessage());
                        }
                        setTrace(primary, primary, false, null);
                        return Flux.error(e);
                    });
        });
    }

    @Override
    public LLMRoutingTrace consumeRoutingTrace() {
        LLMRoutingTrace trace = LAST_TRACE.get();
        LAST_TRACE.remove();
        return trace;
    }

    private void setTrace(LLMProvider primary, LLMProvider actual, boolean fallback, Throwable reason) {
        String reasonText = null;
        if (fallback && reason != null) {
            if (reason instanceof LLMUnavailableException ex) {
                reasonText = ex.kind() + "：" + ex.getMessage();
            } else {
                reasonText = reason.getMessage() != null ? reason.getMessage() : reason.getClass().getSimpleName();
            }
            if (reasonText.length() > 200) {
                reasonText = reasonText.substring(0, 200);
            }
        }
        LAST_TRACE.set(new LLMRoutingTrace(primary.name(), actual.name(), safeModel(actual),
                fallback, reasonText));
    }

    private String safeModel(LLMProvider provider) {
        try {
            return provider == null ? null : provider.model();
        } catch (Exception e) {
            log.debug("读取 LLM 模型名失败，按未知处理: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 供管理端热切换：持久化 ai.provider 到 system_configs（不存在则新建）
     */
    public void switchTo(String provider) {
        if (provider == null || provider.isBlank()) return;
        String existing = systemConfigService.getConfigValue(CFG_PROVIDER);
        if (existing == null) {
            com.aicourse.governance.model.SystemConfig cfg = new com.aicourse.governance.model.SystemConfig();
            cfg.setConfigKey(CFG_PROVIDER);
            cfg.setConfigValue(provider.trim().toLowerCase());
            cfg.setConfigGroup("ai");
            cfg.setConfigType("STRING");
            cfg.setDescription("当前启用的 LLM 供应商（运行时热切换）");
            cfg.setIsPublic(false);
            cfg.setSortOrder(0);
            systemConfigService.save(cfg);
        } else {
            systemConfigService.updateConfig(CFG_PROVIDER, provider.trim().toLowerCase());
        }
    }

    /**
     * 供管理端连通性测试：用当前供应商做一次最小补全
     */
    public boolean testConnection() {
        if (!isConfigured()) return false;
        try {
            String r = resolve().complete(
                    List.of(Map.of("role", "user", "content", "ping")), 0.0);
            return r != null && !r.isBlank();
        } catch (Exception e) {
            log.warn("LLM 连通性测试失败: {}", e.getMessage());
            return false;
        }
    }
}
