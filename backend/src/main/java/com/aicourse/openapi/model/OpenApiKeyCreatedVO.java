package com.aicourse.openapi.model;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OpenApiKeyCreatedVO {
    private Long id;
    private String name;
    private String keyPrefix;
    private String apiKey;
    private LocalDateTime expiresAt;
}
