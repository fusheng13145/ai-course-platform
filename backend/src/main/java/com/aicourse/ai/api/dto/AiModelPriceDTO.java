package com.aicourse.ai.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 模型单价维护入参（SC-07）。
 */
@Data
public class AiModelPriceDTO {

    @NotBlank(message = "模型名不能为空")
    @Size(max = 128, message = "模型名最多 128 字符")
    private String model;

    @Size(max = 64, message = "供应商最多 64 字符")
    private String provider;

    @NotNull(message = "输入单价不能为空")
    @DecimalMin(value = "0", message = "输入单价不能为负")
    private BigDecimal inputPer1k;

    @NotNull(message = "输出单价不能为空")
    @DecimalMin(value = "0", message = "输出单价不能为负")
    private BigDecimal outputPer1k;

    private String currency;
}