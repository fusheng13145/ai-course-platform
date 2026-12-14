package com.aicourse.ai.model;

import lombok.Data;

/**
 * 成本看板的「模型 × 时间窗」聚合行（数据源 {@code ai_call_logs}）。
 */
@Data
public class AiModelCostRow {
    private String provider;
    private String model;
    private Long calls;
    private Long promptTokens;
    private Long completionTokens;
}