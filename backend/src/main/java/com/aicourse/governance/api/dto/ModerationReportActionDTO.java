package com.aicourse.governance.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 举报处置入参：不提供 DELETE，举报场景只隐藏/恢复或忽略。 */
@Data
public class ModerationReportActionDTO {

    @NotBlank(message = "处置动作不能为空")
    @Pattern(regexp = "HIDE|RESTORE|DISMISS", message = "处置动作只能是 HIDE / RESTORE / DISMISS")
    private String action;

    @Size(max = 255, message = "处置原因最长 255 字符")
    private String reason;
}
