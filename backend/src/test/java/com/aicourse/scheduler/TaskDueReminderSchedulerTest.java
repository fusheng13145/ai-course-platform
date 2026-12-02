package com.aicourse.scheduler;

import com.aicourse.entity.CourseEnrollment;
import com.aicourse.entity.Submission;
import com.aicourse.service.CourseEnrollmentService;
import com.aicourse.service.NotificationService;
import com.aicourse.service.SubmissionService;
import com.aicourse.service.TaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * T-13：截止提醒的两条硬约束——只提醒未提交、按天去重（Redis 故障不刷屏）。
 * <p>只测纯逻辑与去重标记；「到了时间真的发出去」由实机用例 N-05/N-06 验证。</p>
 */
@ExtendWith(MockitoExtension.class)
class TaskDueReminderSchedulerTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private TaskDueReminderScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new TaskDueReminderScheduler(
                mock(TaskService.class),
                mock(CourseEnrollmentService.class),
                mock(SubmissionService.class),
                mock(NotificationService.class),
                redisTemplate);
        ReflectionTestUtils.setField(scheduler, "enabled", true);
        ReflectionTestUtils.setField(scheduler, "windowHours", 24);
    }

    @Test
    @DisplayName("待提醒名单：已正式提交的学生被排除")
    void pendingStudentIds_excludesSubmitted() {
        List<CourseEnrollment> enrollments = List.of(enrollment(101L), enrollment(102L), enrollment(103L));
        List<Submission> submitted = List.of(submission(101L), submission(103L));

        List<Long> pending = TaskDueReminderScheduler.pendingStudentIds(enrollments, submitted);

        assertEquals(List.of(102L), pending);
    }

    @Test
    @DisplayName("按天去重：当天第一次返回 true，键含任务、学生与日期")
    void markOnce_firstTime_returnsTrue() {
        doReturn(valueOperations).when(redisTemplate).opsForValue();
        doReturn(true).when(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));

        assertTrue(scheduler.markOnce(9L, 102L, "20261201"));

        verify(valueOperations).setIfAbsent(
                org.mockito.ArgumentMatchers.argThat(key -> key.startsWith("remind:task:9:102:")
                        && key.endsWith("20261201")),
                anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("按天去重：当天已标记过则返回 false")
    void markOnce_repeat_returnsFalse() {
        doReturn(valueOperations).when(redisTemplate).opsForValue();
        doReturn(false).when(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));

        assertFalse(scheduler.markOnce(9L, 102L, "20261201"));
    }

    @Test
    @DisplayName("Redis 不可用：返回 false（跳过发送），不抛异常")
    void markOnce_redisDown_returnsFalseQuietly() {
        doReturn(valueOperations).when(redisTemplate).opsForValue();
        doThrow(new RuntimeException("redis down"))
                .when(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));

        assertFalse(scheduler.markOnce(9L, 102L, "20261201"));
    }

    private static CourseEnrollment enrollment(Long studentId) {
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setCourseId(3L);
        enrollment.setStudentId(studentId);
        enrollment.setIsActive(true);
        return enrollment;
    }

    private static Submission submission(Long studentId) {
        Submission submission = new Submission();
        submission.setTaskId(9L);
        submission.setStudentId(studentId);
        return submission;
    }
}
