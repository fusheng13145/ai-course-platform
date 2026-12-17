package com.aicourse.openapi.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@TableName("open_api_webhook_deliveries")
@Data
public class OpenApiWebhookDelivery {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long tenantId;
    private Long webhookId;
    private String eventType;
    private String payload;
    private String status;
    private Integer attempts;
    private LocalDateTime nextRetryAt;
    private Integer lastStatusCode;
    private String lastError;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
