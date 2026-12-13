package com.aicourse.assessment.api.dto;

import com.aicourse.assessment.model.command.RubricScoreDTO;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 作业评分请求 DTO（白名单）
 * 评分接口仅允许教师/管理员写入 score 与 feedback，杜绝越权修改其他字段。
 */
@Schema(description = "作业评分请求")
@lombok.Data
public class GradeDTO {

    @NotNull(message = "分数不能为空")
    @DecimalMin(value = "0.0", inclusive = true, message = "分数不能为负")
    @DecimalMax(value = "1000.0", inclusive = true, message = "分数超出合理范围")
    @Schema(description = "评分（0~任务满分）", requiredMode = Schema.RequiredMode.REQUIRED)
    private BigDecimal score;

    @Schema(description = "教师评语")
    @Size(max = 5000, message = "评语过长")
    private String feedback;

    /**
     * 按题给分：题目ID → 该题得分。仅允许用于主观题；提供后服务端以各题合计作为总分，
     * 并回写 submission_data.questionGrade.rows，便于学生逐题回看。
     */
    @Schema(description = "按题给分（题目ID → 得分），仅主观题；提供后总分按逐题合计")
    private Map<Long, BigDecimal> questionScores;

    /**
     * 按评分量规给分：提供后服务端以各分项合计作为总分，并把分项明细写回
     * {@code submission_data.rubricGrade} 供学生回看；不能与 questionScores 同时使用。
     */
    @Schema(description = "量规分项得分；提供后总分按分项合计")
    @jakarta.validation.Valid
    private List<RubricScoreDTO> rubricScores;
}
