package com.aicourse.learning.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 发起随堂练习入参（L1-05）：教师、状态、开始时间由服务端写入。
 */
@Schema(name = "ClassroomQuizCreateDTO", description = "发起随堂练习入参")
@Data
public class ClassroomQuizCreateDTO {

    @Schema(description = "课程ID", example = "4178")
    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    @Schema(description = "活动标题", example = "第4章 随堂练习")
    @NotBlank(message = "练习标题不能为空")
    @Size(max = 120, message = "练习标题不能超过 120 字")
    private String title;

    @Schema(description = "题目ID列表，顺序即展示顺序；只允许本课程启用题")
    @NotEmpty(message = "至少选择 1 道题")
    @Size(max = 20, message = "一次最多 20 道题")
    private List<Long> questionIds;

    @Schema(description = "限时（秒），默认 300", example = "300")
    @Min(value = 30, message = "限时不能少于 30 秒")
    @Max(value = 1800, message = "限时不能超过 1800 秒")
    private Integer timeLimitSeconds;
}
