package com.aicourse.communication.domain;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * 通知保留策略：90 天前的通知先归档到 {@code notifications_archive}，再删除主表。
 *
 * <p>归档前按用户扣减未读计数，保证增量计数不因清理而漂移；归档与删除同事务，
 * 中途失败整体回滚，不会出现“主表已删、归档没写”的数据丢失。</p>
 */
@Slf4j
@Service
public class NotificationRetentionService {

    private final JdbcTemplate jdbcTemplate;
    private final int retentionDays;

    public NotificationRetentionService(JdbcTemplate jdbcTemplate,
                                        @Value("${notification.retention-days:90}") int retentionDays) {
        this.jdbcTemplate = jdbcTemplate;
        this.retentionDays = Math.max(7, retentionDays);
    }

    @Transactional(rollbackFor = Exception.class)
    public int archiveExpired() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        return archiveBefore(cutoff);
    }

    @Transactional(rollbackFor = Exception.class)
    public int archiveBefore(LocalDateTime cutoff) {
        Timestamp ts = Timestamp.valueOf(cutoff);
        int counterRows = jdbcTemplate.update("""
                UPDATE notification_unread_state s
                JOIN (
                    SELECT user_id, COUNT(*) AS c
                    FROM notifications
                    WHERE created_at < ? AND is_read = 0
                    GROUP BY user_id
                ) t ON t.user_id = s.user_id
                SET s.unread_count = GREATEST(s.unread_count - t.c, 0),
                    s.updated_at = NOW()
                """, ts);
        int archived = jdbcTemplate.update("""
                INSERT INTO notifications_archive
                    (id, user_id, title, content, category, type, is_read, priority, action_url,
                     data, related_id, related_type, dedupe_key, created_at, read_at, archived_at)
                SELECT id, user_id, title, content, category, type, is_read, priority, action_url,
                       data, related_id, related_type, dedupe_key, created_at, read_at, NOW()
                FROM notifications
                WHERE created_at < ?
                """, ts);
        int deleted = jdbcTemplate.update("DELETE FROM notifications WHERE created_at < ?", ts);
        log.info("[notification-retention] 归档完成 cutoff={} counterRows={} archived={} deleted={}",
                cutoff, counterRows, archived, deleted);
        return deleted;
    }

    public int retentionDays() {
        return retentionDays;
    }
}
