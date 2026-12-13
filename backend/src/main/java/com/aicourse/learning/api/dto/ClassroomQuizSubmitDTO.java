package com.aicourse.learning.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Map;

/**
 * 随堂练习作答提交（L1-05）：得分、判分明细与提交时间全部由服务端产生。
 */
@Schema(name = "ClassroomQuizSubmitDTO", description = "随堂练习作答；得分与判分明细由服务端产生")
@Data
public class ClassroomQuizSubmitDTO {

    @NotNull(message = "答案不能为空")
    @Size(max = 20, message = "答案数量超出范围")
    @Schema(description = "答案 {questionId: \"A\" | \"A,B\"}；未作答的题目不传",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Map<Long, String> answers;

    @Min(value = 0, message = "作答用时不能为负")
    @Max(value = 86400, message = "作答用时超出范围")
    @Schema(description = "作答用时（秒）", example = "90")
    private Integer timeSpent;
}
