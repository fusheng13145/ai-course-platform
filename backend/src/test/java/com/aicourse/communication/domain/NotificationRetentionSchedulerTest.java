package com.aicourse.communication.domain;

import com.aicourse.communication.domain.NotificationRetentionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationRetentionSchedulerTest {

    @Mock
    private NotificationRetentionService retentionService;

    @Test
    @DisplayName("开关关闭时不触发归档")
    void archive_skipsWhenDisabled() {
        NotificationRetentionScheduler scheduler = new NotificationRetentionScheduler(retentionService, false);
        scheduler.archiveExpired();
        verifyNoInteractions(retentionService);
    }

    @Test
    @DisplayName("有清理量时读取保留天数并完成归档")
    void archive_logsWhenRemoved() {
        when(retentionService.archiveExpired()).thenReturn(3);
        when(retentionService.retentionDays()).thenReturn(90);
        NotificationRetentionScheduler scheduler = new NotificationRetentionScheduler(retentionService, true);
        scheduler.archiveExpired();
        verify(retentionService).retentionDays();
    }

    @Test
    @DisplayName("无清理量时不再读取保留天数")
    void archive_noopWhenNothingRemoved() {
        when(retentionService.archiveExpired()).thenReturn(0);
        NotificationRetentionScheduler scheduler = new NotificationRetentionScheduler(retentionService, true);
        scheduler.archiveExpired();
        verify(retentionService, never()).retentionDays();
    }

    @Test
    @DisplayName("归档异常被吞掉，不中断调度")
    void archive_swallowsRuntimeException() {
        when(retentionService.archiveExpired()).thenThrow(new IllegalStateException("db down"));
        NotificationRetentionScheduler scheduler = new NotificationRetentionScheduler(retentionService, true);
        assertDoesNotThrow(scheduler::archiveExpired);
        verify(retentionService).archiveExpired();
    }
}
