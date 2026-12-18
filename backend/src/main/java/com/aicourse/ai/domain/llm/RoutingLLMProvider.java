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
    private final long cooldownNanos;

    /** 主供应商熔断截止时刻（nanoTime）；0 表示未熔断。窗口内直接回落本机，不再打云端。 */
    private volatile long primaryCooldownUntil = 0L;
    /** 熔断原因（最近一次不会自愈的失败），用于把回落原因写清楚。 */
    private volatile String primaryCooldownReason = null;

    /**
     * 兼容既有测试/手工装配的 6 参构造：熔断关闭，行为与旧版一致（每请求先试主供应商）。
     */
    public RoutingLLMProvider(DeepSeekProvider deepSeek,
                             OpenAiProvider openAi,
                             QwenProvider qwen,
                             OllamaProvider ollama,
                             SystemConfigService systemConfigService,
                             @Value("${ai.provider:deepseek}") String defaultProvider) {
        this(deepSeek, openAi, qwen, ollama, systemConfigService, defaultProvider, 0L);
    }

    /**
     * @param cooldownSeconds 主供应商熔断窗口（秒）；≤0 关闭熔断
     */
    @org.springframework.beans.factory.annotation.Autowired
    public RoutingLLMProvider(DeepSeekProvider deepSeek,
                             OpenAiProvider openAi,
                             QwenProvider qwen,
                             OllamaProvider ollama,
                             SystemConfigService systemConfigService,
                             @Value("${ai.provider:deepseek}") String defaultProvider,
                             @Value("${ai.fallback.cooldown-seconds:120}") long cooldownSeconds) {
        this.deepSeek = deepSeek;
        this.openAi = openAi;
        this.qwen = qwen;
        this.ollama = ollama;
        this.systemConfigService = systemConfigService;
        this.defaultProvider = defaultProvider;
        this.cooldownNanos = Math.max(0L, cooldownSeconds) * 1_000_000_000L;
    }

    /** 主供应商当前是否处于熔断窗口内（窗口内直接回落本机，不再白跑一次云端失败）。 */
    public boolean primaryCoolingDown() {
        return cooldownNanos > 0 && System.nanoTime() < primaryCooldownUntil;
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
        if (primary == deepSeek && enteringCooldownFallback()) {
            String out = ollama.complete(messages, temperature);
            setTrace(primary, ollama, true, cooldownThrowable());
            return out;
        }
        try {
            String out = primary.complete(messages, temperature);
            setTrace(primary, primary, false, null);
            clearCooldown();
            return out;
        } catch (LLMUnavailableException e) {
            if (shouldFallbackToOllama(primary, e)) {
                markUnhealable(primary, e);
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
        if (primary == deepSeek && enteringCooldownFallback()) {
            String out = ollama.completeJson(messages, temperature, jsonSchema);
            setTrace(primary, ollama, true, cooldownThrowable());
            return out;
        }
        try {
            String out = primary.completeJson(messages, temperature, jsonSchema);
            setTrace(primary, primary, false, null);
            clearCooldown();
            return out;
        } catch (LLMUnavailableException e) {
            if (shouldFallbackToOllama(primary, e)) {
                markUnhealable(primary, e);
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
            // 熔断窗口内（凭据被拒/未配置/额度耗尽）直接走本机，不再白付一次云端失败；
            // 窗口到期后自动恢复尝试主供应商。
            if (primary == deepSeek && enteringCooldownFallback()) {
                log.warn("主供应商处于熔断窗口，流式请求直接回落本机 Ollama：{}", primaryCooldownReason);
                LAST_TRACE.set(new LLMRoutingTrace(primary.name(), ollama.name(), safeModel(ollama),
                        true, cooldownReason()));
                return ollama.stream(messages, temperature);
            }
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
                    .doOnComplete(() -> {
                        setTrace(primary, primary, false, null);
                        clearCooldown();
                    })
                    .onErrorResume(e -> {
                        // X-06-4 演练结论：已输出部分 token 后若再回落，用户会看到两段拼接答案。
                        // 因此仅“尚未输出任何 token”时回落；已输出则如实报错，由 SSE 错误帧收口。
                        if (!emitted.get() && shouldFallbackToOllama(primary, e)) {
                            if (e instanceof LLMUnavailableException unavailable) {
                                markUnhealable(primary, unavailable);
                            }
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

    /** 命中熔断窗口且本机可用：直接回落，不再打一次注定失败的云端请求。 */
    private boolean enteringCooldownFallback() {
        return primaryCoolingDown() && ollama.isConfigured();
    }

    /** 熔断原因文本（供 trace / 日志使用）；外层 setTrace 已带 kind 前缀，这里不再重复 kind。 */
    private String cooldownReason() {
        String reason = primaryCooldownReason == null ? "主供应商暂不可用" : primaryCooldownReason;
        return "COOLDOWN：熔断窗口内跳过主供应商，最近一次失败为 " + reason;
    }

    /** 熔断原因包装成异常，复用 setTrace 的回落归因写入口径。 */
    private Throwable cooldownThrowable() {
        return new LLMUnavailableException(LLMUnavailableException.Kind.CREDENTIAL_REJECTED,
                cooldownReason());
    }

    /**
     * 记录“不会自愈”的失败并开启熔断窗口。
     *
     * <p>凭据被拒、未配置、额度耗尽这三类失败在窗口内重复重试只会增加失败率与延迟，
     * 并把看板的回落率一直顶在 100%；因此窗口内跳过主供应商、直接回落本机，
     * 窗口到期后自动恢复尝试（成功一次即清除）。</p>
     */
    private void markUnhealable(LLMProvider primary, LLMUnavailableException ex) {
        if (cooldownNanos <= 0 || primary != deepSeek) {
            return;
        }
        LLMUnavailableException.Kind kind = ex.kind();
        if (kind != LLMUnavailableException.Kind.CREDENTIAL_REJECTED
                && kind != LLMUnavailableException.Kind.NOT_CONFIGURED
                && kind != LLMUnavailableException.Kind.QUOTA_OR_THROTTLED) {
            return;
        }
        String message = ex.getMessage() == null ? "" : ex.getMessage();
        if (message.length() > 160) {
            message = message.substring(0, 160);
        }
        // 只存失败原文（外层 trace 已带 kind 前缀），避免日志里出现 "CREDENTIAL_REJECTED：…COOLDOWN：…CREDENTIAL_REJECTED：…" 的重复
        primaryCooldownReason = message;
        primaryCooldownUntil = System.nanoTime() + cooldownNanos;
        log.warn("主供应商 {} 失败（{}），{} 秒内熔断并直接回落本机", primary.name(), kind,
                cooldownNanos / 1_000_000_000L);
    }

    private void clearCooldown() {
        if (primaryCooldownUntil != 0L) {
            primaryCooldownUntil = 0L;
            primaryCooldownReason = null;
        }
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
        // 人工切换供应商后清空熔断：否则管理员刚切到可用供应商，仍会被上一次的窗口挡住。
        clearCooldown();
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
