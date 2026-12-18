package com.aicourse.ai.domain;

import com.aicourse.shared.web.exception.LLMUnavailableException;
import com.aicourse.ai.model.AiCallContext;
import com.aicourse.ai.infrastructure.llm.LLMProvider;
import com.aicourse.ai.domain.AiCallLogService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AiCoreComponent 的失败语义单元测试（DR-74-B）。
 *
 * <p>钉的是一条契约：<b>调用失败必须是异常，不是一句被当成正经回答发出去的中文文案</b>。
 * 改动前 {@code callLlm} 在拿到 null 时 {@code return SERVICE_ERROR_MSG}，控制器再
 * {@code ApiResponse.success(...)} 包起来——实测（手册 DR-74）问答与批改因此对外是
 * HTTP 200 / code 200 / message=success，出题则把这句话当成模型 JSON 去解析报 400。</p>
 */
@ExtendWith(MockitoExtension.class)
class AiCoreComponentTest {

    @Mock
    private LLMProvider llmProvider;
    @Mock
    private PromptGuard promptGuard;
    @Mock
    private AiCallLogService aiCallLogService;

    private SimpleMeterRegistry meterRegistry;
    private AiCoreComponent core;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        core = new AiCoreComponent(llmProvider, promptGuard, meterRegistry, aiCallLogService);
    }

    private static List<Map<String, String>> messages() {
        return List.of(Map.of("role", "user", "content", "进程和线程的区别？"));
    }

    @Test
    void callLlm_whenKeyMissing_throwsNotConfiguredInsteadOfReturningHintText() {
        // 未配置是"部署形态问题"，但对调用方而言同样不可用：必须让请求失败，而不是发一句提示当回答
        when(llmProvider.isConfigured()).thenReturn(false);

        LLMUnavailableException ex = assertThrows(LLMUnavailableException.class,
                () -> core.callLlm(messages(), 0.7, null, "chat"));

        assertEquals(LLMUnavailableException.Kind.NOT_CONFIGURED, ex.kind());
        assertEquals(503, ex.getCode());
        verify(llmProvider, never()).complete(any(), any());
    }

    @Test
    void callLlm_whenProviderReturnsNull_throwsEmptyResponseAndCountsFailure() {
        when(llmProvider.isConfigured()).thenReturn(true);
        when(llmProvider.complete(any(), anyDouble())).thenReturn(null);

        LLMUnavailableException ex = assertThrows(LLMUnavailableException.class,
                () -> core.callLlm(messages(), 0.7, null, "chat"));

        assertEquals(LLMUnavailableException.Kind.EMPTY_RESPONSE, ex.kind());
        assertEquals(1.0, meterRegistry.get("aicourse_ai_calls_failed_total")
                .tag("type", "chat").counter().count());
    }

    @Test
    void callLlm_whenProviderThrowsCredentialFailure_keepsKindAndCountsFailure() {
        // 401 这类"凭据被拒"必须一路保留类别，不能被重写成无差别的"暂时不可用"
        when(llmProvider.isConfigured()).thenReturn(true);
        when(llmProvider.complete(any(), anyDouble())).thenThrow(new LLMUnavailableException(
                LLMUnavailableException.Kind.CREDENTIAL_REJECTED, "大模型凭据被拒：上游返回 401"));

        LLMUnavailableException ex = assertThrows(LLMUnavailableException.class,
                () -> core.callLlm(messages(), 0.7, null, "chat"));

        assertEquals(LLMUnavailableException.Kind.CREDENTIAL_REJECTED, ex.kind());
        assertEquals(1.0, meterRegistry.get("aicourse_ai_calls_failed_total")
                .tag("type", "chat").counter().count());
    }

    @Test
    void callLlm_whenProviderSucceeds_returnsSanitizedText() {
        when(llmProvider.isConfigured()).thenReturn(true);
        when(llmProvider.complete(any(), anyDouble())).thenReturn("原始回答");
        when(promptGuard.sanitizeOutput("原始回答")).thenReturn("清洗后回答");

        assertEquals("清洗后回答", core.callLlm(messages(), 0.7, null, "chat"));
        assertEquals(1.0, meterRegistry.get("aicourse_ai_calls_total").tag("type", "chat").counter().count());
        assertEquals(0.0, meterRegistry.find("aicourse_ai_calls_failed_total").counter() == null
                ? 0.0 : meterRegistry.get("aicourse_ai_calls_failed_total").counter().count());
    }

    @Test
    void completeAndSanitize_whenOutputBlank_throwsInsteadOfHandingNullToUpperFacade() {
        // 上层门面的 `raw != null ? raw : SERVICE_ERROR_MSG` 正是伪装成功的落点：
        // 这里把 null 也收成异常，门面就不再需要在"成功"分支里兜文案。
        when(llmProvider.complete(any(), anyDouble())).thenReturn(null);

        assertThrows(LLMUnavailableException.class,
                () -> core.completeAndSanitize(messages(), 0.7, "chat"));
    }

    // ==================== 结构化输出校验与重试（X-06） ====================

