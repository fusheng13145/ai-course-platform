package com.aicourse.assessment.model.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/** 量规分项得分（L0-05）。 */
@Data
@Schema(description = "量规分项得分")
public class RubricScoreDTO {

    @NotNull(message = "量规分项ID不能为空")
    @Schema(description = "task_rubric_criteria.id")
    private Long criterionId;

    @NotNull(message = "分项得分不能为空")
    @Schema(description = "分项得分")
    private BigDecimal score;

    @Schema(description = "分项评语")
    private String comment;
}
