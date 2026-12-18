package com.aicourse.ai.model;

import lombok.Data;

/** 场景 × 模型用量行（X-06-5 成本阈值评估）。 */
@Data
public class AiSceneModelRow {
    private String scene;
    private String provider;
    private String model;
    private Long calls;
    private Long promptTokens;
    private Long completionTokens;
}