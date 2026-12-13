package com.aicourse.communication.model.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/** 发起学情干预入参（L1-11）。 */
@Data
public class InterventionCreateDTO {

    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    @NotNull(message = "学生ID不能为空")
    private Long studentId;

    /** NOTICE / MEETING / PRACTICE */
    @NotBlank(message = "干预方式不能为空")
    private String actionType;

    /** 学生可见的说明；PRACTICE 可留空，由系统生成加练说明。 */
    @Size(max = 1000, message = "说明最多 1000 字")
    private String note;

    /** 复核时间；缺省为发起后 7 天。 */
    private LocalDateTime followUpAt;
}
