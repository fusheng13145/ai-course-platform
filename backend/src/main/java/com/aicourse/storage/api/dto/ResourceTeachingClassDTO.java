package com.aicourse.storage.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 资源班级可见范围请求。
 *
 * <p>{@code teachingClassId=null} 表示课程全体学生可见；非空表示仅该教学班在册学生可见。
 * 教学班必须属于资源所在课程且处于启用状态。</p>
 */
@Schema(description = "资源班级可见范围")
@Data
public class ResourceTeachingClassDTO {

    @Schema(description = "教学班ID；null 表示课程全体学生可见", example = "1",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED)
    private Long teachingClassId;
}