private static final String SCHEMA =
            "{\"type\":\"object\",\"required\":[\"score\"],\"properties\":{\"score\":{\"type\":\"integer\"}}}";

    @Test
    @DisplayName("结构化输出非法 JSON：重试一次后按合法 JSON 返回并去掉代码围栏")
    void callLlm_structuredInvalidThenValid_retriesAndReturnsNormalizedJson() {
        when(llmProvider.isConfigured()).thenReturn(true);
        when(llmProvider.completeJson(any(), anyDouble(), anyString()))
                .thenReturn("模型说：好的", "```json\n{\"score\":8}\n```");
        when(promptGuard.sanitizeOutput("{\"score\":8}")).thenReturn("{\"score\":8}");

        String out = AiCallContext.run(7L, 4178L, "exam_gen",
                () -> core.callLlm(messages(), 0.2, SCHEMA, "exam_gen"));

        assertEquals("{\"score\":8}", out);
        verify(llmProvider, times(2)).completeJson(any(), anyDouble(), anyString());
        verify(aiCallLogService).record(any(), any(), eq("exam_gen"), any(), any(), anyLong(),
                any(), anyLong(), eq(true), isNull(), any(), eq(false), isNull(),
                isNull(), isNull(), isNull(), eq("exam_gen"), eq("unregistered"));
    }

    @Test
    @DisplayName("结构化输出始终不合法：有界重试后按 EMPTY_RESPONSE/503 失败，不把坏 JSON 交给上层")
    void callLlm_structuredInvalidExhaustedRetries_throwsEmptyResponse() {
        when(llmProvider.isConfigured()).thenReturn(true);
        when(llmProvider.completeJson(any(), anyDouble(), anyString()))
                .thenReturn("不是 JSON", "仍不是 JSON");

        LLMUnavailableException ex = assertThrows(LLMUnavailableException.class,
                () -> AiCallContext.run(7L, 4178L, "exam_gen",
                        () -> core.callLlm(messages(), 0.2, SCHEMA, "exam_gen")));

        assertEquals(LLMUnavailableException.Kind.EMPTY_RESPONSE, ex.kind());
        assertEquals(503, ex.getCode());
        verify(llmProvider, times(2)).completeJson(any(), anyDouble(), anyString());
        assertEquals(1.0, meterRegistry.get("aicourse_ai_calls_failed_total")
                .tag("type", "exam_gen").counter().count());
        verify(aiCallLogService).record(any(), any(), eq("exam_gen"), any(), any(), anyLong(),
                isNull(), anyLong(), eq(false), contains("结构化输出校验失败"), any(), eq(false), isNull(),
                isNull(), isNull(), isNull(), eq("exam_gen"), eq("unregistered"));
    }

