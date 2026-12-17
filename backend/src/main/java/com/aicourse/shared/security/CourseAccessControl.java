package com.aicourse.shared.security;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.security.RoleConstants;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.course.model.Task;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.infrastructure.TeachingClassMapper;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.course.domain.CourseCollaborationService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 课程内容的对象级授权：课程归属、选课关系与任务读权限。
 * 控制器在进入写操作或读取任务正文前调用，避免只做角色校验造成跨教师/跨课程越权。
 *
 * <p>「能管课程内容」的教师侧身份有三类（V80 / SC-09 起）：课程负责人、本课程教学班主讲、
 * 课程协作者（{@code course_collaborators}，仅内容编辑权，不含治理权）。</p>
 */
@Component
public class CourseAccessControl {

    private final CourseService courseService;
    private final CourseEnrollmentService enrollmentService;
    private final TeachingClassMapper teachingClassMapper;
    private final AdminScopeGuard adminScopeGuard;
    private final CourseCollaborationService collaborationService;

    public CourseAccessControl(CourseService courseService,
                               CourseEnrollmentService enrollmentService,
                               TeachingClassMapper teachingClassMapper,
                               AdminScopeGuard adminScopeGuard,
                               CourseCollaborationService collaborationService) {
        this.courseService = courseService;
        this.enrollmentService = enrollmentService;
        this.teachingClassMapper = teachingClassMapper;
        this.adminScopeGuard = adminScopeGuard;
        this.collaborationService = collaborationService;
    }

