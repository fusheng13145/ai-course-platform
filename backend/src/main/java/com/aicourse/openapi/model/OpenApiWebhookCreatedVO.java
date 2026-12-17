package com.aicourse.openapi.model;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OpenApiWebhookCreatedVO {
    private Long id;
    private String name;
    private String url;
    private String eventTypes;
    private String secret;
    private LocalDateTime createdAt;
}