@Test
    void callLlm_structuredSchemaMismatch_retriesWithViolationMessage() {
        when(llmProvider.isConfigured()).thenReturn(true);
        when(llmProvider.completeJson(any(), anyDouble(), anyString()))
                .thenReturn("{\"score\":\"high\"}", "{\"score\":7}");
        when(promptGuard.sanitizeOutput("{\"score\":7}")).thenReturn("{\"score\":7}");

        assertEquals("{\"score\":7}", core.callLlm(messages(), 0.2, SCHEMA, "exam_gen"));
        verify(llmProvider, times(2)).completeJson(any(), anyDouble(), anyString());
    }

    // ==================== 流式调用落库（2026-11-13 成本面收口修复） ====================

    private static AiCallContext.Snapshot qaStreamSnapshot() {
        return new AiCallContext.Snapshot(7L, 3L, "QA_STREAM", "trace-stream-1");
    }

    @Test
    @DisplayName("流式正常完成：按快照归属异步落 ai_call_logs，completion token 按累计增量估算")
    void stream_onCompleted_recordsCallLog() {
        when(llmProvider.stream(any(), anyDouble())).thenReturn(Flux.just("你", "好"));
        when(promptGuard.sanitizeOutput(anyString())).thenAnswer(inv -> inv.getArgument(0));

        core.stream(messages(), 0.7, qaStreamSnapshot()).blockLast();

        // 落库在异步线程执行，用 timeout 轮询等待；成功记录：原文累计用于 completion 估算、无错误信息
        verify(aiCallLogService, timeout(1000)).record(eq(7L), eq(3L), eq("QA_STREAM"),
                any(), any(), anyLong(), eq("你好"), anyLong(), eq(true), isNull(), eq("trace-stream-1"),
                eq(false), isNull(), isNull(), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("流式异常：同样落失败记录（errorMsg 取异常消息），且异常照常透传给上层")
    void stream_onError_recordsFailedCallLog() {
        when(llmProvider.stream(any(), anyDouble()))
                .thenReturn(Flux.error(new RuntimeException("上游网关 5xx")));

        assertThrows(RuntimeException.class,
                () -> core.stream(messages(), 0.7, qaStreamSnapshot()).blockLast());

        verify(aiCallLogService, timeout(1000)).record(eq(7L), eq(3L), eq("QA_STREAM"),
                any(), any(), anyLong(), isNull(), anyLong(), eq(false), eq("上游网关 5xx"),
                eq("trace-stream-1"), eq(false), isNull(), isNull(), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("客户端中断（取消订阅，如断线重连）：按失败记录，错误信息带终止信号")
    void stream_onCancel_recordsFailedCallLog() {
        when(llmProvider.stream(any(), anyDouble())).thenReturn(Flux.just("a", "b", "c"));
        when(promptGuard.sanitizeOutput(anyString())).thenAnswer(inv -> inv.getArgument(0));

        core.stream(messages(), 0.7, qaStreamSnapshot()).take(1).blockLast();

        verify(aiCallLogService, timeout(1000)).record(eq(7L), eq(3L), eq("QA_STREAM"),
                any(), any(), anyLong(), isNull(), anyLong(), eq(false), contains("cancel"),
                eq("trace-stream-1"), eq(false), isNull(), isNull(), isNull(), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("无归属快照：流式调用静默跳过落库（宁可少记，不记错归属）")
    void stream_withoutSnapshot_skipsCallLog() {
        when(llmProvider.stream(any(), anyDouble())).thenReturn(Flux.just("a"));
        when(promptGuard.sanitizeOutput(anyString())).thenAnswer(inv -> inv.getArgument(0));

        core.stream(messages(), 0.7).blockLast();

        // 快照缺失时终止回调直接短路，异步落库根本不会发生
        verify(aiCallLogService, never()).record(any(), any(), any(), any(), any(),
                anyLong(), any(), anyLong(), anyBoolean(), any(), any(), anyBoolean(), any(),
                any(), any(), any(), any(), any());
    }
}
