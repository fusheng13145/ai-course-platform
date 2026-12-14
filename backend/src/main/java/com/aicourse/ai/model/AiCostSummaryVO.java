package com.aicourse.ai.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * SC-07 成本与容量看板的一次性读数。
 *
 * @param collectionNote 采集边界（沿用 ai_call_logs 埋点口径）
 * @param estimatedCost  已配置单价模型的估价合计；{@code null} 表示一个模型都没配单价
 * @param pricedCalls    能算出成本的调用数（未配单价的模型不计入）
 * @param unpricedModels 未配置单价的模型名（页面必须显式提示，不能把 token 当成本）
 */
public record AiCostSummaryVO(
        int rangeDays,
        String collectionNote,
        long calls,
        long promptTokens,
        long completionTokens,
        BigDecimal estimatedCost,
        long pricedCalls,
        List<String> unpricedModels,
        List<AiModelCostVO> models,
        List<AiDailyCostVO> daily,
        AiCostCapacityVO capacity) {
}