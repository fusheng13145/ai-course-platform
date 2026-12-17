package com.aicourse.openapi.model;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OpenApiWebhookVO {
    private Long id;
    private String name;
    private String url;
    private String eventTypes;
    private Boolean isActive;
    private LocalDateTime createdAt;
}
