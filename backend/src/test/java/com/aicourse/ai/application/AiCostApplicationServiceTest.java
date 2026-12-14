package com.aicourse.ai.application;

import com.aicourse.ai.domain.AiModelPriceService;
import com.aicourse.ai.domain.AiQuotaService;
import com.aicourse.ai.infrastructure.AiCallLogMapper;
import com.aicourse.ai.model.AiCapacityRow;
import com.aicourse.ai.model.AiCostSummaryVO;
import com.aicourse.ai.model.AiModelCostRow;
import com.aicourse.ai.model.AiModelDayRow;
import com.aicourse.ai.model.AiModelPrice;
import com.aicourse.shared.security.AdminScopeGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * SC-07 成本与容量计算口径测试。
 *
 * <p>成本是「token × 单价」的确定性算术，必须钉住：① 已定价模型算出金额；
 * ② 未定价模型返回 null 并显式列出，不能用 0 冒充免费；③ 院系口径走内连接查询。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AiCostApplicationServiceTest {

    @Mock
    private AiCallLogMapper callLogMapper;
    @Mock
    private AiModelPriceService priceService;
    @Mock
    private AiQuotaService quotaService;
    @Mock
    private AdminScopeGuard adminScopeGuard;

    @InjectMocks
    private AiCostApplicationService service;

    private AiModelCostRow modelRow(String provider, String model, long calls,
                                    long prompt, long completion) {
        AiModelCostRow row = new AiModelCostRow();
        row.setProvider(provider);
        row.setModel(model);
        row.setCalls(calls);
        row.setPromptTokens(prompt);
        row.setCompletionTokens(completion);
        return row;
    }

    private AiModelPrice price(String model, String input, String output) {
        AiModelPrice p = new AiModelPrice();
        p.setModel(model);
        p.setInputPer1k(new BigDecimal(input));
        p.setOutputPer1k(new BigDecimal(output));
        p.setCurrency("CNY");
        return p;
    }

    private AiModelDayRow dayRow(String day, String model, long calls, long prompt, long completion) {
        AiModelDayRow row = new AiModelDayRow();
        row.setDay(day);
        row.setProvider("deepseek");
        row.setModel(model);
        row.setCalls(calls);
        row.setPromptTokens(prompt);
        row.setCompletionTokens(completion);
        return row;
    }

    @BeforeEach
    void stubs() {
        when(adminScopeGuard.currentCollegeFilter()).thenReturn(null);
        when(callLogMapper.selectCapacity(any(), any())).thenReturn(new AiCapacityRow());
        when(callLogMapper.selectPeakCallsPerMinute(any(), any())).thenReturn(0L);
        when(quotaService.describe()).thenReturn(Map.of(
                "enabled", true, "dailyRequestLimit", 100,
                "dailyTokenBudget", 200000L, "backend", "redis"));
    }

    @Test
    @DisplayName("已定价模型：输入/输出分别按千 token 计价并汇总")
    void pricedModel_computesCost() {
        when(callLogMapper.selectCostByModel(any(), any()))
                .thenReturn(List.of(modelRow("deepseek", "deepseek-chat", 10, 1000, 500)));
        when(callLogMapper.selectCostByDayModel(any(), any()))
                .thenReturn(List.of(dayRow("2026-12-14", "deepseek-chat", 10, 1000, 500)));
        when(priceService.priceIndex())
                .thenReturn(Map.of("deepseek-chat", price("deepseek-chat", "0.1", "0.2")));

        AiCostSummaryVO summary = service.summary(30);

        assertEquals(0.2, summary.estimatedCost().doubleValue(), 1e-9);
        assertEquals(10, summary.pricedCalls());
        assertTrue(summary.unpricedModels().isEmpty());
        assertTrue(summary.models().get(0).priced());
        assertEquals(0.2, summary.daily().get(0).estimatedCost().doubleValue(), 1e-9);
    }

    @Test
    @DisplayName("未定价模型：成本 null 且列入 unpricedModels，不按 0 处理")
    void unpricedModel_isNull() {
        when(callLogMapper.selectCostByModel(any(), any()))
                .thenReturn(List.of(modelRow("ollama", "qwen2.5:7b", 3, 800, 200)));
        when(callLogMapper.selectCostByDayModel(any(), any())).thenReturn(List.of());
        when(priceService.priceIndex()).thenReturn(Map.of());

        AiCostSummaryVO summary = service.summary(30);

        assertNull(summary.estimatedCost());
        assertEquals(0, summary.pricedCalls());
        assertEquals(List.of("ollama / qwen2.5:7b"), summary.unpricedModels());
        assertFalse(summary.models().get(0).priced());
        assertNull(summary.models().get(0).estimatedCost());
    }

    @Test
    @DisplayName("院系管理员：走内连接口径，未绑定课程的调用不计入")
    void collegeScope_usesScopedQueries() {
        when(adminScopeGuard.currentCollegeFilter()).thenReturn(9L);
        when(callLogMapper.selectCostByModelForCollege(any(), any(), eq(9L))).thenReturn(List.of());
        when(callLogMapper.selectCostByDayModelForCollege(any(), any(), eq(9L))).thenReturn(List.of());
        when(callLogMapper.selectCapacityForCollege(any(), any(), eq(9L))).thenReturn(new AiCapacityRow());
        when(callLogMapper.selectPeakCallsPerMinuteForCollege(any(), any(), eq(9L))).thenReturn(5L);
        when(priceService.priceIndex()).thenReturn(Map.of());

        AiCostSummaryVO summary = service.summary(7);

        assertEquals(7, summary.rangeDays());
        assertEquals(5, summary.capacity().todayPeakCallsPerMinute());
    }

    @Test
    @DisplayName("容量水位：成功率按 成功数/调用数 计算，零调用为 null")
    void capacity_successRate() {
        AiCapacityRow row = new AiCapacityRow();
        row.setCalls(4L);
        row.setSuccessCalls(3L);
        row.setTokens(1000L);
        row.setActiveUsers(2L);
        row.setAvgDurationMs(100L);
        row.setMaxDurationMs(300L);
        when(callLogMapper.selectCapacity(any(), any())).thenReturn(row);
        when(callLogMapper.selectCostByModel(any(), any())).thenReturn(List.of());
        when(callLogMapper.selectCostByDayModel(any(), any())).thenReturn(List.of());
        when(priceService.priceIndex()).thenReturn(Map.of());

        AiCostSummaryVO summary = service.summary(30);

        assertEquals(0.75, summary.capacity().todaySuccessRate().doubleValue(), 1e-9);
        assertEquals("redis", summary.capacity().quotaBackend());
    }
}