package com.aicourse.shared.security;

import com.aicourse.course.model.Course;
import com.aicourse.identity.domain.UserService;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 课程教师指派规则（V80 / SC-09 抽出）。
 *
 * <p>主讲指派、协作者授权、负责人移交三处都要回答同一个问题：<b>这个人能不能被指派到这门课？</b>
 * 规则是：账号存在、角色为 TEACHER、且与课程同院（课程学院为空时回退负责人学院）。
 * 抽成独立组件后三处共用一份实现，避免「改了一处漏了两处」。</p>
 */
@Component
public class CourseTeacherPolicy {

    private final UserService userService;

    public CourseTeacherPolicy(UserService userService) {
        this.userService = userService;
    }

    /**
     * 校验目标教师可被指派到该课程。
     *
     * @param roleName 被指派角色名，仅用于错误文案（如「该课程主讲」「协作者」「新负责人」）
     * @return 目标教师账号
     */
    public User assertTeacherInCourseCollege(Course course, Long teacherId, String roleName) {
        User teacher = teacherId == null ? null : userService.getById(teacherId);
        if (teacher == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, roleName + "不存在：" + teacherId);
        }
        if (!RoleConstants.TEACHER.equals(teacher.getRole())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, roleName + "必须是教师账号");
        }
        Long courseCollegeId = course.getCollegeId();
        if (courseCollegeId == null && course.getTeacherId() != null) {
            User owner = userService.getById(course.getTeacherId());
            courseCollegeId = owner == null ? null : owner.getCollegeId();
        }
        if (courseCollegeId == null || !Objects.equals(courseCollegeId, teacher.getCollegeId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只能指派本院教师为" + roleName);
        }
        return teacher;
    }
}