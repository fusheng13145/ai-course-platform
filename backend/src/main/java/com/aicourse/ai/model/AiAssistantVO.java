package com.aicourse.ai.model;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 助手对外视图。绝不包含 apiKey 明文或密文。
 */
@Data
public class AiAssistantVO {

    private Long id;
    private String name;
    private String scope;
    private Boolean isDefault;
    private String avatarUrl;
    private String persona;
    private String systemPrompt;
    private String apiProvider;
    private String apiBaseUrl;
    private String apiModel;
    private Boolean apiKeyConfigured;
    private BigDecimal temperature;
    private Integer maxTokens;
    private Integer historyLimit;
    private Boolean enabled;
    private Boolean editable;
    private LocalDateTime updatedAt;
}
