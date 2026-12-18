package com.aicourse.ai.api.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 计网计算题生成请求（X-05）。 */
@Data
public class NetworkCalcGenerateDTO {

    @NotBlank(message = "题目类型不能为空")
    private String type;

    private Integer seed;
}