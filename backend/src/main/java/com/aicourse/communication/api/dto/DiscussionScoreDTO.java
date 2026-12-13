package com.aicourse.communication.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 讨论回复评分入参（V51）。
 *
 * <p>只接受 0-100 的分数；评分人恒取登录身份，不接受客户端传入。</p>
 */
@Schema(name = "DiscussionScoreDTO", description = "教师给讨论回复评分")
@Data
public class DiscussionScoreDTO {

    @Schema(description = "分数（0-100）", example = "88")
    @NotNull(message = "分数不能为空")
    @DecimalMin(value = "0", message = "分数不能小于 0")
    @DecimalMax(value = "100", message = "分数不能大于 100")
    private BigDecimal score;
}
