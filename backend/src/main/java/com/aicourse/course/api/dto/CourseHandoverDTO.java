package com.aicourse.course.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 课程负责人移交请求体（V80 / SC-09）。
 */
@Schema(description = "课程负责人移交请求体")
public class CourseHandoverDTO {

    @NotNull(message = "请指定新负责人")
    @Schema(description = "新负责人用户ID（须为与课程同院的教师账号）", example = "2")
    private Long toTeacherId;

    @Size(max = 500, message = "移交原因不能超过 500 字")
    @Schema(description = "移交原因（可选）", example = "原负责人工作调整，由李老师接手")
    private String reason;

    public Long getToTeacherId() {
        return toTeacherId;
    }

    public void setToTeacherId(Long toTeacherId) {
        this.toTeacherId = toTeacherId;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}