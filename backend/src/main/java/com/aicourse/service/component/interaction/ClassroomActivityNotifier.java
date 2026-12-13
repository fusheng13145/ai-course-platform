package com.aicourse.service.component.interaction;

import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.service.NotificationService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 课堂活动发布通知：签到 / 投票 / 抢答发布时，给课程在读学生各发一条站内通知。
 *
 * <p>用 batchSendNotifications 一次查免打扰 + 一次批量插入，不逐人 save；dedupeKey 按
 * 「活动类型 + 活动 ID」生成，重复发布或重试不会重复打扰。通知失败向上抛，由发布事务
 * 回滚活动状态 —— 避免「活动已开始但没人收到」的静默断链。</p>
 */
@Component
public class ClassroomActivityNotifier {

    private static final Logger log = LoggerFactory.getLogger(ClassroomActivityNotifier.class);
    private static final String ENROLLMENT_APPROVED = "APPROVED";

    private final NotificationService notificationService;
    private final CourseEnrollmentMapper enrollmentMapper;
    private final CourseMapper courseMapper;

    public ClassroomActivityNotifier(NotificationService notificationService,
                                     CourseEnrollmentMapper enrollmentMapper,
                                     CourseMapper courseMapper) {
        this.notificationService = notificationService;
        this.enrollmentMapper = enrollmentMapper;
        this.courseMapper = courseMapper;
    }

    /**
     * @param courseId      课程
     * @param activityKind  活动类型（SIGN_IN / VOTE / RUSH，用于 dedupeKey）
     * @param activityId    活动 ID
     * @param activityLabel 通知里的活动名（课堂签到 / 课堂投票 / 课堂抢答）
     * @param title         活动标题/题目
     * @param actionUrl     学生点击后的落点
     */
    public void notifyPublished(Long courseId, String activityKind, Long activityId,
                                String activityLabel, String title, String actionUrl) {
        notifyPublished(courseId, activityKind, activityId, activityLabel, title, actionUrl,
                "CLASSROOM_ACTIVITY", "CLASSROOM_ACTIVITY");
    }

    /**
     * 通用课程受众通知：同一套收件人查询与批量投递，交给调用方指定通知类型与幂等前缀。
     * 分组任务等非课堂活动复用本入口，避免再复制一份选课查询。
     */
    public void notifyPublished(Long courseId, String activityKind, Long activityId,
                                String activityLabel, String title, String actionUrl,
                                String notificationType, String dedupePrefix) {
        List<Long> studentIds = enrollmentMapper.selectList(new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getIsActive, true)
                        .eq(CourseEnrollment::getApprovalStatus, ENROLLMENT_APPROVED))
                .stream()
                .map(CourseEnrollment::getStudentId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (studentIds.isEmpty()) {
            return;
        }
        Course course = courseMapper.selectById(courseId);
        String courseName = course != null && course.getName() != null && !course.getName().isBlank()
                ? course.getName() : "课程" + courseId;
        String safeTitle = title == null || title.isBlank() ? activityLabel : title.trim();
        notificationService.batchSendNotifications(
                studentIds,
                activityLabel + "已开始",
                "《" + courseName + "》" + activityLabel + "：" + safeTitle + "，请尽快参与。",
                "COURSE",
                notificationType,
                "HIGH",
                actionUrl,
                null,
                dedupePrefix + ":" + activityKind + ":" + activityId);
        log.info("[ClassroomActivity] 课程 {} 的 {}({}) 已通知 {} 名学生",
                courseId, activityLabel, activityId, studentIds.size());
    }
}
