package com.aicourse.ai.application;

import com.aicourse.ai.api.dto.AiSceneThresholdDTO;
import com.aicourse.ai.domain.AiModelPriceService;
import com.aicourse.ai.infrastructure.AiCallLogMapper;
import com.aicourse.ai.infrastructure.AiSceneThresholdMapper;
import com.aicourse.ai.model.AiModelPrice;
import com.aicourse.ai.model.AiSceneMetricRow;
import com.aicourse.ai.model.AiSceneModelRow;
import com.aicourse.ai.model.AiSceneThreshold;
import com.aicourse.ai.model.AiThresholdEvaluationVO;
import com.aicourse.shared.web.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiThresholdApplicationServiceTest {

    @Mock
    private AiSceneThresholdMapper thresholdMapper;
    @Mock
    private AiCallLogMapper callLogMapper;
    @Mock
    private AiModelPriceService priceService;
    @InjectMocks
    private AiThresholdApplicationService service;

    private AiSceneThreshold threshold(String scene) {
        AiSceneThreshold t = new AiSceneThreshold();
        t.setScene(scene);
        t.setEnabled(1);
        t.setMinSuccessRate(new BigDecimal("0.9000"));
        t.setMaxAvgDurationMs(20000);
        t.setMaxFallbackRate(new BigDecimal("0.3000"));
        t.setMaxDailyCost(new BigDecimal("10.0000"));
        return t;
    }

    private AiSceneMetricRow metric(String scene, long calls, long success, long fallback, long avg) {
        AiSceneMetricRow m = new AiSceneMetricRow();
        m.setScene(scene);
        m.setCalls(calls);
        m.setSuccessCalls(success);
        m.setFallbackCalls(fallback);
        m.setAvgDurationMs(avg);
        return m;
    }

    @Test
    @DisplayName("超过成功率/耗时/回落率阈值时标记 BREACH 并列出具体项")
    void evaluate_reportsBreaches() {
        when(thresholdMapper.selectList(any())).thenReturn(List.of(threshold("QA_ASK")));
        when(callLogMapper.selectSceneMetrics(any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(List.of(metric("QA_ASK", 10, 8, 4, 25000)));
        when(callLogMapper.selectSceneModelUsage(any(), any())).thenReturn(List.of());
        when(priceService.priceIndex()).thenReturn(Map.of());

        List<AiThresholdEvaluationVO> rows = service.evaluate(10);

        assertEquals(1, rows.size());
        AiThresholdEvaluationVO row = rows.get(0);
        assertTrue(row.isBreach());
        assertEquals("BREACH", row.getStatus());
        assertEquals(3, row.getBreaches().size());
        assertEquals(new BigDecimal("0.8000"), row.getSuccessRate());
        assertEquals(new BigDecimal("0.4000"), row.getFallbackRate());
        assertTrue(row.getBreaches().stream().anyMatch(b -> b.contains("成功率")));
        assertTrue(row.getBreaches().stream().anyMatch(b -> b.contains("平均耗时")));
        assertTrue(row.getBreaches().stream().anyMatch(b -> b.contains("回落率")));
    }

    @Test
    @DisplayName("院系口径：只走 *_ForCollege 查询，不触碰全校聚合")
    void evaluate_collegeScope_usesScopedQueries() {
        when(thresholdMapper.selectList(any())).thenReturn(List.of(threshold("QA_ASK")));
        when(callLogMapper.selectSceneMetricsForCollege(any(), any(), any()))
                .thenReturn(List.of(metric("QA_ASK", 2, 2, 0, 800)));
        when(callLogMapper.selectSceneModelUsageForCollege(any(), any(), any())).thenReturn(List.of());
        when(callLogMapper.selectSceneCancelledForCollege(any(), any(), any())).thenReturn(List.of());
        when(priceService.priceIndex()).thenReturn(Map.of());

        AiThresholdEvaluationVO row = service.evaluate(7, 12L).get(0);

        assertEquals("OK", row.getStatus());
        assertEquals(2, row.getCalls());
        verify(callLogMapper, org.mockito.Mockito.never()).selectSceneMetrics(any(), any());
        verify(callLogMapper, org.mockito.Mockito.never()).selectSceneModelUsage(any(), any());
        verify(callLogMapper, org.mockito.Mockito.never()).selectSceneCancelled(any(), any());
    }

    @Test
    @DisplayName("客户端取消单列报出：不参与成功率分母，cancelledCalls 如实返回")
    void evaluate_reportsCancelledSeparately() {
        when(thresholdMapper.selectList(any())).thenReturn(List.of(threshold("QA_STREAM")));
        // 成功率口径已按 trace 归并：这里的 calls 是“非纯取消”的请求数
        when(callLogMapper.selectSceneMetrics(any(), any()))
                .thenReturn(List.of(metric("QA_STREAM", 4, 4, 0, 1000)));
        when(callLogMapper.selectSceneModelUsage(any(), any())).thenReturn(List.of());
        when(callLogMapper.selectSceneCancelled(any(), any())).thenReturn(List.of(cancelled("QA_STREAM", 3)));
        when(priceService.priceIndex()).thenReturn(Map.of());

        AiThresholdEvaluationVO row = service.evaluate(1).get(0);

        assertEquals(3, row.getCancelledCalls());
        assertEquals(new BigDecimal("1.0000"), row.getSuccessRate());
        assertEquals("OK", row.getStatus());
    }

    private com.aicourse.ai.model.AiSceneCancelledRow cancelled(String scene, long n) {
        com.aicourse.ai.model.AiSceneCancelledRow row = new com.aicourse.ai.model.AiSceneCancelledRow();
        row.setScene(scene);
        row.setCancelledCalls(n);
        return row;
    }

    @Test
    @DisplayName("未配置模型单价：成本阈值不评估、不误判超阈值，并给出 costNote")
    void evaluate_unpricedModel_skipsCostThreshold() {
        AiSceneThreshold t = threshold("QA_ASK");
        t.setMinSuccessRate(new BigDecimal("0.5"));
        t.setMaxAvgDurationMs(100000);
        t.setMaxFallbackRate(new BigDecimal("0.9"));
        when(thresholdMapper.selectList(any())).thenReturn(List.of(t));
        when(callLogMapper.selectSceneMetrics(any(), any()))
                .thenReturn(List.of(metric("QA_ASK", 10, 10, 0, 100)));
        AiSceneModelRow usage = new AiSceneModelRow();
        usage.setScene("QA_ASK");
        usage.setModel("unknown-model");
        usage.setPromptTokens(1000L);
        usage.setCompletionTokens(1000L);
        when(callLogMapper.selectSceneModelUsage(any(), any())).thenReturn(List.of(usage));
        when(priceService.priceIndex()).thenReturn(Map.of());

        AiThresholdEvaluationVO row = service.evaluate(10).get(0);

        assertFalse(row.isBreach());
        assertEquals("OK", row.getStatus());
        assertNull(row.getDailyCost());
        assertTrue(row.getCostNote().contains("未配置单价"));
    }

    @Test
    @DisplayName("有单价时按 token×单价估算日均成本，超上限则 BREACH")
    void evaluate_costBreach() {
        AiSceneThreshold t = threshold("QA_ASK");
        t.setMinSuccessRate(new BigDecimal("0.5"));
        t.setMaxAvgDurationMs(100000);
        t.setMaxFallbackRate(new BigDecimal("0.9"));
        t.setMaxDailyCost(new BigDecimal("0.5000"));
        AiModelPrice price = new AiModelPrice();
        price.setModel("deepseek-chat");
        price.setInputPer1k(new BigDecimal("1.0000"));
        price.setOutputPer1k(new BigDecimal("1.0000"));
        when(thresholdMapper.selectList(any())).thenReturn(List.of(t));
        when(callLogMapper.selectSceneMetrics(any(), any()))
                .thenReturn(List.of(metric("QA_ASK", 10, 10, 0, 100)));
        AiSceneModelRow usage = new AiSceneModelRow();
        usage.setScene("QA_ASK");
        usage.setModel("deepseek-chat");
        usage.setPromptTokens(5000L);
        usage.setCompletionTokens(5000L);
        when(callLogMapper.selectSceneModelUsage(any(), any())).thenReturn(List.of(usage));
        when(priceService.priceIndex()).thenReturn(Map.of("deepseek-chat", price));

        AiThresholdEvaluationVO row = service.evaluate(10).get(0);

        // 10 元总成本 / 10 天 = 1.0 元/天 > 0.5 上限
        assertEquals(new BigDecimal("1.0000"), row.getDailyCost());
        assertTrue(row.isBreach());
        assertTrue(row.getBreaches().stream().anyMatch(b -> b.contains("日均成本")));
    }

    @Test
    @DisplayName("时间窗内无调用：NO_DATA，不算超阈值")
    void evaluate_noData() {
        when(thresholdMapper.selectList(any())).thenReturn(List.of(threshold("QA_ASK")));
        when(callLogMapper.selectSceneMetrics(any(), any())).thenReturn(List.of());
        when(callLogMapper.selectSceneModelUsage(any(), any())).thenReturn(List.of());
        when(priceService.priceIndex()).thenReturn(Map.of());

        AiThresholdEvaluationVO row = service.evaluate(10).get(0);

        assertEquals("NO_DATA", row.getStatus());
        assertFalse(row.isBreach());
        assertEquals(0, row.getCalls());
    }

    @Test
    @DisplayName("upsert：scene 归一化为大写，未配置项新增，缺全部阈值抛 400")
    void upsert_normalizesAndValidates() {
        when(thresholdMapper.selectOne(any())).thenReturn(null);
        when(thresholdMapper.insert(any(AiSceneThreshold.class))).thenReturn(1);
        AiSceneThresholdDTO dto = new AiSceneThresholdDTO();
        dto.setScene(" qa_ask ");
        dto.setMinSuccessRate(new BigDecimal("0.95"));

        AiSceneThreshold saved = service.upsert(dto, 1L);

        assertEquals("QA_ASK", saved.getScene());
        assertEquals(1, saved.getEnabled());
        ArgumentCaptor<AiSceneThreshold> captor = ArgumentCaptor.forClass(AiSceneThreshold.class);
        verify(thresholdMapper).insert(captor.capture());
        assertEquals(new BigDecimal("0.95"), captor.getValue().getMinSuccessRate());

        AiSceneThresholdDTO empty = new AiSceneThresholdDTO();
        empty.setScene("QA_ASK");
        assertThrows(BusinessException.class, () -> service.upsert(empty, 1L));
    }
}