package com.aicourse.course.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 设置一个分组的成员（全量替换）。 */
@Schema(name = "CourseGroupMembersDTO", description = "分组学生ID列表；空数组表示清空该组")
@Data
public class CourseGroupMembersDTO {

    @Schema(description = "学生用户ID列表", example = "[2,3,4]")
    @NotNull(message = "学生列表不能为空")
    @Size(max = 500, message = "单组学生不能超过 500 人")
    private List<Long> studentIds;
}
