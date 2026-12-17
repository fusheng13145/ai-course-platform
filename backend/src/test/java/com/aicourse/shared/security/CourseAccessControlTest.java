package com.aicourse.shared.security;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseAccessControlTest {

    @Mock
    private CourseService courseService;
    @Mock
    private CourseEnrollmentService enrollmentService;
    @Mock
    private com.aicourse.enrollment.infrastructure.TeachingClassMapper teachingClassMapper;
    @Mock
    private AdminScopeGuard adminScopeGuard;
    @Mock
    private com.aicourse.course.domain.CourseCollaborationService collaborationService;
    @InjectMocks
    private CourseAccessControl accessControl;

    private Authentication auth(long userId, String... roles) {
        return new UsernamePasswordAuthenticationToken(
                userId,
                null,
                java.util.Arrays.stream(roles).map(r -> new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    private Course course(long id, long teacherId) {
        Course course = new Course();
        course.setId(id);
        course.setTeacherId(teacherId);
        return course;
    }

    private Task task(long courseId, String status) {
        Task task = new Task();
        task.setId(1L);
        task.setCourseId(courseId);
        task.setStatus(status);
        return task;
    }

    private CourseEnrollment enrollment(long courseId) {
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setCourseId(courseId);
        return enrollment;
    }

    // ---------- A-1：管理员不再无条件放行 ----------

    @Test
    void school_admin_can_manage_any_existing_course() {
        when(courseService.getById(99L)).thenReturn(course(99L, 7L));
        accessControl.assertCanManageCourse(99L, auth(1L, "ADMIN"));
    }

    @Test
    void admin_on_missing_course_now_fails_fast() {
        when(courseService.getById(98L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourse(98L, auth(1L, "ADMIN")));
        assertEquals(ApiCode.NOT_FOUND, ex.getCode());
    }

    @Test
    void admin_on_null_course_id_is_bad_request() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourse(null, auth(1L, "ADMIN")));
        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
    }

    @Test
    void college_admin_cannot_manage_course_of_other_college() {
        when(courseService.getById(5L)).thenReturn(course(5L, 7L));
        doThrow(new AccessDeniedException("无权访问其他学院的课程"))
                .when(adminScopeGuard).assertCourseAccess(any(Course.class));
        assertThrows(AccessDeniedException.class,
                () -> accessControl.assertCanManageCourse(5L, auth(1L, "ADMIN")));
    }

    @Test
    void college_admin_cannot_read_course_of_other_college() {
        when(courseService.getById(5L)).thenReturn(course(5L, 7L));
        doThrow(new AccessDeniedException("无权访问其他学院的课程"))
                .when(adminScopeGuard).assertCourseAccess(any(Course.class));
        assertThrows(AccessDeniedException.class,
                () -> accessControl.assertCanReadCourse(5L, auth(1L, "ADMIN")));
    }

    @Test
    void college_admin_cannot_read_task_of_other_college() {
        when(courseService.getById(5L)).thenReturn(course(5L, 7L));
        doThrow(new AccessDeniedException("无权访问其他学院的课程"))
                .when(adminScopeGuard).assertCourseAccess(any(Course.class));
        assertThrows(AccessDeniedException.class,
                () -> accessControl.assertCanReadTask(task(5L, "PUBLISHED"), auth(1L, "ADMIN")));
    }

    @Test
    void college_admin_readable_course_ids_are_scoped_to_own_college() {
        when(adminScopeGuard.currentCollegeFilter()).thenReturn(3L);
        when(adminScopeGuard.currentCollegeUserIds()).thenReturn(List.of(7L));
        when(courseService.list(any(Wrapper.class))).thenReturn(List.of(course(1L, 7L)));
        assertEquals(List.of(1L), accessControl.readableCourseIds(auth(1L, "ADMIN")));
    }

    @Test
    void school_admin_readable_course_ids_is_null_meaning_global() {
        when(adminScopeGuard.currentCollegeFilter()).thenReturn(null);
        assertNull(accessControl.readableCourseIds(auth(1L, "ADMIN")));
    }

    // ---------- 教师 / 学生原有语义不变 ----------

    @Test
    void owning_teacher_can_manage_course() {
        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        accessControl.assertCanManageCourse(1L, auth(7L, "TEACHER"));
    }

    @Test
    void other_teacher_cannot_manage_course() {
        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourse(1L, auth(8L, "TEACHER")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
    }

    @Test
    void student_cannot_manage_course() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourse(1L, auth(9L, "STUDENT")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
    }

    @Test
    void teacher_cannot_manage_null_or_missing_course() {
        BusinessException nullEx = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourse(null, auth(7L, "TEACHER")));
        assertEquals(ApiCode.BAD_REQUEST, nullEx.getCode());

        when(courseService.getById(2L)).thenReturn(null);
        BusinessException missingEx = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourse(2L, auth(7L, "TEACHER")));
        assertEquals(ApiCode.NOT_FOUND, missingEx.getCode());
    }

    @Test
    void approved_student_can_read_course_but_unenrolled_student_cannot() {
        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        when(enrollmentService.hasApprovedEnrollment(9L, 1L)).thenReturn(true);
        accessControl.assertCanReadCourse(1L, auth(9L, "STUDENT"));

        when(enrollmentService.hasApprovedEnrollment(10L, 1L)).thenReturn(false);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanReadCourse(1L, auth(10L, "STUDENT")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
    }

    @Test
    void teacher_can_read_own_course_but_not_other_teacher_course() {
        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        accessControl.assertCanReadCourse(1L, auth(7L, "TEACHER"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanReadCourse(1L, auth(8L, "TEACHER")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
    }

    @Test
    void student_can_read_published_task_only_when_enrolled() {
        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        when(enrollmentService.hasApprovedEnrollment(9L, 1L)).thenReturn(true);
        accessControl.assertCanReadTask(task(1L, "PUBLISHED"), auth(9L, "STUDENT"));

        BusinessException draftEx = assertThrows(BusinessException.class,
                () -> accessControl.assertCanReadTask(task(1L, "DRAFT"), auth(9L, "STUDENT")));
        assertEquals(ApiCode.FORBIDDEN, draftEx.getCode());
    }

    @Test
    void readable_course_ids_follow_role_scope() {
        when(courseService.list(any(Wrapper.class))).thenReturn(List.of(course(1L, 7L), course(2L, 7L)));
        assertEquals(List.of(1L, 2L), accessControl.readableCourseIds(auth(7L, "TEACHER")));

        when(enrollmentService.list(any(Wrapper.class)))
                .thenReturn(List.of(enrollment(1L), enrollment(3L)));
        assertEquals(List.of(1L, 3L), accessControl.readableCourseIds(auth(9L, "STUDENT")));
    }

    @Test
    void assertCanReadTask_coversNullAndAdminScopedTask() {
        BusinessException nullEx = assertThrows(BusinessException.class,
                () -> accessControl.assertCanReadTask(null, auth(1L, "TEACHER")));
        assertEquals(ApiCode.NOT_FOUND, nullEx.getCode());

        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        accessControl.assertCanReadTask(task(1L, "PUBLISHED"), auth(1L, "ADMIN"));
        org.mockito.Mockito.verify(adminScopeGuard).assertCourseAccess(org.mockito.ArgumentMatchers.any(Course.class));

        // 教师本人课程：走 assertCanManageCourse，覆盖任务可读的教师分支
        accessControl.assertCanReadTask(task(1L, "PUBLISHED"), auth(7L, "TEACHER"));

        // 管理员读课程：assertCanReadCourse 的 admin 作用域校验分支
        accessControl.assertCanReadCourse(1L, auth(1L, "ADMIN"));
    }

    @Test
    void canAccessCourse_covers_null_missing_teacher_enrollment_and_sectionLead() {
        assertFalse(accessControl.canAccessCourse(null, 9L));
        assertFalse(accessControl.canAccessCourse(1L, null));
        assertFalse(accessControl.canAccessCourse(null, null));

        when(courseService.getById(2L)).thenReturn(null);
        assertFalse(accessControl.canAccessCourse(2L, 9L));

        when(courseService.getById(1L)).thenReturn(course(1L, 9L));
        assertTrue(accessControl.canAccessCourse(1L, 9L));

        when(courseService.getById(3L)).thenReturn(course(3L, 7L));
        when(enrollmentService.hasApprovedEnrollment(9L, 3L)).thenReturn(true);
        assertTrue(accessControl.canAccessCourse(3L, 9L));

        when(enrollmentService.hasApprovedEnrollment(9L, 3L)).thenReturn(false);
        when(teachingClassMapper.selectCount(any(Wrapper.class))).thenReturn(1L);
        assertTrue(accessControl.canAccessCourse(3L, 9L));

        when(teachingClassMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        assertFalse(accessControl.canAccessCourse(3L, 9L));
    }

    // ---------- P1-10：结课归档后只冻结教师侧写入，读面照旧 ----------

    @Test
    void archived_course_rejects_teacher_write() {
        Course archived = course(30L, 9L);
        archived.setCompletedAt(java.time.LocalDateTime.now());
        when(courseService.getById(30L)).thenReturn(archived);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourseForWrite(30L, auth(9L, "TEACHER")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
        assertTrue(ex.getMessage().contains("结课归档"));
    }

    @Test
    void archived_course_still_allows_teacher_read() {
        Course archived = course(30L, 9L);
        archived.setCompletedAt(java.time.LocalDateTime.now());
        when(courseService.getById(30L)).thenReturn(archived);

        // 读面用的是 assertCanManageCourse：归档后教师仍要能看名单、导成绩
        accessControl.assertCanManageCourse(30L, auth(9L, "TEACHER"));
    }

    @Test
    void active_course_allows_teacher_write() {
        when(courseService.getById(31L)).thenReturn(course(31L, 9L));
        accessControl.assertCanManageCourseForWrite(31L, auth(9L, "TEACHER"));
    }

    @Test
    void archived_course_still_rejects_student_before_archive_check() {
        // 学生判定先于课程查询：连 courseService 都不该被调，所以这里不 stub
        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourseForWrite(30L, auth(9L, "STUDENT")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
        assertTrue(ex.getMessage().contains("学生无权管理课程内容"));
        org.mockito.Mockito.verifyNoInteractions(courseService);
    }

    @Test
    void static_archive_guard_ignores_missing_course() {
        CourseAccessControl.assertCourseNotArchived(null);
        accessControl.assertCourseNotArchivedById(null);
    }

    // ---------- V80 / SC-09：课程协作者（内容编辑面） ----------

    @Test
    void collaborator_can_manage_and_read_course_content() {
        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        when(collaborationService.isCollaborator(1L, 8L)).thenReturn(true);

        accessControl.assertCanManageCourse(1L, auth(8L, "TEACHER"));
        accessControl.assertCanManageCourseForWrite(1L, auth(8L, "TEACHER"));
        accessControl.assertCanReadCourse(1L, auth(8L, "TEACHER"));
        assertTrue(accessControl.canAccessCourse(1L, 8L));
    }

    @Test
    void collaborator_flag_only_applies_to_listed_course() {
        when(courseService.getById(1L)).thenReturn(course(1L, 7L));
        when(collaborationService.isCollaborator(1L, 8L)).thenReturn(false);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> accessControl.assertCanManageCourse(1L, auth(8L, "TEACHER")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
    }

    @Test
    void readable_course_ids_include_collaborated_courses_for_teacher() {
        when(courseService.list(any(Wrapper.class))).thenReturn(List.of(course(1L, 7L)));
        when(collaborationService.collaboratedCourseIds(7L)).thenReturn(List.of(5L));
        assertEquals(List.of(1L, 5L), accessControl.readableCourseIds(auth(7L, "TEACHER")));
    }

    @Test
    void isCollaborator_handles_null_arguments_and_delegates() {
        assertFalse(accessControl.isCollaborator(null, 8L));
        assertFalse(accessControl.isCollaborator(1L, null));
        when(collaborationService.isCollaborator(1L, 8L)).thenReturn(true);
        assertTrue(accessControl.isCollaborator(1L, 8L));
    }
}
