package com.aicourse.shared.security;

import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.domain.ExamSessionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 考试会话对象级授权单元测试：直接验证收卷/阅卷/作弊检测等管理操作的归属校验逻辑。
 * 无需数据库与 Spring 上下文，确定性证明：学生一律拒绝、管理员放行、
 * 教师须为会话所属试卷对应课程的授课教师（exam_papers.course_id → courses.teacher_id）。
 */
@ExtendWith(MockitoExtension.class)
class ExamSessionAccessControlTest {

    @Mock
    private ExamSessionService examSessionService;
    @Mock
    private ExamPaperService examPaperService;
    @Mock
    private CourseService courseService;
    @Mock
    private CourseEnrollmentService courseEnrollmentService;
    @Mock
    private AdminScopeGuard adminScopeGuard;

    @InjectMocks
    private ExamSessionAccessControl accessControl;

    private static Authentication auth(Long userId, String role) {
        return new UsernamePasswordAuthenticationToken(userId, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private static ExamSession session(Long id, Long examPaperId, Long studentId) {
        ExamSession s = new ExamSession();
        s.setId(id);
        s.setExamPaperId(examPaperId);
        s.setStudentId(studentId);
        return s;
    }

    private static ExamPaper paper(Long id, Long courseId) {
        ExamPaper p = new ExamPaper();
        p.setId(id);
        p.setCourseId(courseId);
        return p;
    }

    private static Course course(Long id, Long teacherId) {
        Course c = new Course();
        c.setId(id);
        c.setTeacherId(teacherId);
        return c;
    }

    // ===================== 管理权限（force-submit / auto-grade / manual-grade / cheating） =====================

    @Test
    void studentManagesSession_rejected() {
        // 学生角色直接拒绝，不依赖任何查询
        assertThrows(BusinessException.class,
                () -> accessControl.assertManageable(1L, auth(10L, "STUDENT")));
    }

    @Test
    void adminManagesAnySession_ok() {
        // 管理员无需试卷/课程查询直接放行（即使会话存在即可）
        when(examSessionService.getById(1L)).thenReturn(session(1L, 5L, 10L));
        assertDoesNotThrow(() -> accessControl.assertManageable(1L, auth(1L, "ADMIN")));
    }

    @Test
    void teacherManagesOwnCourseSession_ok() {
        when(examSessionService.getById(1L)).thenReturn(session(1L, 5L, 10L));
        when(examPaperService.getById(5L)).thenReturn(paper(5L, 7L));
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        assertDoesNotThrow(() -> accessControl.assertManageable(1L, auth(20L, "TEACHER")));
    }

    @Test
    void teacherManagesOtherTeachersCourseSession_rejected() {
        when(examSessionService.getById(1L)).thenReturn(session(1L, 5L, 10L));
        when(examPaperService.getById(5L)).thenReturn(paper(5L, 7L));
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        assertThrows(BusinessException.class,
                () -> accessControl.assertManageable(1L, auth(21L, "TEACHER")));
    }

    @Test
    void sessionNotFound_rejected() {
        when(examSessionService.getById(1L)).thenReturn(null);
        assertThrows(BusinessException.class,
                () -> accessControl.assertManageable(1L, auth(20L, "TEACHER")));
    }

    // ===================== 开考前置校验（未选课学生不得开考） =====================

    @Test
    void studentEnrolled_canStartExam() {
        when(examPaperService.getById(5L)).thenReturn(paper(5L, 7L));
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        when(courseEnrollmentService.hasApprovedEnrollment(anyLong(), anyLong())).thenReturn(true);
        assertDoesNotThrow(() -> accessControl.assertExamStartable(5L, auth(10L, "STUDENT")));
    }

    @Test
    void studentNotEnrolled_cannotStartExam() {
        when(examPaperService.getById(5L)).thenReturn(paper(5L, 7L));
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        when(courseEnrollmentService.hasApprovedEnrollment(anyLong(), anyLong())).thenReturn(false);
        assertThrows(BusinessException.class,
                () -> accessControl.assertExamStartable(5L, auth(10L, "STUDENT")));
    }

    @Test
    void missingPaperId_rejected() {
        assertThrows(BusinessException.class,
                () -> accessControl.assertExamStartable(null, auth(10L, "STUDENT")));
    }

    @Test
    void teacherStartExam_notBlockedByEnrollmentCheck() {
        // 教师开考不属于业务路径（收卷/阅卷走 force-submit / auto-grade），保持原放行行为不变
        assertDoesNotThrow(() -> accessControl.assertExamStartable(5L, auth(20L, "TEACHER")));
    }

    // ===================== 读权限（报告/结果）不得对教师跨课程放行 =====================

    @Test
    void teacherReadsOwnCourseSession_ok() {
        when(examSessionService.getById(1L)).thenReturn(session(1L, 5L, 10L));
        when(examPaperService.getById(5L)).thenReturn(paper(5L, 7L));
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        assertDoesNotThrow(() -> accessControl.assertReadable(1L, auth(20L, "TEACHER")));
    }

    @Test
    void teacherReadsOtherCourseSession_rejected() {
        when(examSessionService.getById(1L)).thenReturn(session(1L, 5L, 10L));
        when(examPaperService.getById(5L)).thenReturn(paper(5L, 7L));
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        assertThrows(BusinessException.class,
                () -> accessControl.assertReadable(1L, auth(21L, "TEACHER")));
    }

    @Test
    void studentReadsOwnSession_ok() {
        when(examSessionService.getById(1L)).thenReturn(session(1L, 5L, 10L));
        assertDoesNotThrow(() -> accessControl.assertReadable(1L, auth(10L, "STUDENT")));
    }

    @Test
    void adminReadsAnySession_ok() {
        when(examSessionService.getById(1L)).thenReturn(session(1L, 5L, 10L));
        assertDoesNotThrow(() -> accessControl.assertReadable(1L, auth(9L, "ADMIN")));
    }

    @Test
    void collegeAdminReadsOwnCollegeSession_ok() {
        ExamSession session = session(1L, 5L, 10L);
        Course c = course(7L, 20L);
        c.setCollegeId(3L);
        when(examSessionService.getById(1L)).thenReturn(session);
        when(examPaperService.getById(5L)).thenReturn(paper(5L, 7L));
        when(courseService.getById(7L)).thenReturn(c);
        when(adminScopeGuard.isCollegeAdmin()).thenReturn(true);

        assertDoesNotThrow(() -> accessControl.assertReadable(1L, auth(1L, "ADMIN")));
        verify(adminScopeGuard).assertCourseAccess(c);
    }

    @Test
    void collegeAdminReadsOtherCollegeSession_rejected() {
        ExamSession session = session(1L, 5L, 10L);
        Course c = course(7L, 20L);
        c.setCollegeId(3L);
        when(examSessionService.getById(1L)).thenReturn(session);
        when(examPaperService.getById(5L)).thenReturn(paper(5L, 7L));
        when(courseService.getById(7L)).thenReturn(c);
        when(adminScopeGuard.isCollegeAdmin()).thenReturn(true);
        doThrow(new AccessDeniedException("无权访问其他学院的课程"))
                .when(adminScopeGuard).assertCourseAccess(c);

        assertThrows(AccessDeniedException.class,
                () -> accessControl.assertReadable(1L, auth(1L, "ADMIN")));
    }
}
