package com.aicourse.shared.security;

import com.aicourse.course.model.Course;
import com.aicourse.identity.domain.UserService;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * {@link CourseTeacherPolicy} 单测（V80 / SC-09）：主讲指派 / 协作者授权 / 负责人移交共用的
 * 「这个人能否被指派到这门课」规则——存在、教师角色、同院（课程学院为空回退负责人学院）。
 */
@ExtendWith(MockitoExtension.class)
class CourseTeacherPolicyTest {

    @Mock
    private UserService userService;

    @InjectMocks
    private CourseTeacherPolicy policy;

    private Course course(Long collegeId, Long teacherId) {
        Course course = new Course();
        course.setId(10L);
        course.setCollegeId(collegeId);
        course.setTeacherId(teacherId);
        return course;
    }

    private User user(long id, String role, Long collegeId) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        user.setCollegeId(collegeId);
        return user;
    }

    @Test
    @DisplayName("目标教师存在、角色为 TEACHER、与课程同院 → 返回该账号")
    void sameCollegeTeacherAccepted() {
        User teacher = user(8L, "TEACHER", 3L);
        when(userService.getById(8L)).thenReturn(teacher);

        User result = policy.assertTeacherInCourseCollege(course(3L, 7L), 8L, "协作者");

        assertSame(teacher, result);
    }

    @Test
    @DisplayName("课程未设学院：回退负责人学院判定同院")
    void nullCourseCollegeFallsBackToOwnerCollege() {
        when(userService.getById(8L)).thenReturn(user(8L, "TEACHER", 3L));
        when(userService.getById(7L)).thenReturn(user(7L, "TEACHER", 3L));

        policy.assertTeacherInCourseCollege(course(null, 7L), 8L, "新负责人");
    }

    @Test
    @DisplayName("目标账号不存在 / 为空：400 且文案含角色名与该 ID")
    void missingTeacherRejected() {
        when(userService.getById(8L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> policy.assertTeacherInCourseCollege(course(3L, 7L), 8L, "协作者"));
        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertTrue(ex.getMessage().equals("协作者不存在：8"));

        BusinessException nullEx = assertThrows(BusinessException.class,
                () -> policy.assertTeacherInCourseCollege(course(3L, 7L), null, "该课程主讲"));
        assertEquals(ApiCode.BAD_REQUEST, nullEx.getCode());
        assertTrue(nullEx.getMessage().contains("不存在"));
    }

    @Test
    @DisplayName("目标账号不是 TEACHER 角色 → 400")
    void nonTeacherRoleRejected() {
        when(userService.getById(8L)).thenReturn(user(8L, "STUDENT", 3L));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> policy.assertTeacherInCourseCollege(course(3L, 7L), 8L, "协作者"));
        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertEquals("协作者必须是教师账号", ex.getMessage());
    }

    @Test
    @DisplayName("不同院 → 403；课程与负责人学院都为空也拒绝（不能把跨院教师指派进来）")
    void otherCollegeRejected() {
        when(userService.getById(8L)).thenReturn(user(8L, "TEACHER", 4L));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> policy.assertTeacherInCourseCollege(course(3L, 7L), 8L, "新负责人"));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
        assertEquals("只能指派本院教师为新负责人", ex.getMessage());

        when(userService.getById(7L)).thenReturn(null);
        BusinessException noCollege = assertThrows(BusinessException.class,
                () -> policy.assertTeacherInCourseCollege(course(null, 7L), 8L, "该课程主讲"));
        assertEquals(ApiCode.FORBIDDEN, noCollege.getCode());
    }
}