package com.aicourse.identity.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * 个人资料更新传输对象。
 *
 * <p>仅承载可自助修改的资料字段；账号、口令、角色等敏感属性由独立接口处理，
 * 避免资料接口被越权复用。</p>
 */
@Getter
@Setter
@Schema(description = "用户信息更新请求")
public class UserUpdateDTO {

    @Size(max = 50, message = "姓名长度不能超过50个字符")
    @Schema(description = "真实姓名", example = "张三")
    private String fullName;

    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    @Schema(description = "手机号码", example = "13800138000")
    private String phone;

    @Email(message = "邮箱格式不正确")
    @Schema(description = "电子邮箱", example = "zhangsan@example.com")
    private String email;

    @Pattern(regexp = "^(MALE|FEMALE|OTHER)$", message = "性别取值不合法")
    @Schema(description = "性别：MALE / FEMALE / OTHER", example = "MALE")
    private String gender;

    @Schema(description = "头像URL地址", example = "https://example.com/avatar.jpg")
    private String avatar;

    @Size(max = 500, message = "个人简介不能超过500字")
    @Schema(description = "个人简介", example = "热爱编程的Java开发者")
    private String bio;

    /** 兼容旧前端：历史代码按 avatarUrl 读取头像字段。 */
    public String getAvatarUrl() {
        return avatar;
    }
}
