package com.aicourse.ai.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 助手配置。
 * <p>默认助手（scope=DEFAULT）全局唯一，由管理员维护；个人助手（scope=PERSONAL）
 * 仅创建者可用。头像为空时，前端统一显示平台 Logo，避免课程间身份漂移。</p>
 */
@TableName("ai_assistants")
@Data
public class AiAssistant {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    /** DEFAULT / PERSONAL */
    private String scope;

    /** 1 表示全局唯一默认助手；个人助手为 null，避免唯一索引把多行 NULL 判重。 */
    private Integer isDefault;

    @TableField("owner_user_id")
    private Long ownerUserId;

    @TableField("avatar_url")
    private String avatarUrl;

    private String persona;

    @TableField("system_prompt")
    private String systemPrompt;

    @TableField("api_provider")
    private String apiProvider;

    @TableField("api_base_url")
    private String apiBaseUrl;

    @TableField("api_model")
    private String apiModel;

    /** 只保存密文；任何对外 VO 都不得回传该字段。 */
    @TableField("api_key_cipher")
    private String apiKeyCipher;

    private BigDecimal temperature;

    @TableField("max_tokens")
    private Integer maxTokens;

    @TableField("history_limit")
    private Integer historyLimit;

    private Integer enabled;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
