package com.aicourse.shared.security;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.security.RoleConstants;
import com.aicourse.course.domain.CourseCollaborationService;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.infrastructure.TeachingClassMapper;
import com.aicourse.course.domain.CourseService;
import com.aicourse.identity.domain.UserService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 教学班访问控制（V14 / B-12-P-08 WP4；V28 三层课程模型）。
 *
 * <p>口径：</p>
 * <ul>
 *     <li>建班 / 改班 / 指定主讲 / 发布：课程负责人或管理员（管理员按学院范围，可代建）；</li>
 *     <li>主讲指派：目标必须是 TEACHER，且其 {@code users.college_id} 与课程所属学院一致（2A）；</li>
 *     <li>名单/成绩：仅该教学班主讲可读；管理员按治理只读放行；同课程其他教学班主讲 403；</li>
 *     <li>V80 / SC-09：课程协作者可只读查看本课程教学班列表（编辑作业/资源需要选择目标教学班），
 *         但不进入名单、成绩与教学班治理。</li>
 * </ul>
 */
@Component
public class TeachingClassAccessControl {

    private final CourseService courseService;
    private final UserService userService;
    private final TeachingClassMapper teachingClassMapper;
    private final AdminScopeGuard adminScopeGuard;
    private final CourseTeacherPolicy courseTeacherPolicy;
    private final CourseCollaborationService collaborationService;

    public TeachingClassAccessControl(CourseService courseService,
                                      UserService userService,
                                      TeachingClassMapper teachingClassMapper,
                                      AdminScopeGuard adminScopeGuard,
                                      CourseTeacherPolicy courseTeacherPolicy,
                                      CourseCollaborationService collaborationService) {
        this.courseService = courseService;
        this.userService = userService;
        this.teachingClassMapper = teachingClassMapper;
        this.adminScopeGuard = adminScopeGuard;
        this.courseTeacherPolicy = courseTeacherPolicy;
        this.collaborationService = collaborationService;
    }

