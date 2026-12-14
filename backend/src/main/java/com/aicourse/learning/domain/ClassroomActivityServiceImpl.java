package com.aicourse.learning.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.learning.model.ClassroomRushActivity;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.learning.infrastructure.ClassroomRushActivityMapper;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.identity.infrastructure.UserMapper;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.learning.domain.ClassroomActivityService;
import com.aicourse.learning.model.ClassroomActivityVOs;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 课堂活动服务实现：抢答与随机选人。
 */
@Service
public class ClassroomActivityServiceImpl
        extends ServiceImpl<ClassroomRushActivityMapper, ClassroomRushActivity>
        implements ClassroomActivityService {

    private static final String ENROLLMENT_APPROVED = "APPROVED";

    private final CourseMapper courseMapper;
    private final CourseEnrollmentMapper enrollmentMapper;
    private final UserMapper userMapper;
    private final com.aicourse.learning.domain.ClassroomActivityNotifier activityNotifier;

    public ClassroomActivityServiceImpl(CourseMapper courseMapper,
                                        CourseEnrollmentMapper enrollmentMapper,
                                        UserMapper userMapper,
                                        com.aicourse.learning.domain.ClassroomActivityNotifier activityNotifier) {
        this.courseMapper = courseMapper;
        this.enrollmentMapper = enrollmentMapper;
        this.userMapper = userMapper;
        this.activityNotifier = activityNotifier;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ClassroomActivityVOs.RushVO createRush(Long courseId, String question, Long userId,
                                                  Authentication auth) {
        assertCourseOwner(courseId, userId, auth);
        ClassroomRushActivity activity = new ClassroomRushActivity();
        activity.setCourseId(courseId);
        activity.setCreatorId(userId);
        activity.setQuestion(question == null ? null : question.trim());
        activity.setStatus(ClassroomRushActivity.STATUS_OPEN);
        activity.setCreatedAt(LocalDateTime.now());
        this.save(activity);
        activityNotifier.notifyPublished(courseId, "RUSH", activity.getId(),
                "课堂抢答", activity.getQuestion(), "/student/courses/" + courseId + "/activities");
        return toVO(activity);
    }

    @Override
    public List<ClassroomActivityVOs.RushVO> listRushByCourse(Long courseId, Long userId,
                                                             Authentication auth) {
        assertCourseOwner(courseId, userId, auth);
        return toVOList(this.list(new LambdaQueryWrapper<ClassroomRushActivity>()
                .eq(ClassroomRushActivity::getCourseId, courseId)
                .orderByDesc(ClassroomRushActivity::getCreatedAt)));
    }

    @Override
    public List<ClassroomActivityVOs.RushVO> listRushForStudent(Long courseId, Long userId) {
        assertStudentEnrolled(courseId, userId);
        return toVOList(this.list(new LambdaQueryWrapper<ClassroomRushActivity>()
                .eq(ClassroomRushActivity::getCourseId, courseId)
                .orderByDesc(ClassroomRushActivity::getCreatedAt)));
    }

    @Override
    public ClassroomActivityVOs.RushVO buzz(Long id, Long userId) {
        // 故意不加事务：MySQL REPEATABLE READ 下先 SELECT 再 UPDATE 会把快照钉在抢答前，
        // 抢答失败者回读仍看到「无人抢到」。条件更新本身已保证唯一胜者，回读用自动提交读最新值。
        ClassroomRushActivity activity = this.getById(id);
        if (activity == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "抢答活动不存在");
        }
        assertStudentEnrolled(activity.getCourseId(), userId);
        if (!ClassroomRushActivity.STATUS_OPEN.equals(activity.getStatus())) {
            throw new BusinessException("抢答已结束");
        }
        // 条件更新是唯一的胜负判定点：影响行数为 1 才是胜者，为 0 说明已被别人抢到。
        this.baseMapper.claim(id, userId);
        return toVO(this.getById(id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ClassroomActivityVOs.RushVO closeRush(Long id, Long userId, Authentication auth) {
        ClassroomRushActivity activity = this.getById(id);
        if (activity == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "抢答活动不存在");
        }
        assertCourseOwner(activity.getCourseId(), userId, auth);
        if (ClassroomRushActivity.STATUS_CLOSED.equals(activity.getStatus())) {
            throw new BusinessException("抢答已结束");
        }
        activity.setStatus(ClassroomRushActivity.STATUS_CLOSED);
        activity.setClosedAt(LocalDateTime.now());
        this.updateById(activity);
        return toVO(activity);
    }

    @Override
    public ClassroomActivityVOs.RandomStudentVO pickRandomStudent(Long courseId, Long userId,
                                                                  Authentication auth) {
        assertCourseOwner(courseId, userId, auth);
        List<CourseEnrollment> enrollments = enrollmentMapper.selectList(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getIsActive, true)
                        .eq(CourseEnrollment::getApprovalStatus, ENROLLMENT_APPROVED));
        if (enrollments == null || enrollments.isEmpty()) {
            throw new BusinessException("课程暂无在读学生");
        }
        CourseEnrollment picked = enrollments.get(
                ThreadLocalRandom.current().nextInt(enrollments.size()));
        User student = userMapper.selectById(picked.getStudentId());
        ClassroomActivityVOs.RandomStudentVO vo = new ClassroomActivityVOs.RandomStudentVO();
        vo.setStudentId(picked.getStudentId());
        if (student != null) {
            vo.setName(displayName(student));
            vo.setUsername(student.getUsername());
            vo.setStudentNo(student.getStudentId());
        }
        return vo;
    }

    // ===================== 私有辅助 =====================

    private List<ClassroomActivityVOs.RushVO> toVOList(List<ClassroomRushActivity> activities) {
        List<ClassroomActivityVOs.RushVO> rows = ClassroomActivityVOs.RushVO.from(activities);
        Map<Long, String> names = namesOf(activities.stream()
                .map(ClassroomRushActivity::getWinnerId)
                .filter(java.util.Objects::nonNull)
                .toList());
        rows.forEach(row -> row.setWinnerName(names.get(row.getWinnerId())));
        return rows;
    }

    private ClassroomActivityVOs.RushVO toVO(ClassroomRushActivity activity) {
        ClassroomActivityVOs.RushVO vo = ClassroomActivityVOs.RushVO.from(activity);
        if (vo != null && activity.getWinnerId() != null) {
            vo.setWinnerName(namesOf(List.of(activity.getWinnerId())).get(activity.getWinnerId()));
        }
        return vo;
    }

    private Map<Long, String> namesOf(Collection<Long> userIds) {
        Map<Long, String> names = new HashMap<>();
        if (userIds == null || userIds.isEmpty()) {
            return names;
        }
        List<User> users = userMapper.selectBatchIds(userIds);
        if (users != null) {
            users.forEach(user -> names.put(user.getId(), displayName(user)));
        }
        return names;
    }

    private String displayName(User user) {
        return user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : user.getUsername();
    }

    private void assertCourseOwner(Long courseId, Long userId, Authentication auth) {
        Course course = courseMapper.selectById(courseId);
        if (course == null) {
            throw new BusinessException("课程不存在");
        }
        boolean isAdmin = AccessSupport.isAdmin(auth);
        if (!isAdmin && !userId.equals(course.getTeacherId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作该课程");
        }
    }

    private void assertStudentEnrolled(Long courseId, Long userId) {
        long count = enrollmentMapper.selectCount(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getCourseId, courseId)
                .eq(CourseEnrollment::getStudentId, userId)
                .eq(CourseEnrollment::getIsActive, true));
        if (count == 0) {
            throw new BusinessException(ApiCode.FORBIDDEN, "未选该课程，无法参与课堂活动");
        }
    }
}
