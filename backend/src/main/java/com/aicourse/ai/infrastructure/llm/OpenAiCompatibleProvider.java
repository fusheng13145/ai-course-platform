package com.aicourse.ai.infrastructure.llm;
import com.aicourse.ai.domain.AiCoreComponent;
import com.aicourse.shared.web.exception.LLMUnavailableException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import lombok.extern.slf4j.Slf4j;

/**
 * 兼容 OpenAI Chat Completions 协议的 LLM 供应商基类
 * <p>
 * DeepSeek、OpenAI、通义千问(Qwen) 等均提供与 OpenAI 一致的 {@code /chat/completions} 接口，
 * 因此共用同一套请求/重试/超时/JSON-Mode 逻辑，仅 base-url、模型名、鉴权头不同。
 * 新增同类供应商时继承本类并传入对应参数即可。
 */
@Slf4j
public abstract class OpenAiCompatibleProvider implements LLMProvider {


    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String name;
    private final String apiKey;
    private final String model;
    private final RestClient restClient;
    private final WebClient streamWebClient;
    private final int maxRetries;
    private final Integer maxTokens;

    protected OpenAiCompatibleProvider(String name,
                                        String apiKey,
                                        String baseUrl,
                                        String model,
                                        int connectTimeoutSec,
                                        int readTimeoutSec,
                                        int maxRetries) {
        this(name, apiKey, baseUrl, model, connectTimeoutSec, readTimeoutSec, maxRetries, null);
    }

    protected OpenAiCompatibleProvider(String name,
                                        String apiKey,
                                        String baseUrl,
                                        String model,
                                        int connectTimeoutSec,
                                        int readTimeoutSec,
                                        int maxRetries,
                                        Integer maxTokens) {
        this.name = name;
        this.apiKey = apiKey;
        this.model = model == null || model.isBlank() ? defaultModel() : model;
        this.maxRetries = Math.max(0, maxRetries);
        this.maxTokens = maxTokens;

        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(connectTimeoutSec));
        // 读取超时：AI 生成可能较慢，默认给到 60s，避免长文本被中途掐断
        factory.setReadTimeout(Duration.ofSeconds(readTimeoutSec));

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .defaultHeader("Content-Type", "application/json")
                .requestFactory(factory)
                .build();

