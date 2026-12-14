package com.aicourse.ai.model;

import java.math.BigDecimal;

/**
 * 容量看板：配额上限 + 今日实际水位 + 延迟/成功率。
 *
 * <p>{@code quotaBackend} 是事实描述：{@code redis} 表示计数走 Redis（Redis 故障时进程内仍会降级兜底），
 * 不是「无兜底」。</p>
 */
public record AiCostCapacityVO(
        boolean quotaEnabled,
        int dailyRequestLimit,
        long dailyTokenBudget,
        String quotaBackend,
        long todayCalls,
        long todayTokens,
        long todayActiveUsers,
        long todayPeakCallsPerMinute,
        long todayAvgDurationMs,
        long todayMaxDurationMs,
        long todaySuccessCalls,
        BigDecimal todaySuccessRate) {
}