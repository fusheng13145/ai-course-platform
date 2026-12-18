package com.aicourse.ai.api.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/** 场景阈值 upsert 请求（X-06-5）。 */
@Data
public class AiSceneThresholdDTO {

    @NotBlank(message = "scene 不能为空")
    @Size(max = 32, message = "scene 最长 32 字符")
    private String scene;

    @DecimalMin(value = "0.0", message = "minSuccessRate 不能小于 0")
    @DecimalMax(value = "1.0", message = "minSuccessRate 不能大于 1")
    private BigDecimal minSuccessRate;

    @Min(value = 0, message = "maxAvgDurationMs 不能为负")
    private Integer maxAvgDurationMs;

    @DecimalMin(value = "0.0", message = "maxFallbackRate 不能小于 0")
    @DecimalMax(value = "1.0", message = "maxFallbackRate 不能大于 1")
    private BigDecimal maxFallbackRate;

    @DecimalMin(value = "0.0", message = "maxDailyCost 不能小于 0")
    private BigDecimal maxDailyCost;

    private Boolean enabled;
}