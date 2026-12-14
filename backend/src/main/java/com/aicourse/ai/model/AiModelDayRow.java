package com.aicourse.ai.model;

import lombok.Data;

/**
 * 成本看板的「日 × 模型」聚合行；日成本在服务层按当前单价现算。
 */
@Data
public class AiModelDayRow {
    private String day;
    private String provider;
    private String model;
    private Long calls;
    private Long promptTokens;
    private Long completionTokens;
}