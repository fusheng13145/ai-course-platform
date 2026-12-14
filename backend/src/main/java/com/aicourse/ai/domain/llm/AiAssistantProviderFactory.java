package com.aicourse.ai.domain.llm;

import com.aicourse.ai.infrastructure.llm.*;
import com.aicourse.ai.model.AiAssistant;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.ai.domain.AiAssistantSecretCodec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * 按助手配置构造单次请求使用的 LLM 供应商。
 *
 * <p>安全边界：自定义 Base URL 只允许官方域名（Ollama 只允许本机回环），
 * 防止把服务端变成任意地址的出站代理；API Key 只从密文解出，不写日志、不回前端。</p>
 */
@Component
public class AiAssistantProviderFactory {

    private static final Set<String> DEEPSEEK_HOSTS = Set.of("api.deepseek.com");
    private static final Set<String> OPENAI_HOSTS = Set.of("api.openai.com");
    private static final Set<String> QWEN_HOSTS = Set.of("dashscope.aliyuncs.com");
    /**
     * 本机回环地址白名单。
     *
     * <p>{@code URI#getHost()} 对 IPv6 字面量返回带方括号的 {@code [::1]}（Java 语义），
     * 只登记 {@code ::1} 会让 {@code http://[::1]:11434} 被误判为非法——而错误文案里恰恰承诺了它可用。
     * 两种写法都登记，避免同一地址出现「说可以、实际拒绝」的分叉。</p>
     */
    private static final Set<String> OLLAMA_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]");

    private final AiAssistantSecretCodec secretCodec;

    @Value("${ai.deepseek.api-key:}") private String deepseekKey;
    @Value("${ai.deepseek.base-url:https://api.deepseek.com/v1}") private String deepseekBase;
    @Value("${ai.deepseek.model:deepseek-chat}") private String deepseekModel;
    @Value("${ai.openai.api-key:}") private String openaiKey;
    @Value("${ai.openai.base-url:https://api.openai.com/v1}") private String openaiBase;
    @Value("${ai.openai.model:gpt-4o-mini}") private String openaiModel;
    @Value("${ai.qwen.api-key:}") private String qwenKey;
    @Value("${ai.qwen.base-url:https://dashscope.aliyuncs.com/compatible-mode/v1}") private String qwenBase;
    @Value("${ai.qwen.model:qwen-plus}") private String qwenModel;
    @Value("${ai.ollama.base-url:http://localhost:11434}") private String ollamaBase;
    @Value("${ai.ollama.model:qwen2.5:7b-instruct}") private String ollamaModel;
    @Value("${ai.connect-timeout:5}") private int connectTimeout;
    @Value("${ai.read-timeout:60}") private int readTimeout;
    @Value("${ai.max-retries:2}") private int maxRetries;

    public AiAssistantProviderFactory(AiAssistantSecretCodec secretCodec) {
        this.secretCodec = secretCodec;
    }

    /**
     * @return null 表示继承全局路由供应商；否则为本次请求专用供应商。
     */
    public LLMProvider create(AiAssistant assistant) {
        if (assistant == null) {
            return null;
        }
        String provider = assistant.getApiProvider() == null
                ? "inherit" : assistant.getApiProvider().trim().toLowerCase(Locale.ROOT);
        if ("inherit".equals(provider) || provider.isBlank()) {
            return null;
        }
        String base = resolveBase(assistant, provider);
        String model = firstNonBlank(assistant.getApiModel(), defaultModel(provider));
        String key = firstNonBlank(decryptKey(assistant), defaultKey(provider));
        Integer maxTokens = assistant.getMaxTokens();
        if ("ollama".equals(provider)) {
            return new OllamaProvider(base, model, "", connectTimeout, readTimeout, maxRetries, maxTokens);
        }
        return new OpenAiCompatibleProvider("assistant+" + assistant.getId(), key, base, model,
                connectTimeout, readTimeout, maxRetries, maxTokens) {
        };
    }

    /** 供管理端保存前校验：拒绝任意域名，避免 SSRF。 */
    public void validateBaseUrl(String provider, String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank() || "inherit".equals(provider)) {
            return;
        }
        URI uri;
        try {
            uri = URI.create(baseUrl.trim());
        } catch (Exception e) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "API Base URL 格式无效");
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ("ollama".equals(provider)) {
            if (!"http".equals(scheme) || !OLLAMA_HOSTS.contains(host)) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "Ollama 只允许 http://localhost / 127.0.0.1 / [::1]");
            }
            return;
        }
        Set<String> allowed = switch (provider) {
            case "deepseek" -> DEEPSEEK_HOSTS;
            case "openai" -> OPENAI_HOSTS;
            case "qwen" -> QWEN_HOSTS;
            default -> throw new BusinessException(ApiCode.BAD_REQUEST, "不支持的 API 供应商");
        };
        if (!"https".equals(scheme) || !allowed.contains(host)) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "API Base URL 只允许对应供应商的官方 HTTPS 域名");
        }
    }

    private String resolveBase(AiAssistant assistant, String provider) {
        if (assistant.getApiBaseUrl() != null && !assistant.getApiBaseUrl().isBlank()) {
            validateBaseUrl(provider, assistant.getApiBaseUrl());
            return assistant.getApiBaseUrl().trim().replaceAll("/+$", "");
        }
        return switch (provider) {
            case "deepseek" -> deepseekBase;
            case "openai" -> openaiBase;
            case "qwen" -> qwenBase;
            case "ollama" -> ollamaBase;
            default -> throw new BusinessException(ApiCode.BAD_REQUEST, "不支持的 API 供应商");
        };
    }

    private String defaultModel(String provider) {
        return switch (provider) {
            case "deepseek" -> deepseekModel;
            case "openai" -> openaiModel;
            case "qwen" -> qwenModel;
            case "ollama" -> ollamaModel;
            default -> "";
        };
    }

    private String defaultKey(String provider) {
        return switch (provider) {
            case "deepseek" -> deepseekKey;
            case "openai" -> openaiKey;
            case "qwen" -> qwenKey;
            default -> "";
        };
    }

    private String decryptKey(AiAssistant assistant) {
        try {
            return secretCodec.decrypt(assistant.getApiKeyCipher());
        } catch (Exception e) {
            throw new BusinessException(ApiCode.SERVICE_UNAVAILABLE, "助手 API Key 解密失败");
        }
    }

    private static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first.trim() : (second == null ? "" : second.trim());
    }
}
