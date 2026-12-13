package com.aicourse.communication.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 通知事件 outbox：业务事务内落行，后台调度重试投递，失败超过上限进入 DEAD。 */
@TableName("notification_event_outbox")
@Data
public class NotificationEventOutbox {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String eventType;

    private String payload;

    private String dedupeKey;

    /** PENDING / PROCESSING / SENT / DEAD */
    private String status;

    private Integer attempts;

    private LocalDateTime nextAttemptAt;

    private String lastError;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
