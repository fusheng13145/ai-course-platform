package com.aicourse.communication.domain;

import com.aicourse.communication.domain.NotificationOutboxDispatcher;
import com.aicourse.communication.model.NotificationEventOutbox;
import com.aicourse.communication.infrastructure.NotificationEventOutboxMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.aicourse.openapi.domain.OpenApiWebhookService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 通知事件 outbox 发布器。
 *
 * <p>业务事务里只写 outbox 一行，不直接做受众查询/批量插入；提交后由
 * {@code NotificationOutboxDispatcher} 领取执行，失败按指数退避重试，超过上限标记 DEAD。
 * dedupeKey 相同的重复事件被唯一索引挡回，避免事件重放产生重复通知。</p>
 */
@Slf4j
@Component
public class NotificationEventOutboxPublisher {

    private final NotificationEventOutboxMapper mapper;
    private final ObjectMapper objectMapper;

    /** D-06：开放 API Webhook 订阅旁路（可选；单元测试直构时为空）。 */
    @Autowired(required = false)
    private OpenApiWebhookService openApiWebhookService;

    public NotificationEventOutboxPublisher(NotificationEventOutboxMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    @Transactional(rollbackFor = Exception.class)
    public void publish(NotificationEvent event, String dedupeKey) {
        if (event == null) {
            return;
        }
        NotificationEventOutbox row = new NotificationEventOutbox();
        row.setEventType(event.type().name());
        try {
            row.setPayload(objectMapper.writeValueAsString(event.payload()));
        } catch (JsonProcessingException e) {
            log.error("[notification-outbox] 事件载荷序列化失败，拒绝入队 type={}", event.type(), e);
            throw new IllegalStateException("通知事件载荷序列化失败", e);
        }
        if (dedupeKey != null && !dedupeKey.isBlank()) {
            row.setDedupeKey(dedupeKey.trim());
        }
        row.setStatus("PENDING");
        row.setAttempts(0);
        row.setNextAttemptAt(LocalDateTime.now());
        row.setCreatedAt(LocalDateTime.now());
        row.setUpdatedAt(LocalDateTime.now());
        try {
            mapper.insert(row);
            log.debug("[notification-outbox] 事件入队 type={} dedupeKey={}", row.getEventType(), row.getDedupeKey());
            if (openApiWebhookService != null) {
                try {
                    openApiWebhookService.publishEvent(row.getEventType(), row.getPayload());
                } catch (Exception e) {
                    // 开放 API 订阅失败不得影响站内通知主链
                    log.warn("[notification-outbox] 开放 API Webhook 入队失败 type={}: {}",
                            row.getEventType(), e.toString());
                }
            }
        } catch (DuplicateKeyException e) {
            log.info("[notification-outbox] 幂等命中，跳过重复事件 type={} dedupeKey={}",
                    row.getEventType(), row.getDedupeKey());
        }
    }
}
