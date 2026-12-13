package com.aicourse.identity.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * 修改口令传输对象。
 *
 * <p>旧口令用于二次确认身份，新口令需同时满足长度与字符组成要求；
 * 两次输入的一致性由业务层校验，传输对象只负责格式约束。</p>
 */
@Getter
@Setter
@Schema(description = "修改密码请求")
public class ChangePasswordDTO {

    @NotBlank(message = "旧密码不能为空")
    @Schema(description = "当前登录密码", example = "OldPass123",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String oldPassword;

    @NotBlank(message = "新密码不能为空")
    @Size(min = 6, max = 30, message = "新密码长度需在6-30个字符之间")
    @Pattern(regexp = "^(?=.*[a-zA-Z])(?=.*\\d).+$", message = "新密码必须同时包含字母和数字")
    @Schema(description = "新设置的密码", example = "NewPassword456",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String newPassword;

    @NotBlank(message = "确认新密码不能为空")
    @Schema(description = "确认新密码（需与新密码一致）", example = "NewPassword456",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String confirmPassword;
}
