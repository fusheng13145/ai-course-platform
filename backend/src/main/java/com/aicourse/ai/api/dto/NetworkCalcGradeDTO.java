package com.aicourse.ai.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.Map;

/** 计网计算题步骤评分请求（X-05）：params 为生成时返回的参数，answers 按步骤 key 提交答案。 */
@Data
public class NetworkCalcGradeDTO {

    @NotBlank(message = "题目类型不能为空")
    private String type;

    @NotEmpty(message = "题目参数不能为空")
    private Map<String, Object> params;

    @NotEmpty(message = "答案不能为空")
    private Map<String, String> answers;
}