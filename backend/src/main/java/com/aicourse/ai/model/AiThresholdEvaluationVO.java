package com.aicourse.ai.model;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 场景阈值评估结果（X-06-5）。 */
@Data
public class AiThresholdEvaluationVO {

    private String scene;
    private boolean enabled;
    private boolean breach;
    private String status;
    private long calls;
    /** 纯客户端取消的请求数（trace 级）：已从成功率分母剔除，但如实报出，避免“取消=失败”。 */
    private long cancelledCalls;
    private BigDecimal successRate;
    private BigDecimal avgDurationMs;
    private BigDecimal fallbackRate;
    private BigDecimal dailyCost;
    private String costNote;
    private BigDecimal minSuccessRate;
    private Integer maxAvgDurationMs;
    private BigDecimal maxFallbackRate;
    private BigDecimal maxDailyCost;
    private List<String> breaches = new ArrayList<>();
}