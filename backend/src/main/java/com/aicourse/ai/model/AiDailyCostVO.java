package com.aicourse.ai.model;

import java.math.BigDecimal;

/**
 * 成本看板的单日读数；{@code estimatedCost} 只累加已配置单价的模型。
 */
public record AiDailyCostVO(
        String day,
        long calls,
        long tokens,
        BigDecimal estimatedCost) {
}