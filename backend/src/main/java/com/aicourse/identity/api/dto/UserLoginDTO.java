package com.aicourse.identity.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

/**
 * 登录凭据传输对象。
 *
 * <p>只承载认证入口所需的最小字段：账号（用户名／邮箱／手机号，由认证服务统一解析）、
 * 口令和会话保持选项。口令只做传输，不参与日志输出。</p>
 */
@Getter
@Setter
@Schema(description = "用户登录请求")
public class UserLoginDTO {

    @NotBlank(message = "用户名不能为空")
    @Schema(description = "用户名（支持用户名/邮箱/手机号登录）", example = "zhangsan",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String username;

    @NotBlank(message = "密码不能为空")
    @Schema(description = "登录密码", example = "Password123",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private String password;

    @Schema(description = "是否记住登录状态（7天有效期）", example = "false")
    private Boolean rememberMe = Boolean.FALSE;

    /** 日志脱敏：只回显账号与会话保持选项，口令永不进入字符串输出。 */
    @Override
    public String toString() {
        return "UserLoginDTO{username='" + username + "', rememberMe=" + rememberMe + "}";
    }
}