    public void assertCanManageCourse(Long courseId, Authentication auth) {
        // 角色判定先于课程查询：学生无论课程是否存在都只得到 403，不泄露课程存在性。
        if (isStudent(auth)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "学生无权管理课程内容");
        }
        Course course = requireCourse(courseId);
        if (isAdmin(auth)) {
            adminScopeGuard.assertCourseAccess(course);
            return;
        }
        if (!principalId(auth).equals(course.getTeacherId())
                && !isCourseSectionLead(course.getId(), principalId(auth))
                && !isCollaborator(course.getId(), principalId(auth))) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作该课程（需为课程负责人、本课程教学班主讲或课程协作者）");
        }
    }

    /**
     * 教学写面：在「能管理课程」之上再判课程是否已结课归档（P1-10）。
     *
     * <p>归档后教师侧新增/修改/删除一律 403，<b>读面继续走 {@link #assertCanManageCourse}</b>——
     * 归档课程仍要能看名单、批阅、导成绩，不能把读一起堵死。</p>
     *
     * <p>学生面（补交、答题）不走本方法：冻结的是教师的教学编排，不是学生的既有任务。</p>
     */
    public void assertCanManageCourseForWrite(Long courseId, Authentication auth) {
        assertCanManageCourse(courseId, auth);
        assertCourseNotArchived(requireCourse(courseId));
    }

    /** 按课程 ID 判归档（课程不存在时不额外报错——存在性由调用方既有校验负责）。 */
    public void assertCourseNotArchivedById(Long courseId) {
        if (courseId == null) {
            return;
        }
        Course course = courseService.getById(courseId);
        assertCourseNotArchived(course);
    }

    /** 课程已结课归档 → 抛 403；读面调用方请勿使用。静态方法：无需注入即可在校验点复用。 */
    public static void assertCourseNotArchived(Course course) {
        if (course != null && course.getCompletedAt() != null) {
            throw new BusinessException(ApiCode.FORBIDDEN,
                    "课程已结课归档，教学写入已冻结；查看、批阅与导出不受影响");
        }
    }

    public void assertCanReadCourse(Long courseId, Authentication auth) {
        Course course = requireCourse(courseId);
        if (isAdmin(auth)) {
            adminScopeGuard.assertCourseAccess(course);
            return;
        }
        Long userId = principalId(auth);
        if (isStudent(auth)) {
            if (!enrollmentService.hasApprovedEnrollment(userId, course.getId())) {
                throw new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程，无权查看课程内容");
            }
            return;
        }
        if (!userId.equals(course.getTeacherId())
                && !isCourseSectionLead(course.getId(), userId)
                && !isCollaborator(course.getId(), userId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权查看该课程内容（需为课程负责人、本课程教学班主讲或课程协作者）");
        }
    }

    /**
     * 是否属于课程受众（课程负责人 / 教学班主讲 / 课程协作者 / 已审批选课学生）。
     * 用于「@提及必须在本课程范围内」，避免跨课程骚扰；管理员不在此列（管理员不是讨论受众）。
     */
    public boolean canAccessCourse(Long courseId, Long userId) {
        if (courseId == null || userId == null) {
            return false;
        }
        Course course = courseService.getById(courseId);
        if (course == null) {
            return false;
        }
        return userId.equals(course.getTeacherId())
                || enrollmentService.hasApprovedEnrollment(userId, courseId)
                || isCourseSectionLead(courseId, userId)
                || isCollaborator(courseId, userId);
    }

    /** 该用户是否是该课程的协作者（V80 / SC-09：内容编辑权，不含负责人治理权）。 */
    public boolean isCollaborator(Long courseId, Long userId) {
        if (courseId == null || userId == null) {
            return false;
        }
        return collaborationService.isCollaborator(courseId, userId);
    }

    /** 该用户作为课程协作者的课程ID集合（V80 / SC-09：用于内容可见范围并集）。 */
    public List<Long> collaboratedCourseIds(Long userId) {
        return collaborationService.collaboratedCourseIds(userId);
    }

    public void assertCanReadTask(Task task, Authentication auth) {
        if (task == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "任务不存在");
        }
        if (isAdmin(auth)) {
            adminScopeGuard.assertCourseAccess(requireCourse(task.getCourseId()));
            return;
        }
        if (isStudent(auth)) {
            boolean published = "PUBLISHED".equals(task.getStatus())
                    || Boolean.TRUE.equals(task.getIsPublished());
            if (!published) {
                throw new BusinessException(ApiCode.FORBIDDEN, "任务尚未发布，无权查看");
            }
            assertCanReadCourse(task.getCourseId(), auth);
            return;
        }
        assertCanManageCourse(task.getCourseId(), auth);
    }

    public List<Long> readableCourseIds(Authentication auth) {
        if (isAdmin(auth)) {
            Long adminCollegeId = adminScopeGuard.currentCollegeFilter();
            if (adminCollegeId == null) {
                return null;
            }
            List<Long> ids = new ArrayList<>(courseService.list(new LambdaQueryWrapper<Course>()
                            .eq(Course::getCollegeId, adminCollegeId))
                    .stream()
                    .map(Course::getId)
                    .filter(Objects::nonNull)
                    .toList());
            List<Long> collegeMembers = adminScopeGuard.currentCollegeUserIds();
            if (collegeMembers != null && !collegeMembers.isEmpty()) {
                courseService.list(new LambdaQueryWrapper<Course>()
                                .isNull(Course::getCollegeId)
                                .in(Course::getTeacherId, collegeMembers))
                        .stream()
                        .map(Course::getId)
                        .filter(Objects::nonNull)
                        .forEach(ids::add);
            }
            return ids.stream().distinct().toList();
        }
        Long userId = principalId(auth);
        if (isStudent(auth)) {
            return enrollmentService.list(new LambdaQueryWrapper<CourseEnrollment>()
                            .eq(CourseEnrollment::getStudentId, userId)
                            .eq(CourseEnrollment::getApprovalStatus, "APPROVED")
                            .eq(CourseEnrollment::getIsActive, true))
                    .stream()
                    .map(CourseEnrollment::getCourseId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
        }
        if (hasRole(auth, RoleConstants.TEACHER)) {
            List<Long> ids = new ArrayList<>(courseService.list(new LambdaQueryWrapper<Course>()
                            .eq(Course::getTeacherId, userId))
                    .stream()
                    .map(Course::getId)
                    .filter(Objects::nonNull)
                    .toList());
            teachingClassMapper.selectList(new LambdaQueryWrapper<TeachingClass>()
                            .eq(TeachingClass::getLeadTeacherId, userId))
                    .stream()
                    .map(TeachingClass::getCourseId)
                    .filter(Objects::nonNull)
                    .forEach(ids::add);
            // V80 / SC-09：协作者与负责人一样可读该课程内容（仅内容面，治理权不随此列扩展）
            ids.addAll(collaborationService.collaboratedCourseIds(userId));
            return ids.stream().distinct().toList();
        }
        return List.of();
    }

    public boolean isStudent(Authentication auth) {
        return AccessSupport.hasRole(auth, RoleConstants.STUDENT);
    }

    /** 教师是否是这门课任一教学班的主讲（V28 多教学班模型）。 */
    private boolean isCourseSectionLead(Long courseId, Long userId) {
        if (courseId == null || userId == null) {
            return false;
        }
        return teachingClassMapper.selectCount(new LambdaQueryWrapper<TeachingClass>()
                .eq(TeachingClass::getCourseId, courseId)
                .eq(TeachingClass::getLeadTeacherId, userId)) > 0;
    }

    private Course requireCourse(Long courseId) {
        if (courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程ID不能为空");
        }
        Course course = courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        return course;
    }

    private boolean isAdmin(Authentication auth) {
        return AccessSupport.isAdmin(auth);
    }

    private boolean hasRole(Authentication auth, String role) {
        return AccessSupport.hasRole(auth, role);
    }

    private Long principalId(Authentication auth) {
        return AccessSupport.requirePrincipalId(auth);
    }
}