        // WebClient 用于 SSE 流式请求（长连接，不设 read timeout）
        this.streamWebClient = WebClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .defaultHeader("Content-Type", "application/json")
                .build();
    }

    /**
     * 子类可覆盖，提供在无配置模型名时的默认模型
     */
    protected String defaultModel() {
        return "gpt-4o-mini";
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String complete(List<Map<String, String>> messages, Double temperature) {
        return doComplete(messages, temperature, false, null);
    }

    @Override
    public String completeJson(List<Map<String, String>> messages, Double temperature, String jsonSchema) {
        return doComplete(messages, temperature, true, jsonSchema);
    }

    @Override
    public Flux<String> stream(List<Map<String, String>> messages, Double temperature) {
        if (!isConfigured()) {
            return Flux.empty();
        }

        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("model", model);
        body.put("messages", messages);
        body.put("temperature", temperature != null ? temperature : 0.7);
        body.put("stream", true);
        if (maxTokens != null) {
            body.put("max_tokens", maxTokens);
        }

        return streamWebClient.post()
                .uri("/chat/completions")
                .bodyValue(body)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .bodyToFlux(String.class)
                // 流式请求的 401 也必须在订阅期转成可诊断类别，否则 RoutingLLMProvider
                // 只看到裸 WebClientResponseException，云端凭据失效时不会回落本机 Ollama。
                .onErrorMap(this::mapStreamError)
                .filter(line -> line != null && line.startsWith("data: "))
                .map(line -> line.substring(6).trim())
                .filter(data -> !"[DONE]".equals(data))
                .map(this::extractStreamDelta)
                .filter(Objects::nonNull);
    }

    /**
     * 把流式 WebClient 的 HTTP 拒绝映射为可诊断的 {@link LLMUnavailableException}。
     * <p>同步链路早已做这件事；流式链路过去漏了，导致 401 只能以裸
     * {@code WebClientResponseException} 冒到上层：前端看不到原因，路由层也无法判断
     * 是否该回落本机 Ollama。</p>
     */
    private Throwable mapStreamError(Throwable error) {
        if (error instanceof WebClientResponseException e) {
            int status = e.getStatusCode().value();
            LLMUnavailableException.Kind kind = LLMUnavailableException.kindOfStatus(status);
            log.error("[{}] 流式上游拒绝请求（HTTP {}）：{}", name, status, e.getMessage());
            return new LLMUnavailableException(kind, describe(kind, status), e);
        }
        return error;
    }

    /**
     * 从 SSE 流式响应 JSON 行中提取 content delta
     * <p>
     * OpenAI 兼容协议的流式 chunk 格式：
     * {@code {"choices":[{"delta":{"content":"..."}}]}}
     */
    private String extractStreamDelta(String data) {
        try {
            JsonNode root = MAPPER.readTree(data);
            if (!root.has("choices")) return null;
            JsonNode choices = root.get("choices");
            if (choices == null || !choices.isArray() || choices.isEmpty()) return null;
            JsonNode delta = choices.get(0).get("delta");
            if (delta == null) return null;
            JsonNode content = delta.get("content");
            if (content == null || content.isNull()) return null;
            return content.asText();
        } catch (Exception e) {
            log.debug("[{}] 流式数据解析失败: {} | raw={}", name, e.getMessage(),
                    data.length() > 120 ? data.substring(0, 120) + "…" : data);
            return null;
        }
    }

    /**
     * 统一请求/重试出口。
     * <p><b>返回契约（DR-74-B）</b>：
     * <ul>
     *   <li>非空字符串 ⇒ 上游确实产出了内容；</li>
     *   <li>{@code null} ⇒ <b>仅</b>表示「未配置 API Key」，是部署形态而非故障；</li>
     *   <li>{@link LLMUnavailableException} ⇒ 调用失败，且类别可诊断（凭据被拒 / 额度限流 / 传输失败 / 空响应）。</li>
     * </ul>
     * 旧实现把 401、额度耗尽、网络不可达、返回体无 choices 统统 {@code return null}，
     * 上层只能一律换成"AI 服务暂时不可用"并按 HTTP 200 发出——四链路实测 0/4 能看出是 401（手册 DR-74）。
     * <p>4xx（凭据/权限类）不重试：它是确定性失败，重试只拉长响应时间并放大上游压力。</p>
     */
    private String doComplete(List<Map<String, String>> messages, Double temperature,
                              boolean jsonMode, String jsonSchema) {
        if (apiKey == null || apiKey.isBlank()) {
            // 「未配置」的唯一信号；上层 AiCoreComponent 会把它转成 503（NOT_CONFIGURED）
            return null;
        }
        // DR-82：Key 值必须全 ASCII。实测踩到运维把中文备注直接粘在键值后面
        // （`sk-xxx已移除泄露密钥；问答需由成员轮换后重新填入`），Authorization 头承载不了非 ASCII，
        // 只能在写头时抛 UnicodeEncodeError——旧代码把它吞掉，故障就表现为"AI 恒为抽取式"。
        // 这里在发出任何请求之前失败，并说清该改哪一处。
        for (int i = 0; i < apiKey.length(); i++) {
            if (apiKey.charAt(i) > 0x7F) {
                throw new LLMUnavailableException(LLMUnavailableException.Kind.CREDENTIAL_REJECTED,
                        String.format("大模型 [%s] 的 API Key 含非 ASCII 字符（自第 %d 位起），"
                                        + "无法写入 Authorization 请求头：疑似中文备注粘连进键值。"
                                        + "请把说明另起一行注释，值只保留 sk- 开头的 ASCII 串", name, i));
            }
        }
        if (jsonSchema != null && !jsonSchema.isBlank()) {
            messages = withJsonInstruction(messages, jsonSchema);
        }

        int attempt = 0;
        Exception last = null;
        while (attempt <= maxRetries) {
            try {
                var body = new java.util.LinkedHashMap<String, Object>();
                body.put("model", model);
                body.put("messages", messages);
                body.put("temperature", temperature != null ? temperature : 0.7);
                body.put("response_format", Map.of("type", jsonMode ? "json_object" : "text"));
                if (maxTokens != null) {
                    body.put("max_tokens", maxTokens);
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> resp = restClient.post()
                        .uri("/chat/completions")
                        .body(body)
                        .retrieve()
                        .body(Map.class);
                return extractContent(resp);
            } catch (LLMUnavailableException e) {
                // 已定类别（含空响应），原样上抛，别再被下面的兜底 catch 重写成无差别失败
                throw e;
            } catch (HttpClientErrorException e) {
                int status = e.getStatusCode().value();
                LLMUnavailableException.Kind kind = LLMUnavailableException.kindOfStatus(status);
                log.error("[{}] 上游拒绝请求（HTTP {}，不重试）：{}", name, status, e.getMessage());
                throw new LLMUnavailableException(kind, describe(kind, status), e);
            } catch (Exception e) {
                last = e;
                attempt++;
                log.warn("[{}] 请求失败，第{}次重试: {}", name, attempt, e.getMessage());
                if (attempt <= maxRetries) {
                    try {
                        Thread.sleep(500L * attempt);
                    } catch (InterruptedException ie) {
                        log.debug("[{}] 重试等待被中断，放弃剩余重试: {}", name, ie.getMessage());
                        Thread.currentThread().interrupt();
                        last = ie;
                        break;
                    }
                }
            }
        }
        log.error("[{}] 多次失败，已达最大重试次数", name, last);
        throw new LLMUnavailableException(LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE,
                String.format("大模型 [%s] 调用失败：重试 %d 次仍未成功（最近原因：%s）",
                        name, maxRetries, last == null ? "未知" : last.getMessage()), last);
    }

    /** 失败类别 → 面向运维/用户的可诊断文案（不含密钥，只给类别与状态）。 */
    private String describe(LLMUnavailableException.Kind kind, int status) {
        return switch (kind) {
            case CREDENTIAL_REJECTED -> String.format(
                    "大模型 [%s] 凭据被拒（HTTP %d）：API Key 无效、已失效或不属于该供应商，请联系管理员更换", name, status);
            case QUOTA_OR_THROTTLED -> String.format(
                    "大模型 [%s] 额度受限（HTTP %d）：账户余额不足或触发限流，请稍后重试", name, status);
            default -> String.format("大模型 [%s] 上游返回 HTTP %d", name, status);
        };
    }

    /**
     * 从 OpenAI 兼容响应体里取正文。取不到内容算一次<b>失败</b>（EMPTY_RESPONSE），不再返回 null——
     * 「200 但没内容」与「没配 Key」对用户的处置完全不同。
     */
    private String extractContent(Map<String, Object> resp) {
        if (resp == null || !resp.containsKey("choices")) {
            log.warn("[{}] 返回体不含 choices 字段", name);
            throw empty("大模型 [%s] 返回体异常：不含 choices 字段");
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> choices = (List<Map<String, Object>>) resp.get("choices");
        if (choices == null || choices.isEmpty()) {
            log.warn("[{}] choices 为空数组", name);
            throw empty("大模型 [%s] 未返回任何候选内容");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> msg = (Map<String, Object>) choices.get(0).get("message");
        String content = msg == null ? null : (String) msg.get("content");
        if (content == null || content.isBlank()) {
            log.warn("[{}] message.content 缺失或空白", name);
            throw empty("大模型 [%s] 返回了空正文");
        }
        return content;
    }

    private LLMUnavailableException empty(String template) {
        return new LLMUnavailableException(LLMUnavailableException.Kind.EMPTY_RESPONSE,
                String.format(template, name));
    }

    /**
     * 将 JSON Schema 说明注入为一条 system 提示，引导模型以 JSON 对象返回
     */
    private List<Map<String, String>> withJsonInstruction(List<Map<String, String>> messages, String jsonSchema) {
        boolean hasSystem = messages.stream().anyMatch(m -> "system".equals(m.get("role")));
        String instruction = "你必须且仅能返回一个合法的 JSON 对象，不要包含任何额外解释文字。"
                + "JSON 结构要求如下：\n" + jsonSchema;
        if (hasSystem) {
            // 追加到第一条 system 消息之后
            var out = new java.util.ArrayList<Map<String, String>>();
            boolean inserted = false;
            for (var m : messages) {
                out.add(m);
                if (!inserted && "system".equals(m.get("role"))) {
                    out.add(Map.of("role", "system", "content", instruction));
                    inserted = true;
                }
            }
            return out;
        }
        var out = new java.util.ArrayList<Map<String, String>>();
        out.add(Map.of("role", "system", "content", instruction));
        out.addAll(messages);
        return out;
    }
}
