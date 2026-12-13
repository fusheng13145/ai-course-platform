package com.aicourse.course.domain;

import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.communication.domain.NotificationService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 任务点未完成提醒（学习通「任务点提醒」的对位实现）。
 *
 * <p>每 6 小时扫一次「已发布的章节任务点」，对<b>在读且审批通过</b>、仍有未完成任务点的学生发一条站内提醒，
 * 点击直达该课程。四条约束：</p>
 * <ul>
 *   <li><b>只提醒未完成</b>：按 {@code chapter_item_progress} 的完成态算差额，已完成全部任务点的学生不打扰；</li>
 *   <li><b>每课程每天最多一条</b>：幂等键 {@code TASK_POINT_REMIND:{courseId}:{yyyyMMdd}} 由通知表去重，
 *       与任务截止提醒（Redis 去重）不同，这里不需要额外缓存；</li>
 *   <li><b>受众与成绩/公告一致</b>：{@code is_active=1} 且 {@code approval_status=APPROVED}；</li>
 *   <li><b>单课失败不拖垮整轮</b>：每门课独立 try/catch，异常只记 warn。</li>
 * </ul>
 */
@Component
public class TaskPointReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(TaskPointReminderScheduler.class);

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final ChapterItemMapper itemMapper;
    private final ChapterItemProgressMapper progressMapper;
    private final CourseEnrollmentService enrollmentService;
    private final CourseMapper courseMapper;
    private final NotificationService notificationService;

    @Value("${task-point.reminder.enabled:true}")
    private boolean enabled;

    public TaskPointReminderScheduler(ChapterItemMapper itemMapper,
                                      ChapterItemProgressMapper progressMapper,
                                      CourseEnrollmentService enrollmentService,
                                      CourseMapper courseMapper,
                                      NotificationService notificationService) {
        this.itemMapper = itemMapper;
        this.progressMapper = progressMapper;
        this.enrollmentService = enrollmentService;
        this.courseMapper = courseMapper;
        this.notificationService = notificationService;
    }

    /** 每 6 小时扫描一次；分布式锁保证多实例只有一个节点执行。 */
    @Scheduled(fixedDelay = 21_600_000)
    @SchedulerLock(name = "taskPointReminder", lockAtMostFor = "PT5H", lockAtLeastFor = "PT30M")
    public void remindUnfinishedTaskPoints() {
        if (!enabled) {
            return;
        }
        List<ChapterItem> items = itemMapper.selectList(new LambdaQueryWrapper<ChapterItem>()
                .eq(ChapterItem::getIsTaskPoint, true)
                .eq(ChapterItem::getIsPublished, true));
        if (items == null || items.isEmpty()) {
            return;
        }
        Map<Long, List<ChapterItem>> byCourse = items.stream()
                .filter(item -> item.getCourseId() != null)
                .collect(Collectors.groupingBy(ChapterItem::getCourseId));
        String day = LocalDate.now().format(DAY);
        for (Map.Entry<Long, List<ChapterItem>> entry : byCourse.entrySet()) {
            try {
                remindOneCourse(entry.getKey(), entry.getValue(), day);
            } catch (RuntimeException e) {
                log.warn("[TaskPointReminder] 课程 {} 提醒失败，跳过本轮: {}", entry.getKey(), e.getMessage());
            }
        }
    }

    private void remindOneCourse(Long courseId, List<ChapterItem> items, String day) {
        List<CourseEnrollment> enrollments = enrollmentService.list(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getCourseId, courseId)
                .eq(CourseEnrollment::getIsActive, true)
                .eq(CourseEnrollment::getApprovalStatus, "APPROVED"));
        if (enrollments == null || enrollments.isEmpty()) {
            return;
        }
        Set<Long> studentIds = enrollments.stream()
                .map(CourseEnrollment::getStudentId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (studentIds.isEmpty()) {
            return;
        }

        List<Long> itemIds = items.stream().map(ChapterItem::getId).filter(Objects::nonNull).toList();
        if (itemIds.isEmpty()) {
            return;
        }
        Map<Long, Long> doneByStudent = completedCounts(courseId, itemIds, studentIds);
        int total = itemIds.size();

        Course course = courseMapper.selectById(courseId);
        String courseName = course != null && course.getName() != null && !course.getName().isBlank()
                ? course.getName() : "课程" + courseId;
        String actionUrl = "/student/courses/" + courseId;
        String dedupeKey = "TASK_POINT_REMIND:" + courseId + ":" + day;

        int sent = 0;
        for (Long studentId : studentIds) {
            long done = doneByStudent.getOrDefault(studentId, 0L);
            long unfinished = total - done;
            if (unfinished <= 0) {
                continue;
            }
            notificationService.sendNotification(
                    studentId,
                    "任务点未完成",
                    "《" + courseName + "》还有 " + unfinished + " 个任务点未完成，去课程继续学习。",
                    "COURSE",
                    "TASK_POINT_REMINDER",
                    "MEDIUM",
                    actionUrl,
                    null,
                    courseId,
                    "COURSE",
                    dedupeKey);
            sent++;
        }
        if (sent > 0) {
            log.info("[TaskPointReminder] 课程 {} 提醒 {} 人（任务点 {} 个）", courseId, sent, total);
        }
    }

    /** 每名学生在给定任务点里的已完成数（只查完成态，不清点明细）。 */
    private Map<Long, Long> completedCounts(Long courseId, List<Long> itemIds, Set<Long> studentIds) {
        List<ChapterItemProgress> rows = progressMapper.selectList(new LambdaQueryWrapper<ChapterItemProgress>()
                .select(ChapterItemProgress::getStudentId)
                .eq(ChapterItemProgress::getCourseId, courseId)
                .eq(ChapterItemProgress::getCompleted, true)
                .in(ChapterItemProgress::getItemId, itemIds));
        Map<Long, Long> counts = new HashMap<>();
        if (rows == null) {
            return counts;
        }
        for (ChapterItemProgress row : rows) {
            if (row != null && row.getStudentId() != null && studentIds.contains(row.getStudentId())) {
                counts.merge(row.getStudentId(), 1L, Long::sum);
            }
        }
        return counts;
    }
}
