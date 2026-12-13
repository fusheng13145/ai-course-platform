package com.aicourse.communication.domain;

import com.aicourse.communication.domain.NotificationRetentionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 通知归档调度：每日 04:10 清理 90 天前通知（独立于其他数据保留任务）。 */
@Slf4j
@Component
public class NotificationRetentionScheduler {

    private final NotificationRetentionService retentionService;
    private final boolean enabled;

    public NotificationRetentionScheduler(NotificationRetentionService retentionService,
                                          @Value("${notification.retention.enabled:true}") boolean enabled) {
        this.retentionService = retentionService;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${notification.retention.cron:0 10 4 * * ?}")
    @net.javacrumbs.shedlock.spring.annotation.SchedulerLock(
            name = "notificationRetentionArchive",
            lockAtMostFor = "PT15M",
            lockAtLeastFor = "PT10S")
    public void archiveExpired() {
        if (!enabled) {
            return;
        }
        try {
            int removed = retentionService.archiveExpired();
            if (removed > 0) {
                log.info("[notification-retention] 已归档并清理 {} 条超过 {} 天的通知",
                        removed, retentionService.retentionDays());
            }
        } catch (RuntimeException e) {
            log.error("[notification-retention] 归档失败：{}", e.getMessage(), e);
        }
    }
}