    /**
     * 取课程，不存在时抛 404。
     */
    public Course requireCourse(Long courseId) {
        Course course = courseId == null ? null : courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在：" + courseId);
        }
        return course;
    }

    /**
     * 要求操作人是课程负责人，或按学院范围放行的管理员。
     */
    public Course assertCourseOwner(Long courseId, Long operatorId) {
        Course course = requireCourse(courseId);
        User operator = operatorId == null ? null : userService.getById(operatorId);
        if (operator != null && RoleConstants.ADMIN.equals(operator.getRole())) {
            adminScopeGuard.assertCourseAccess(course);
            return course;
        }
        if (!Objects.equals(course.getTeacherId(), operatorId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只有课程负责人或管理员可管理该课程的教学班");
        }
        return course;
    }

    /**
     * 取教学班，不存在时抛 404。
     */
    public TeachingClass requireTeachingClass(Long teachingClassId) {
        TeachingClass teachingClass = teachingClassId == null ? null : teachingClassMapper.selectById(teachingClassId);
        if (teachingClass == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "教学班不存在：" + teachingClassId);
        }
        return teachingClass;
    }

    /**
     * 要求操作人是该教学班主讲；管理员只读放行。
     */
    public TeachingClass assertTeachingClassLead(Long teachingClassId, Long operatorId) {
        TeachingClass teachingClass = requireTeachingClass(teachingClassId);
        User operator = operatorId == null ? null : userService.getById(operatorId);
        if (operator != null && RoleConstants.ADMIN.equals(operator.getRole())) {
            assertAdminCourseScope(teachingClass);
            return teachingClass;
        }
        if (!Objects.equals(teachingClass.getLeadTeacherId(), operatorId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只有该教学班主讲可查看名单与成绩");
        }
        return teachingClass;
    }

    /**
     * 要求操作人可管理该教学班名单（V14 / WP5）：本班主讲或课程负责人；
     * 管理员治理只读，不代导入/重同步。
     */
    public TeachingClass assertRosterManage(Long teachingClassId, Long operatorId) {
        TeachingClass teachingClass = requireTeachingClass(teachingClassId);
        if (Objects.equals(teachingClass.getLeadTeacherId(), operatorId)) {
            return teachingClass;
        }
        Course course = requireCourse(teachingClass.getCourseId());
        if (!Objects.equals(course.getTeacherId(), operatorId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只有课程负责人或该教学班主讲可管理名单");
        }
        return teachingClass;
    }

    /**
     * 要求操作人可读取该教学班名单来源（V14 / WP5）：管理员治理只读、本班主讲、课程负责人。
     */
    public TeachingClass assertRosterRead(Long teachingClassId, Long operatorId) {
        TeachingClass teachingClass = requireTeachingClass(teachingClassId);
        User operator = operatorId == null ? null : userService.getById(operatorId);
        if (operator != null && RoleConstants.ADMIN.equals(operator.getRole())) {
            assertAdminCourseScope(teachingClass);
            return teachingClass;
        }
        if (Objects.equals(teachingClass.getLeadTeacherId(), operatorId)) {
            return teachingClass;
        }
        Course course = requireCourse(teachingClass.getCourseId());
        if (!Objects.equals(course.getTeacherId(), operatorId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只有课程负责人或该教学班主讲可查看名单来源");
        }
        return teachingClass;
    }

    /**
     * 教学班详情/列表读权限（Q-04：仅本人教学班或课程负责人可见；管理员按学院只读）。
     */
    public TeachingClass assertReadable(Long teachingClassId, Authentication auth) {
        TeachingClass teachingClass = requireTeachingClass(teachingClassId);
        if (isAdmin(auth)) {
            assertAdminCourseScope(teachingClass);
            return teachingClass;
        }
        Long operatorId = principalId(auth);
        if (Objects.equals(teachingClass.getLeadTeacherId(), operatorId)) {
            return teachingClass;
        }
        Course course = requireCourse(teachingClass.getCourseId());
        if (!Objects.equals(course.getTeacherId(), operatorId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只有课程负责人或该教学班主讲可查看教学班");
        }
        return teachingClass;
    }

    /**
     * 课程下教学班列表的读权限：课程负责人、该课程任一教学班主讲、课程协作者（V80 SC-09），
     * 或按学院收口的管理员。
     */
    public Course assertCanViewCourseClasses(Long courseId, Authentication auth) {
        Course course = requireCourse(courseId);
        if (isAdmin(auth)) {
            adminScopeGuard.assertCourseAccess(course);
            return course;
        }
        Long operatorId = principalId(auth);
        if (Objects.equals(course.getTeacherId(), operatorId)) {
            return course;
        }
        Long leadCount = teachingClassMapper.selectCount(new LambdaQueryWrapper<TeachingClass>()
                .eq(TeachingClass::getCourseId, courseId)
                .eq(TeachingClass::getLeadTeacherId, operatorId));
        if (leadCount != null && leadCount > 0) {
            return course;
        }
        if (collaborationService.isCollaborator(courseId, operatorId)) {
            return course;
        }
        throw new BusinessException(ApiCode.FORBIDDEN, "只有课程负责人、本课程教学班主讲或课程协作者可查看教学班");
    }

    /**
     * 是否可见该课程下<b>全部</b>教学班（负责人 / 协作者 / 管理员）；仅教学班主讲只能看本人教学班。
     */
    public boolean canViewAllCourseClasses(Course course, Authentication auth) {
        if (course == null) {
            return false;
        }
        if (isAdmin(auth)) {
            return true;
        }
        Long operatorId = principalId(auth);
        return Objects.equals(course.getTeacherId(), operatorId)
                || collaborationService.isCollaborator(course.getId(), operatorId);
    }

    /**
     * 管理员只读作用域：校级放行；院系管理员只允许本院课程下的教学班。
     */
    private void assertAdminCourseScope(TeachingClass teachingClass) {
        if (!adminScopeGuard.isCollegeAdmin()) {
            return;
        }
        adminScopeGuard.assertCourseAccess(requireCourse(teachingClass.getCourseId()));
    }

    private boolean isAdmin(Authentication auth) {
        return AccessSupport.isAdmin(auth);
    }

    private Long principalId(Authentication auth) {
        return AccessSupport.requirePrincipalId(auth);
    }

    /**
     * 要求目标教师与课程属于同一学院（课程学院为空时回退负责人学院）。
     * 规则本体见 {@link CourseTeacherPolicy}（主讲指派 / 协作者授权 / 负责人移交共用）。
     */
    public User assertLeadTeacherInCourseCollege(Course course, Long teacherId) {
        return courseTeacherPolicy.assertTeacherInCourseCollege(course, teacherId, "该课程主讲");
    }
}
