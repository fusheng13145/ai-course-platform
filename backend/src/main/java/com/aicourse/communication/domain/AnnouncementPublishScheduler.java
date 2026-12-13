package com.aicourse.communication.domain;

import com.aicourse.communication.domain.AnnouncementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 公告定时发布调度器：每分钟领取到点的 SCHEDULED 公告并扇出。 */
@Slf4j
@Component
public class AnnouncementPublishScheduler {

    private final AnnouncementService announcementService;

    public AnnouncementPublishScheduler(AnnouncementService announcementService) {
        this.announcementService = announcementService;
    }

    @Scheduled(fixedDelayString = "${announcement.scheduler.fixed-delay-ms:60000}")
    public void publishDue() {
        try {
            int count = announcementService.publishDueScheduled();
            if (count > 0) {
                log.info("[announcement-scheduler] 已发布 {} 条定时公告", count);
            }
        } catch (RuntimeException e) {
            log.error("[announcement-scheduler] 定时发布失败：{}", e.getMessage(), e);
        }
    }
}
