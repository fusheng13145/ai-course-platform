package com.aicourse.course.domain;

import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * T-13：作业截止前提醒。
 *
 * <p>每 30 分钟扫一次「已发布且将在 window-hours 内截止」的任务，对<b>未正式提交</b>的在册学生
 * 发一条站内提醒。三条约束：</p>
 * <ul>
 *   <li><b>只提醒未提交</b>：已有非 DRAFT 提交（含已批改/退回）的学生不再提醒；</li>
 *   <li><b>按天去重</b>：Redis {@code SETNX remind:task:{taskId}:{studentId}:{yyyyMMdd}} + 48h TTL，
 *       同一天多轮扫描只发一次；</li>
 *   <li><b>Redis 不可用则跳过本轮</b>：宁可不提醒，也不重复刷屏——与「失败不伪装成功」的口径一致。</li>
 * </ul>
 */
@Component
public class TaskDueReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(TaskDueReminderScheduler.class);

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final TaskService taskService;
    private final CourseEnrollmentService enrollmentService;
    private final SubmissionService submissionService;
    private final NotificationService notificationService;
    private final StringRedisTemplate redisTemplate;

    @Value("${task.reminder.enabled:true}")
    private boolean enabled;

    @Value("${task.reminder.window-hours:24}")
    private int windowHours;

    public TaskDueReminderScheduler(TaskService taskService,
                                    CourseEnrollmentService enrollmentService,
                                    SubmissionService submissionService,
                                    NotificationService notificationService,
                                    StringRedisTemplate redisTemplate) {
        this.taskService = taskService;
        this.enrollmentService = enrollmentService;
        this.submissionService = submissionService;
        this.notificationService = notificationService;
        this.redisTemplate = redisTemplate;
    }

    /** 每 30 分钟扫描一次；分布式锁保证多实例只有一个节点执行 */
    @Scheduled(fixedDelay = 1_800_000)
    @SchedulerLock(name = "taskDueReminder", lockAtMostFor = "PT25M", lockAtLeastFor = "PT5M")
    public void remindUpcomingTasks() {
        if (!enabled) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime windowEnd = now.plusHours(Math.max(1, windowHours));
        List<Task> tasks = taskService.list(new LambdaQueryWrapper<Task>()
                .eq(Task::getIsPublished, true)
                .isNotNull(Task::getDueDate)
                .gt(Task::getDueDate, now)
                .le(Task::getDueDate, windowEnd));
        if (tasks.isEmpty()) {
            return;
        }
        String day = LocalDate.now().format(DAY);
        for (Task task : tasks) {
            try {
                remindOneTask(task, day);
            } catch (RuntimeException e) {
                log.warn("[TaskDueReminder] 任务 {} 提醒失败，跳过本轮: {}", task.getId(), e.getMessage());
            }
        }
    }

    private void remindOneTask(Task task, String day) {
        if (task.getCourseId() == null) {
            return;
        }
        List<CourseEnrollment> enrollments = enrollmentService.list(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getCourseId, task.getCourseId())
                .eq(CourseEnrollment::getIsActive, true));
        if (enrollments.isEmpty()) {
            return;
        }
        List<Submission> submitted = submissionService.list(new LambdaQueryWrapper<Submission>()
                .select(Submission::getStudentId)
                .eq(Submission::getTaskId, task.getId())
                .ne(Submission::getStatus, SubmissionStatus.DRAFT));

        List<Long> studentIds = pendingStudentIds(enrollments, submitted);
        if (studentIds.isEmpty()) {
            return;
        }

        List<Long> toRemind = new ArrayList<>();
        for (Long studentId : studentIds) {
            if (markOnce(task.getId(), studentId, day)) {
                toRemind.add(studentId);
            }
        }
        if (toRemind.isEmpty()) {
            return;
        }
        notificationService.batchSendNotifications(
                toRemind,
                "作业即将截止",
                "《" + task.getTitle() + "》将于 " + task.getDueDate().toString().replace('T', ' ')
                        + " 截止，你还没有提交。",
                "ASSIGNMENT",
                "TASK_DUE_REMINDER",
                "HIGH",
                "/assignment/" + task.getId(),
                null);
        log.info("[TaskDueReminder] 任务 {} 提醒 {} 人，截止 {}", task.getId(), toRemind.size(), task.getDueDate());
    }

    /**
     * 按天去重：同一天同一学生同一任务只提醒一次。
     * Redis 异常时返回 false（跳过发送），避免故障期间反复刷屏。
     */
    /**
     * 待提醒名单：在册学生 − 已有非 DRAFT 提交的学生。纯函数，便于单测。
     */
    static List<Long> pendingStudentIds(List<CourseEnrollment> enrollments, List<Submission> submitted) {
        Set<Long> ids = enrollments.stream()
                .map(CourseEnrollment::getStudentId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<Long> done = submitted.stream()
                .map(Submission::getStudentId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        ids.removeAll(done);
        return new ArrayList<>(ids);
    }

    boolean markOnce(Long taskId, Long studentId, String day) {
        String key = "remind:task:" + taskId + ":" + studentId + ":" + day;
        try {
            Boolean first = redisTemplate.opsForValue().setIfAbsent(key, "1", Duration.ofHours(48));
            return Boolean.TRUE.equals(first);
        } catch (RuntimeException e) {
            log.warn("[TaskDueReminder] Redis 不可用，跳过本轮去重标记: {}", e.getMessage());
            return false;
        }
    }
}
