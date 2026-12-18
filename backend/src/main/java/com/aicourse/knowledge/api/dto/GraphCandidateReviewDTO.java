package com.aicourse.knowledge.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 单条候选审核动作。 */
@Data
public class GraphCandidateReviewDTO {
    @NotBlank(message = "审核状态不能为空")
    private String status;
    @Size(max = 512, message = "审核备注过长")
    private String note;
    private Long mergeOf;
}