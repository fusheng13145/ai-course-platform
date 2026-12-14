package com.aicourse.shared.web.health;

import com.aicourse.shared.web.ContractPaths;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Python 微服务（知识图谱 / RAG / 微调）健康指示器。
 *
 * <p>仅对 {@code *.enabled=true} 的服务执行轻量级 GET 健康检查，超时 2 秒；
 * 未启用或不可达的服务标记为 UNKNOWN/DOWN。用于 readiness 探针聚合与运维告警。</p>
 */
@Component
@Slf4j
public class PythonServicesHealthIndicator implements HealthIndicator {

    private final RestClient restClient;
    private final long retryDelayMs;
    private final boolean kgEnabled;
    private final String kgBaseUrl;
    private final String kgHealthPath;
    private final boolean ragEnabled;
    private final String ragBaseUrl;
    private final String ragHealthPath;
    private final boolean ftEnabled;
    private final String ftBaseUrl;
    private final String ftHealthPath;
    private final boolean deepgraphEnabled;
    private final String deepgraphBaseUrl;
    private final String deepgraphHealthPath;
    private final String expectedNamespace;
    private final ObjectMapper objectMapper;

    public PythonServicesHealthIndicator(
            @Value("${knowledge-graph.enabled:true}") boolean kgEnabled,
            @Value("${knowledge-graph.base-url:" + ContractPaths.KG_DEFAULT_BASE_URL + "}") String kgBaseUrl,
            @Value("${knowledge-graph.health-path:/api/v1/graph/health}") String kgHealthPath,
            @Value("${rag.enabled:true}") boolean ragEnabled,
            @Value("${rag.base-url:" + ContractPaths.RAG_DEFAULT_BASE_URL + "}") String ragBaseUrl,
            @Value("${rag.health-path:/api/v1/rag/health}") String ragHealthPath,
            @Value("${fine-tune.enabled:false}") boolean ftEnabled,
            @Value("${fine-tune.base-url:" + ContractPaths.FT_DEFAULT_BASE_URL + "}") String ftBaseUrl,
            @Value("${fine-tune.health-path:" + ContractPaths.FT_HEALTH + "}") String ftHealthPath,
            @Value("${deepgraph-rag.enabled:false}") boolean deepgraphEnabled,
            @Value("${deepgraph-rag.base-url:" + ContractPaths.DEEPGRAPH_DEFAULT_BASE_URL + "}") String deepgraphBaseUrl,
            @Value("${deepgraph-rag.health-path:" + ContractPaths.DEEPGRAPH_HEALTH + "}") String deepgraphHealthPath,
            @Value("${python.health.retry-delay-ms:2000}") long retryDelayMs,
            @Value("${app.namespace.project:aicourse-platform}") String expectedNamespace,
            ObjectMapper objectMapper) {
        this.kgEnabled = kgEnabled;
        this.kgBaseUrl = kgBaseUrl;
        this.kgHealthPath = kgHealthPath;
        this.ragEnabled = ragEnabled;
        this.ragBaseUrl = ragBaseUrl;
        this.ragHealthPath = ragHealthPath;
        this.ftEnabled = ftEnabled;
        this.ftBaseUrl = ftBaseUrl;
        this.ftHealthPath = ftHealthPath;
        this.deepgraphEnabled = deepgraphEnabled;
        this.deepgraphBaseUrl = deepgraphBaseUrl;
        this.deepgraphHealthPath = deepgraphHealthPath;
        this.retryDelayMs = Math.max(0, retryDelayMs);
        this.expectedNamespace = expectedNamespace == null ? "" : expectedNamespace.trim();
        this.objectMapper = objectMapper;

        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(2));
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    @Override
    public Health health() {
        Map<String, Object> details = new LinkedHashMap<>();
        boolean allUp = true;
        boolean anyChecked = false;

        HealthStatus kg = checkService("knowledge-graph", kgEnabled, kgBaseUrl, kgHealthPath);
        details.put("knowledge-graph", kg.detail());
        anyChecked |= kg.checked();
        allUp &= !kg.checked() || kg.up();

        HealthStatus rag = checkService("rag", ragEnabled, ragBaseUrl, ragHealthPath);
        details.put("rag", rag.detail());
        anyChecked |= rag.checked();
        allUp &= !rag.checked() || rag.up();

        HealthStatus ft = checkService("fine-tune", ftEnabled, ftBaseUrl, ftHealthPath);
        details.put("fine-tune", ft.detail());
        anyChecked |= ft.checked();
        allUp &= !ft.checked() || ft.up();

        HealthStatus deepgraph = checkService("deepgraph-rag", deepgraphEnabled, deepgraphBaseUrl, deepgraphHealthPath);
        details.put("deepgraph-rag", deepgraph.detail());
        anyChecked |= deepgraph.checked();
        allUp &= !deepgraph.checked() || deepgraph.up();

        // 全部未启用时视为 UP（无 Python 服务依赖），任一已启用服务 DOWN 才判 DOWN
        Health.Builder builder = (!anyChecked || allUp) ? Health.up() : Health.down();
        details.forEach(builder::withDetail);
        return builder.build();
    }

