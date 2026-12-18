package com.aicourse.ai.domain.llm;

import com.aicourse.ai.infrastructure.llm.*;
import com.aicourse.governance.domain.SystemConfigService;
import com.aicourse.shared.web.exception.LLMUnavailableException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * X-06-4 可复跑降级演练（主供应商 401/402/429/超时/空响应/未配置/流式部分输出/恢复）。
 *
 * <p>运行命令：{@code mvn -q -Dtest=LLMDegradationDrillTest -Djacoco.skip=true test}
 * 记录见 {@code docs/operations/active/x06-degradation-drill-20261218.md}。</p>
 */
class LLMDegradationDrillTest {

    private static final List<Map<String, String>> ASK = List.of(Map.of("role", "user", "content", "ping"));

    private final SystemConfigService systemConfigService = mock(SystemConfigService.class);

    private RoutingLLMProvider provider(DeepSeekProvider ds, OllamaProvider ol) {
        lenient().when(ds.name()).thenReturn("deepseek");
        lenient().when(ol.name()).thenReturn("ollama");
        lenient().when(ol.model()).thenReturn("qwen2.5:7b-instruct");
        lenient().when(systemConfigService.getConfigValue("ai.provider")).thenReturn("deepseek");
        return new RoutingLLMProvider(ds, mock(OpenAiProvider.class), mock(QwenProvider.class),
                ol, systemConfigService, "deepseek");
    }

    private void assertQuotaFallback(LLMUnavailableException.Kind kind, String code, String expectProviderModel) {
        DeepSeekProvider ds = mock(DeepSeekProvider.class);
        OllamaProvider ol = mock(OllamaProvider.class);
        when(ds.complete(any(), any())).thenThrow(new LLMUnavailableException(kind, code));
        when(ol.isConfigured()).thenReturn(true);
        when(ol.complete(any(), any())).thenReturn("本机可用回答");

        RoutingLLMProvider p = provider(ds, ol);
        assertEquals("本机可用回答", p.complete(ASK, 0.0));
        LLMRoutingTrace trace = p.consumeRoutingTrace();
        assertTrue(trace.fallbackUsed());
        assertEquals("ollama", trace.actualProvider());
        assertEquals(expectProviderModel, trace.actualModel());
        assertTrue(trace.fallbackReason().contains(kind.name()));
    }

    @Test
    @DisplayName("演练1：主供应商 401（CREDENTIAL_REJECTED）→ 自动回落本机 Ollama 并记录归因")
    void drill_401_credentialRejected_fallsBack() {
        assertQuotaFallback(LLMUnavailableException.Kind.CREDENTIAL_REJECTED, "401 Unauthorized",
                "qwen2.5:7b-instruct");
    }

    @Test
    @DisplayName("演练2：主供应商 402（QUOTA_OR_THROTTLED）→ 自动回落本机 Ollama")
    void drill_402_quota_fallsBack() {
        assertQuotaFallback(LLMUnavailableException.Kind.QUOTA_OR_THROTTLED, "402 Payment Required",
                "qwen2.5:7b-instruct");
    }

    @Test
    @DisplayName("演练3：主供应商 429（QUOTA_OR_THROTTLED）→ 自动回落本机 Ollama")
    void drill_429_throttled_fallsBack() {
        assertQuotaFallback(LLMUnavailableException.Kind.QUOTA_OR_THROTTLED, "429 Too Many Requests",
                "qwen2.5:7b-instruct");
    }

    @Test
    @DisplayName("演练4：主供应商超时/不可达 → 不回落，500/503 语义由异常携带且不空白")
    void drill_timeout_doesNotFallback() {
        DeepSeekProvider ds = mock(DeepSeekProvider.class);
        OllamaProvider ol = mock(OllamaProvider.class);
        when(ds.complete(any(), any())).thenThrow(new LLMUnavailableException(
                LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE, "Read timed out"));
        when(ol.isConfigured()).thenReturn(true);

        RoutingLLMProvider p = provider(ds, ol);
        LLMUnavailableException ex = assertThrows(LLMUnavailableException.class,
                () -> p.complete(ASK, 0.0));
        assertEquals(LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE, ex.kind());
        assertEquals(503, ex.getCode());
        assertNotNull(ex.getMessage());
        verify(ol, never()).complete(any(), any());
        LLMRoutingTrace trace = p.consumeRoutingTrace();
        assertFalse(trace.fallbackUsed());
        assertEquals("deepseek", trace.actualProvider());
    }

