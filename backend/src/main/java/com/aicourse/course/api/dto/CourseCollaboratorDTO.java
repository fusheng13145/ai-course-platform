package com.aicourse.course.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * 添加课程协作者请求体（V80 / SC-09）。
 */
@Schema(description = "添加课程协作者请求体")
public class CourseCollaboratorDTO {

    @NotNull(message = "请指定协作者")
    @Schema(description = "协作者用户ID（须为与课程同院的教师账号）", example = "2")
    private Long userId;

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }
}