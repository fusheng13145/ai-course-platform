package com.aicourse.course.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 新建/重命名课程分组。 */
@Schema(name = "CourseGroupSaveDTO", description = "课程分组名称")
@Data
public class CourseGroupSaveDTO {

    @Schema(description = "分组名称", example = "第1组")
    @NotBlank(message = "分组名称不能为空")
    @Size(max = 80, message = "分组名称不能超过 80 个字符")
    private String name;
}
