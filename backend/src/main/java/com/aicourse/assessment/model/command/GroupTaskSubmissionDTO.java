package com.aicourse.assessment.model.command;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 分组任务在线提交内容。 */
@Schema(name = "GroupTaskSubmissionDTO", description = "分组任务提交/草稿入参")
@Data
public class GroupTaskSubmissionDTO {

    @Size(max = 50000, message = "提交内容不能超过 50000 个字符")
    private String content;
}
