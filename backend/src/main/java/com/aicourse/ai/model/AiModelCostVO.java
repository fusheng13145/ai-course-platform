package com.aicourse.ai.model;

import java.math.BigDecimal;

/**
 * 成本看板的单模型读数。
 *
 * @param estimatedCost 估价；未配置单价时为 {@code null}（不是 0——0 会被误读为免费）
 * @param priced        是否已配置单价
 */
public record AiModelCostVO(
        String provider,
        String model,
        long calls,
        long promptTokens,
        long completionTokens,
        BigDecimal inputPer1k,
        BigDecimal outputPer1k,
        String currency,
        BigDecimal estimatedCost,
        boolean priced) {
}