    @Test
    @DisplayName("演练5：主供应商空响应 → 不回落，抛 EMPTY_RESPONSE/503")
    void drill_emptyResponse_doesNotFallback() {
        DeepSeekProvider ds = mock(DeepSeekProvider.class);
        OllamaProvider ol = mock(OllamaProvider.class);
        when(ds.complete(any(), any())).thenThrow(new LLMUnavailableException(
                LLMUnavailableException.Kind.EMPTY_RESPONSE, "空响应"));
        when(ol.isConfigured()).thenReturn(true);

        RoutingLLMProvider p = provider(ds, ol);
        LLMUnavailableException ex = assertThrows(LLMUnavailableException.class,
                () -> p.complete(ASK, 0.0));
        assertEquals(LLMUnavailableException.Kind.EMPTY_RESPONSE, ex.kind());
        verify(ol, never()).complete(any(), any());
    }

    @Test
    @DisplayName("演练6：主供应商未配置 → 流式直接走本机 Ollama，不产生空流")
    void drill_notConfigured_streamsViaOllama() {
        DeepSeekProvider ds = mock(DeepSeekProvider.class);
        OllamaProvider ol = mock(OllamaProvider.class);
        when(ds.isConfigured()).thenReturn(false);
        when(ol.isConfigured()).thenReturn(true);
        when(ol.stream(any(), any())).thenReturn(Flux.just("本机流式回答"));

        RoutingLLMProvider p = provider(ds, ol);
        assertEquals("本机流式回答", p.stream(ASK, 0.0).blockLast());
        verify(ds, never()).stream(any(), any());
        LLMRoutingTrace trace = p.consumeRoutingTrace();
        assertTrue(trace.fallbackUsed());
        assertEquals("ollama", trace.actualProvider());
        assertTrue(trace.fallbackReason().contains("NOT_CONFIGURED"));
    }

    @Test
    @DisplayName("演练7：流式已输出部分 token 后上游报错 → 不回落拼接第二段答案，保留错误传播")
    void drill_streamPartialThenError_doesNotFallback() {
        DeepSeekProvider ds = mock(DeepSeekProvider.class);
        OllamaProvider ol = mock(OllamaProvider.class);
        when(ds.isConfigured()).thenReturn(true);
        when(ds.stream(any(), any())).thenReturn(Flux.concat(
                Flux.just("前半段"),
                Flux.error(new LLMUnavailableException(
                        LLMUnavailableException.Kind.QUOTA_OR_THROTTLED, "402 中途限额"))));
        when(ol.isConfigured()).thenReturn(true);

        RoutingLLMProvider p = provider(ds, ol);
        assertThrows(LLMUnavailableException.class, () -> p.stream(ASK, 0.0).blockLast());
        verify(ol, never()).stream(any(), any());
        LLMRoutingTrace trace = p.consumeRoutingTrace();
        assertFalse(trace.fallbackUsed());
        assertEquals("deepseek", trace.actualProvider());
    }

    @Test
    @DisplayName("演练8：故障恢复后主供应商重新成功，调用日志归因回到主供应商")
    void drill_recovery_afterFailure_primarySucceeds() {
        DeepSeekProvider ds = mock(DeepSeekProvider.class);
        OllamaProvider ol = mock(OllamaProvider.class);
        when(ds.complete(any(), any()))
                .thenThrow(new LLMUnavailableException(
                        LLMUnavailableException.Kind.QUOTA_OR_THROTTLED, "402 欠费"))
                .thenReturn("恢复后的云端回答");
        when(ds.model()).thenReturn("deepseek-chat");
        when(ol.isConfigured()).thenReturn(true);
        when(ol.complete(any(), any())).thenReturn("本机回答");

        RoutingLLMProvider p = provider(ds, ol);
        assertEquals("本机回答", p.complete(ASK, 0.0));
        assertTrue(p.consumeRoutingTrace().fallbackUsed());

        assertEquals("恢复后的云端回答", p.complete(ASK, 0.0));
        LLMRoutingTrace recovered = p.consumeRoutingTrace();
        assertFalse(recovered.fallbackUsed());
        assertEquals("deepseek", recovered.actualProvider());
    }
}