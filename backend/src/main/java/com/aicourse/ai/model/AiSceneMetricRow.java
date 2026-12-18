package com.aicourse.ai.model;

import lombok.Data;

/** 场景级调用统计聚合行（X-06-5 阈值评估）。 */
@Data
public class AiSceneMetricRow {
    private String scene;
    private Long calls;
    private Long successCalls;
    private Long fallbackCalls;
    private Long avgDurationMs;
    private Long promptTokens;
    private Long completionTokens;
}