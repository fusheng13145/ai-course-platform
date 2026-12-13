package com.aicourse.course.domain;

import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.Submission;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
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
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        for (Class<?> type : List.of(com.aicourse.course.model.Task.class,
                CourseEnrollment.class, Submission.class)) {
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, type);
        }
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

    @Test
    @DisplayName("remindOneTask：无课程/无在册学生/全部已交/Redis 去重失败/正常发送 五条分支")
    void remindOneTask_coversAllEarlyReturnsAndSend() {
        TaskService taskService = mock(TaskService.class);
        CourseEnrollmentService enrollmentService = mock(CourseEnrollmentService.class);
        SubmissionService submissionService = mock(SubmissionService.class);
        NotificationService notificationService = mock(NotificationService.class);
        TaskDueReminderScheduler local = new TaskDueReminderScheduler(taskService, enrollmentService,
                submissionService, notificationService, redisTemplate);
        ReflectionTestUtils.setField(local, "enabled", true);

        com.aicourse.course.model.Task noCourse = task(9L, null);
        ReflectionTestUtils.invokeMethod(local, "remindOneTask", noCourse, "20261201");
        verify(enrollmentService, org.mockito.Mockito.never())
                .list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));

        com.aicourse.course.model.Task task = task(9L, 3L);
        doReturn(List.of()).when(enrollmentService).list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
        ReflectionTestUtils.invokeMethod(local, "remindOneTask", task, "20261201");
        verify(submissionService, org.mockito.Mockito.never())
                .list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));

        doReturn(List.of(enrollment(1L), enrollment(2L))).when(enrollmentService).list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
        doReturn(List.of(submission(1L), submission(2L))).when(submissionService).list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
        ReflectionTestUtils.invokeMethod(local, "remindOneTask", task, "20261201");
        verify(notificationService, org.mockito.Mockito.never())
                .batchSendNotifications(any(), anyString(), anyString(), anyString(),
                        anyString(), anyString(), anyString(), any());

        doReturn(List.of(submission(1L))).when(submissionService).list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
        doReturn(valueOperations).when(redisTemplate).opsForValue();
        doReturn(false).when(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        ReflectionTestUtils.invokeMethod(local, "remindOneTask", task, "20261201");
        verify(notificationService, org.mockito.Mockito.never())
                .batchSendNotifications(any(), anyString(), anyString(), anyString(),
                        anyString(), anyString(), anyString(), any());

        doReturn(true).when(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        ReflectionTestUtils.invokeMethod(local, "remindOneTask", task, "20261201");
        verify(notificationService).batchSendNotifications(org.mockito.ArgumentMatchers.anyList(),
                anyString(), anyString(), anyString(), anyString(), anyString(), anyString(), any());
    }

    private static com.aicourse.course.model.Task task(Long id, Long courseId) {
        com.aicourse.course.model.Task task = new com.aicourse.course.model.Task();
        task.setId(id);
        task.setCourseId(courseId);
        task.setTitle("作业" + id);
        task.setDueDate(java.time.LocalDateTime.now().plusHours(2));
        task.setIsPublished(true);
        return task;
    }

    private static Submission submission(Long studentId) {
        Submission submission = new Submission();
        submission.setTaskId(9L);
        submission.setStudentId(studentId);
        return submission;
    }
}
