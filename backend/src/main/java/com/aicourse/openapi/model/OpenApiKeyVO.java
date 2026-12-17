package com.aicourse.openapi.model;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OpenApiKeyVO {
    private Long id;
    private String name;
    private String keyPrefix;
    private String scopes;
    private Boolean isActive;
    private LocalDateTime expiresAt;
    private LocalDateTime lastUsedAt;
    private LocalDateTime createdAt;
}
