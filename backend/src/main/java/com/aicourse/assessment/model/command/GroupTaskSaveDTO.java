package com.aicourse.assessment.model.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 新建/修改分组任务。 */
@Schema(name = "GroupTaskSaveDTO", description = "分组任务入参")
@Data
public class GroupTaskSaveDTO {

    @NotBlank(message = "任务标题不能为空")
    @Size(max = 200, message = "任务标题不能超过 200 个字符")
    private String title;

    @Size(max = 20000, message = "任务说明不能超过 20000 个字符")
    private String description;

    @Schema(description = "截止时间；NULL 表示不设截止")
    private LocalDateTime dueAt;

    @DecimalMin(value = "0.00", message = "满分不能为负数")
    @DecimalMax(value = "1000.00", message = "满分不能超过 1000")
    private BigDecimal maxScore;
}
