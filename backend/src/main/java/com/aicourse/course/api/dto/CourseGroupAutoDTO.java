package com.aicourse.course.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 一键随机分组：组数；已有分组时只分配未分组学生。 */
@Schema(name = "CourseGroupAutoDTO", description = "一键分组入参")
@Data
public class CourseGroupAutoDTO {

    @Schema(description = "分组数量（1–50）", example = "4")
    @NotNull(message = "分组数量不能为空")
    @Min(value = 1, message = "至少分 1 组")
    @Max(value = 50, message = "最多分 50 组")
    private Integer groupCount;
}
