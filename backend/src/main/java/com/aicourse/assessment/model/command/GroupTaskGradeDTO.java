package com.aicourse.assessment.model.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/** 教师给分组提交评分。 */
@Schema(name = "GroupTaskGradeDTO", description = "分组任务评分入参")
@Data
public class GroupTaskGradeDTO {

    @NotNull(message = "得分不能为空")
    @DecimalMin(value = "0.00", message = "得分不能为负数")
    @DecimalMax(value = "1000.00", message = "得分不能超过 1000")
    private BigDecimal score;

    @Size(max = 5000, message = "评语不能超过 5000 个字符")
    private String feedback;
}
