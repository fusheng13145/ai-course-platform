package com.aicourse.communication.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 90 天归档：先扣未读、再归档、最后删主表，三步同顺序执行。 */
@ExtendWith(MockitoExtension.class)
class NotificationRetentionServiceTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("归档顺序固定：扣计数 → 写归档表 → 删主表")
    void archiveBefore_runsCounterArchiveDeleteInOrder() {
        when(jdbcTemplate.update(anyString(), any(Timestamp.class))).thenReturn(1);
        NotificationRetentionService service = new NotificationRetentionService(jdbcTemplate, 90);
        LocalDateTime cutoff = LocalDateTime.of(2026, 8, 1, 4, 10);

        assertEquals(1, service.archiveBefore(cutoff));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Timestamp> ts = ArgumentCaptor.forClass(Timestamp.class);
        verify(jdbcTemplate, times(3)).update(sql.capture(), ts.capture());
        assertTrue(sql.getAllValues().get(0).contains("UPDATE notification_unread_state"),
                "必须先扣减未读计数，否则删除后计数漂移");
        assertTrue(sql.getAllValues().get(1).contains("INSERT INTO notifications_archive"),
                "删除前必须先落归档表");
        assertTrue(sql.getAllValues().get(2).startsWith("DELETE FROM notifications"),
                "最后才删主表");
        assertEquals(Timestamp.valueOf(cutoff), ts.getAllValues().get(0));
    }

    @Test
    @DisplayName("保留天数下限 7 天，防止误配 0 天清空通知")
    void retentionDays_hasFloor() {
        NotificationRetentionService service = new NotificationRetentionService(jdbcTemplate, 1);
        assertEquals(7, service.retentionDays());
    }
}