    private HealthStatus checkService(String name, boolean enabled, String baseUrl, String healthPath) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("enabled", enabled);
        detail.put("baseUrl", baseUrl);
        if (!enabled) {
            detail.put("status", "DISABLED");
            // 未启用的服务不参与健康判定：既不算"已检查"也不算"故障"，
            // 避免所有 Python 服务都关闭时整体健康状态被误判为 DOWN。
            return new HealthStatus(true, false, false, detail);
        }
        Exception lastError = null;
        // 冷启动时引擎可能还在 import torch/faiss，端口未就绪表现为连接被拒/超时。
        // 对这类「尚未就绪」快速重试一次；4xx/5xx 是真实故障，不重试也不掩盖。
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String body = restClient.get()
                        .uri(baseUrl + healthPath)
                        .retrieve()
                        .body(String.class);
                JsonNode node = parseHealth(body);
                String actualNamespace = node == null ? "" : node.path("namespace").asText("");
                detail.put("namespace", actualNamespace.isBlank() ? "legacy/unset" : actualNamespace);
                // 认主：引擎自报的项目标识与后端期望不一致 = 这是隔壁项目的引擎，不能复用。
                if (!actualNamespace.isBlank() && !expectedNamespace.isBlank()
                        && !actualNamespace.equals(expectedNamespace)) {
                    log.warn("{} 命名空间不匹配：期望 {}，实际 {}（疑似接管到其他项目引擎）",
                            name, expectedNamespace, actualNamespace);
                    detail.put("status", "NAMESPACE_MISMATCH");
                    return new HealthStatus(false, true, true, detail);
                }
                detail.put("status", "UP");
                return new HealthStatus(true, true, true, detail);
            } catch (Exception e) {
                lastError = e;
                log.debug("{} 健康检查第 {} 次失败: {}", name, attempt + 1, e.getMessage());
                if (attempt == 0 && isRetryable(e)) {
                    sleepQuietly();
                    continue;
                }
                break;
            }
        }
        log.warn("{} 健康检查失败: {}", name, lastError == null ? "unknown" : lastError.getMessage());
        detail.put("status", "DOWN");
        detail.put("error", lastError == null ? "Unknown" : lastError.getClass().getSimpleName());
        return new HealthStatus(false, true, true, detail);
    }

    /** 解析健康响应；空 body / 非对象 JSON 返回 null，按 legacy 处理而不是伪造 namespace。 */
    private JsonNode parseHealth(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            return node != null && node.isObject() ? node : null;
        } catch (Exception e) {
            log.debug("健康响应不是合法 JSON，按 legacy 处理: {}", e.getMessage());
            return null;
        }
    }

    /** 仅连接失败/读超时可重试；HTTP 4xx/5xx 是服务已应答的真实故障。 */
    private boolean isRetryable(Exception e) {
        if (!(e instanceof ResourceAccessException)) {
            return false;
        }
        Throwable cause = e.getCause();
        return cause instanceof ConnectException || cause instanceof SocketTimeoutException;
    }

    private void sleepQuietly() {
        if (retryDelayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(retryDelayMs);
        } catch (InterruptedException ie) {
            log.debug("健康检查重试等待被中断: {}", ie.getMessage());
            Thread.currentThread().interrupt();
        }
    }

    private record HealthStatus(boolean up, boolean checked, boolean enabled, Map<String, Object> detail) {
    }
}
