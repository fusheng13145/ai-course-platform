package com.aicourse.communication.model.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 关闭学情干预入参（L1-11）：结论必填，避免“点一下就算跟进”。 */
@Data
public class InterventionCloseDTO {

    @NotBlank(message = "关闭结论不能为空")
    @Size(max = 1000, message = "结论最多 1000 字")
    private String conclusion;
}
