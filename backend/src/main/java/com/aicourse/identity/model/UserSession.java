package com.aicourse.identity.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 在线会话记录。
 *
 * <p>一行对应一次登录产生的会话：凭证哈希、客户端画像、活跃时间与过期时间。
 * 两个令牌列只用于服务端校验，序列化时一律忽略，避免接口把凭证回传给前端。</p>
 *
 * <p>列名采用显式映射而非依赖全局驼峰策略：会话表跨多个服务读取，
 * 列名一旦漂移会直接导致登录态失效，显式声明可以把契约钉在代码里。</p>
 */
@TableName("user_sessions")
@Getter
@Setter
public class UserSession {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    /** 访问令牌（JWT），敏感凭证，禁止序列化返回。 */
    @JsonIgnore
    @TableField("session_token")
    private String sessionToken;

    /** 刷新令牌（库内只存 SHA-256 哈希），敏感凭证，禁止序列化返回。 */
    @JsonIgnore
    @TableField("refresh_token")
    private String refreshToken;

    @TableField("device_name")
    private String deviceName;

    private String browser;

    @TableField("operating_system")
    private String operatingSystem;

    @TableField("ip_address")
    private String ipAddress;

    private String location;

    @TableField("user_agent")
    private String userAgent;

    /** 会话是否仍有效。 */
    @TableField("is_active")
    private Boolean isActive;

    /** 是否为当前设备会话。 */
    @TableField("is_current")
    private Boolean isCurrent;

    @TableField("login_time")
    private LocalDateTime loginTime;

    @TableField("last_activity")
    private LocalDateTime lastActivity;

    @TableField("expires_at")
    private LocalDateTime expiresAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
