package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.course.model.ChapterItemCompletionDetailVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 章节任务点完成明细（教师侧名单与导出）。
 *
 * <p>名单口径与 {@link ChapterOutlineComponent#approvedStudentCount(Long)} 一致：只取
 * {@code course_enrollments is_active=1 AND approval_status='APPROVED'} 的在读学生，退课与待审批
 * 不出现。完成态只认 {@code chapter_item_progress.completed}；没有进度行的人按“未开始”计入名单，
 * 有效秒与时间输出 0 / 空，不把缺失当成功。</p>
 */
@Component
public class ChapterItemCompletionComponent {

    private static final String STATUS_COMPLETED = ChapterItemCompletionDetailVO.STATUS_COMPLETED;
    private static final String STATUS_IN_PROGRESS = ChapterItemCompletionDetailVO.STATUS_IN_PROGRESS;
    private static final String STATUS_NOT_STARTED = ChapterItemCompletionDetailVO.STATUS_NOT_STARTED;

    private final ChapterItemMapper itemMapper;
    private final ChapterItemProgressMapper progressMapper;
    private final CourseEnrollmentService enrollmentService;
    private final UserService userService;
    private final CourseAccessControl courseAccessControl;

    public ChapterItemCompletionComponent(ChapterItemMapper itemMapper,
                                         ChapterItemProgressMapper progressMapper,
                                         CourseEnrollmentService enrollmentService,
                                         UserService userService,
                                         CourseAccessControl courseAccessControl) {
        this.itemMapper = itemMapper;
        this.progressMapper = progressMapper;
        this.enrollmentService = enrollmentService;
        this.userService = userService;
        this.courseAccessControl = courseAccessControl;
    }

    /**
     * 任务点完成明细；状态筛选仅影响 {@code rows}，汇总数字保持全班口径。
     *
     * @param status 空 / ALL / COMPLETED / IN_PROGRESS / NOT_STARTED
     */
    @Transactional(readOnly = true)
    public ChapterItemCompletionDetailVO detail(Long itemId, String status, Authentication auth) {
        ChapterItem item = itemId == null ? null : itemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "任务点不存在");
        }
        if (item.getCourseId() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "任务点未关联课程");
        }
        // 归档后仍允许查看与导出，这里只用读权限
        courseAccessControl.assertCanManageCourse(item.getCourseId(), auth);
        String wanted = normalizeStatus(status);

        Map<Long, ChapterItemProgress> progressByStudent = new HashMap<>();
        for (ChapterItemProgress progress : progressMapper.selectList(
                new LambdaQueryWrapper<ChapterItemProgress>()
                        .eq(ChapterItemProgress::getItemId, item.getId()))) {
            if (progress.getStudentId() != null) {
                progressByStudent.put(progress.getStudentId(), progress);
            }
        }

        List<User> roster = approvedRoster(item.getCourseId());
        List<ChapterItemCompletionDetailVO.Row> rows = new ArrayList<>();
        long completed = 0;
        long inProgress = 0;
        for (User student : roster) {
            ChapterItemProgress progress = progressByStudent.get(student.getId());
            boolean done = progress != null && Boolean.TRUE.equals(progress.getCompleted());
            String state = done ? STATUS_COMPLETED
                    : (progress != null ? STATUS_IN_PROGRESS : STATUS_NOT_STARTED);
            if (done) {
                completed++;
            } else if (progress != null) {
                inProgress++;
            }
            if (wanted != null && !wanted.equals(state)) {
                continue;
            }
            rows.add(new ChapterItemCompletionDetailVO.Row(student.getId(),
                    studentNoOf(student),
                    displayNameOf(student),
                    state,
                    effectiveSeconds(item.getItemType(), progress),
                    progress == null ? null : progress.getUpdatedAt(),
                    done ? progress.getCompletedAt() : null));
        }
        long studentCount = roster.size();
        return new ChapterItemCompletionDetailVO(studentCount, completed, inProgress, rows);
    }

    private List<User> approvedRoster(Long courseId) {
        List<CourseEnrollment> enrollments = enrollmentService.list(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getIsActive, true)
                        .eq(CourseEnrollment::getApprovalStatus, "APPROVED"));
        Set<Long> studentIds = new LinkedHashSet<>();
        for (CourseEnrollment enrollment : enrollments) {
            if (enrollment.getStudentId() != null) {
                studentIds.add(enrollment.getStudentId());
            }
        }
        if (studentIds.isEmpty()) {
            return List.of();
        }
        return userService.listByIds(studentIds).stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(this::studentNoOf)
                        .thenComparing(this::displayNameOf))
                .toList();
    }

    private int effectiveSeconds(String itemType, ChapterItemProgress progress) {
        if (progress == null) {
            return 0;
        }
        Integer value = "VIDEO".equals(itemType) ? progress.getWatchedSeconds() : progress.getDwellSeconds();
        return value == null ? 0 : Math.max(value, 0);
    }

    private String studentNoOf(User user) {
        if (user.getStudentId() != null && !user.getStudentId().isBlank()) {
            return user.getStudentId();
        }
        return user.getUsername() == null ? "" : user.getUsername();
    }

    private String displayNameOf(User user) {
        if (user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName();
        }
        return user.getUsername() == null ? "" : user.getUsername();
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status.trim())) {
            return null;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case STATUS_COMPLETED, STATUS_IN_PROGRESS, STATUS_NOT_STARTED -> normalized;
            default -> throw new BusinessException(ApiCode.BAD_REQUEST, "未知的完成状态：" + status);
        };
    }
}
