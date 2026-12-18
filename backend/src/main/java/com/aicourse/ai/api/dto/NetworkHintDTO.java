package com.aicourse.ai.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 分层提示请求（X-05）：level 1=思路 2=关键步骤 3=完整解析。 */
@Data
public class NetworkHintDTO {

    @NotBlank(message = "问题不能为空")
    @Size(max = 500, message = "问题最长 500 字符")
    private String question;

    private Long courseId;

    @Min(value = 1, message = "level 最小为 1")
    @Max(value = 3, message = "level 最大为 3")
    private Integer level = 1;
}