package com.aicourse.communication.domain;

import com.aicourse.communication.model.NotificationEventOutbox;
import com.aicourse.communication.domain.NotificationEvent;
import com.aicourse.communication.infrastructure.NotificationEventOutboxMapper;
import com.aicourse.communication.domain.NotificationService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 通知事件 outbox 投递器。
 *
 * <p>领取 PENDING 且到期的行，数据库条件更新做抢占（多实例只有一个能更新成功），
 * 成功置 SENT；失败按 1m/5m/15m/60m 指数退避回 PENDING，第 5 次失败进入 DEAD。
 * 未知事件类型不重试，直接 DEAD，避免毒消息永久占用队列。</p>
 */
@Component
@Slf4j
public class NotificationOutboxDispatcher {

    private static final int[] BACKOFF_SECONDS = {60, 300, 900, 3600};

    private final NotificationEventOutboxMapper mapper;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final int batchSize;
    private final int maxAttempts;

    public NotificationOutboxDispatcher(
            NotificationEventOutboxMapper mapper,
            NotificationService notificationService,
            ObjectMapper objectMapper,
            @Value("${notification.outbox.enabled:true}") boolean enabled,
            @Value("${notification.outbox.batch-size:20}") int batchSize,
            @Value("${notification.outbox.max-attempts:5}") int maxAttempts) {
        this.mapper = mapper;
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.batchSize = Math.max(1, batchSize);
        this.maxAttempts = Math.max(2, maxAttempts);
    }

    @Scheduled(fixedDelayString = "${notification.outbox.fixed-delay-ms:5000}")
    public void dispatchPending() {
        if (!enabled) {
            return;
        }
        try {
            List<NotificationEventOutbox> rows = mapper.selectList(new LambdaQueryWrapper<NotificationEventOutbox>()
                    .eq(NotificationEventOutbox::getStatus, "PENDING")
                    .le(NotificationEventOutbox::getNextAttemptAt, LocalDateTime.now())
                    .orderByAsc(NotificationEventOutbox::getId)
                    .last("LIMIT " + batchSize));
            for (NotificationEventOutbox row : rows) {
                dispatchOne(row);
            }
        } catch (RuntimeException e) {
            log.error("[notification-outbox] 本轮投递失败：{}", e.getMessage(), e);
        }
    }

    /** 单条投递（包级可见，供单元测试直接驱动；生产路径由 {@link #dispatchPending()} 批量领取）。 */
    void dispatchOne(NotificationEventOutbox row) {
        if (!claim(row.getId())) {
            return;
        }
        NotificationEvent event;
        try {
            Map<String, Object> payload = objectMapper.readValue(row.getPayload(),
                    new TypeReference<Map<String, Object>>() { });
            event = NotificationEvent.fromPayload(row.getEventType(), payload);
        } catch (IllegalArgumentException e) {
            log.warn("[outbox] 非法事件类型 id={} type={}: {}", row.getId(), row.getEventType(), e.getMessage());
            dead(row, e.getMessage());
            return;
        } catch (Exception e) {
            log.warn("[outbox] 载荷解析失败 id={} type={}: {}", row.getId(), row.getEventType(), e.getMessage());
            fail(row, "载荷解析失败: " + e.getMessage());
            return;
        }
        try {
            notificationService.handleEvent(event);
            markSent(row.getId());
        } catch (Exception e) {
            log.warn("[outbox] 事件处理失败 id={} type={}: {}", row.getId(), row.getEventType(), e.getMessage());
            fail(row, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** 条件更新抢占：status 仍为 PENDING 才更新成功。 */
    private boolean claim(Long id) {
        int updated = mapper.update(null, new LambdaUpdateWrapper<NotificationEventOutbox>()
                .eq(NotificationEventOutbox::getId, id)
                .eq(NotificationEventOutbox::getStatus, "PENDING")
                .set(NotificationEventOutbox::getStatus, "PROCESSING")
                .set(NotificationEventOutbox::getUpdatedAt, LocalDateTime.now()));
        return updated == 1;
    }

    private void markSent(Long id) {
        mapper.update(null, new LambdaUpdateWrapper<NotificationEventOutbox>()
                .eq(NotificationEventOutbox::getId, id)
                .set(NotificationEventOutbox::getStatus, "SENT")
                .set(NotificationEventOutbox::getLastError, null)
                .set(NotificationEventOutbox::getUpdatedAt, LocalDateTime.now()));
    }

    private void fail(NotificationEventOutbox row, String error) {
        int attempts = (row.getAttempts() == null ? 0 : row.getAttempts()) + 1;
        LambdaUpdateWrapper<NotificationEventOutbox> update = new LambdaUpdateWrapper<NotificationEventOutbox>()
                .eq(NotificationEventOutbox::getId, row.getId())
                .set(NotificationEventOutbox::getAttempts, attempts)
                .set(NotificationEventOutbox::getLastError, truncate(error))
                .set(NotificationEventOutbox::getUpdatedAt, LocalDateTime.now());
        if (attempts >= maxAttempts) {
            update.set(NotificationEventOutbox::getStatus, "DEAD");
            log.error("[notification-outbox] 事件进入死信 id={} type={} attempts={} error={}",
                    row.getId(), row.getEventType(), attempts, error);
        } else {
            int backoff = BACKOFF_SECONDS[Math.min(attempts - 1, BACKOFF_SECONDS.length - 1)];
            update.set(NotificationEventOutbox::getStatus, "PENDING")
                    .set(NotificationEventOutbox::getNextAttemptAt, LocalDateTime.now().plusSeconds(backoff));
            log.warn("[notification-outbox] 投递失败将重试 id={} type={} attempts={} nextIn={}s error={}",
                    row.getId(), row.getEventType(), attempts, backoff, error);
        }
        mapper.update(null, update);
    }

    private void dead(NotificationEventOutbox row, String error) {
        mapper.update(null, new LambdaUpdateWrapper<NotificationEventOutbox>()
                .eq(NotificationEventOutbox::getId, row.getId())
                .set(NotificationEventOutbox::getStatus, "DEAD")
                .set(NotificationEventOutbox::getAttempts,
                        (row.getAttempts() == null ? 0 : row.getAttempts()) + 1)
                .set(NotificationEventOutbox::getLastError, truncate(error))
                .set(NotificationEventOutbox::getUpdatedAt, LocalDateTime.now()));
        log.error("[notification-outbox] 毒消息进入死信 id={} type={} error={}",
                row.getId(), row.getEventType(), error);
    }

    private static String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= 1000 ? error : error.substring(0, 1000);
    }
}
