package com.aicourse.shared.security;

import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.course.infrastructure.TaskTeachingClassMapper;
import com.aicourse.assessment.domain.SubmissionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 对象级授权单元测试：直接验证 IDOR / 水平越权修复逻辑。
 * 无需数据库与 Spring 上下文，确定性证明归属校验行为。
 */
@ExtendWith(MockitoExtension.class)
class SubmissionAccessControlTest {

    @Mock
    private SubmissionService submissionService;
    @Mock
    private TaskMapper taskMapper;
    @Mock
    private CourseMapper courseMapper;
    @Mock
    private CourseAccessControl courseAccessControl;
    @Mock
    private ActivityVisibilityGuard activityVisibilityGuard;
    @Mock
    private TaskTeachingClassMapper taskTeachingClassMapper;

    @InjectMocks
    private SubmissionAccessControl accessControl;

    private static Authentication auth(Long userId, String role) {
        return new UsernamePasswordAuthenticationToken(userId, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private static Submission submission(Long id, Long studentId, Long taskId) {
        Submission s = new Submission();
        s.setId(id);
        s.setStudentId(studentId);
        s.setTaskId(taskId);
        return s;
    }

    private static Task task(Long courseId) {
        Task t = new Task();
        t.setCourseId(courseId);
        return t;
    }

    private static Course course(Long id, Long teacherId) {
        Course c = new Course();
        c.setId(id);
        c.setTeacherId(teacherId);
        return c;
    }

    // ===================== 读权限 =====================

    @Test
    void studentReadsOwnSubmission_ok() {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 10L, 5L));
        assertDoesNotThrow(() -> accessControl.assertReadable(1L, auth(10L, "STUDENT")));
    }

    @Test
    void studentReadsOthersSubmission_rejected() {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        assertThrows(BusinessException.class,
                () -> accessControl.assertReadable(1L, auth(10L, "STUDENT")));
    }

    @Test
    void teacherReadsOwnCourseSubmission_ok() {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(task(7L));
        when(courseMapper.selectById(7L)).thenReturn(course(7L, 20L));
        assertDoesNotThrow(() -> accessControl.assertReadable(1L, auth(20L, "TEACHER")));
    }

    @Test
    void teacherReadsOtherCourseSubmission_rejected() {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(task(7L));
        when(courseMapper.selectById(7L)).thenReturn(course(7L, 20L));
        assertThrows(BusinessException.class,
                () -> accessControl.assertReadable(1L, auth(21L, "TEACHER")));
    }

    @Test
    void adminReadsCourseSubmission_usesCourseReadAcl() {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(task(7L));
        when(courseMapper.selectById(7L)).thenReturn(course(7L, 20L));

        assertDoesNotThrow(() -> accessControl.assertReadable(1L, auth(1L, "ADMIN")));
        verify(courseAccessControl).assertCanReadCourse(eq(7L), any(Authentication.class));
    }

    @Test
    void adminCannotManageCourseSubmission() {
        assertThrows(BusinessException.class,
                () -> accessControl.assertManageable(1L, auth(1L, "ADMIN")));
        verify(courseAccessControl, org.mockito.Mockito.never())
                .assertCanManageCourse(any(), any(Authentication.class));
    }

    // ===================== 管理（评分/查重/退回）权限 =====================

    @Test
    void studentManagesSubmission_rejected() {
        // 学生角色在 assertManageable 中直接被拒，不会查询提交记录
        assertThrows(BusinessException.class,
                () -> accessControl.assertManageable(1L, auth(10L, "STUDENT")));
    }

    @Test
    void teacherManagesOwnCourseSubmission_ok() {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(task(7L));
        when(courseMapper.selectById(7L)).thenReturn(course(7L, 20L));
        assertDoesNotThrow(() -> accessControl.assertManageable(1L, auth(20L, "TEACHER")));
    }

    @Test
    void teacherManagesOtherCourseSubmission_rejected() {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(task(7L));
        when(courseMapper.selectById(7L)).thenReturn(course(7L, 20L));
        assertThrows(BusinessException.class,
                () -> accessControl.assertManageable(1L, auth(21L, "TEACHER")));
    }

    @Test
    void listTaskByStudent_noCourseCheckNeeded_ok() {
        // 学生列出任务提交由控制器限定 studentId，无需课程归属校验
        assertDoesNotThrow(() -> accessControl.assertCanListTask(5L, auth(10L, "STUDENT")));
    }

    @Test
    void listTaskByTeacherOtherCourse_rejected() {
        when(taskMapper.selectById(5L)).thenReturn(task(7L));
        when(courseMapper.selectById(7L)).thenReturn(course(7L, 20L));
        assertThrows(BusinessException.class,
                () -> accessControl.assertCanListTask(5L, auth(21L, "TEACHER")));
    }

    // ===================== 提交前课程成员边界 =====================

    @Test
    void submitTask_studentMustPassCourseReadAcl() {
        when(taskMapper.selectById(5L)).thenReturn(task(7L));

        assertDoesNotThrow(() -> accessControl.assertCanSubmitTask(5L, auth(10L, "STUDENT")));

        // 真正的选课/发布判定统一委托 CourseAccessControl，避免这里另写一套分叉规则。
        verify(courseAccessControl).assertCanReadTask(any(Task.class), any(Authentication.class));
    }

    @Test
    void submitTask_beforeStartDate_rejected() {
        Task task = task(7L);
        task.setStartDate(java.time.LocalDateTime.now().plusDays(1));
        when(taskMapper.selectById(5L)).thenReturn(task);

        assertThrows(BusinessException.class,
                () -> accessControl.assertCanSubmitTask(5L, auth(10L, "STUDENT")));
    }

    @Test
    void submitTask_notFound_rejected() {
        assertThrows(BusinessException.class,
                () -> accessControl.assertCanSubmitTask(999L, auth(10L, "STUDENT")));
    }

    @Test
    void submitTask_classScopeWithoutTargets_degradesToCourse() {
        // 存量兼容：声明 CLASSES 却无目标行，按 COURSE 放行，避免历史作业直接不可提交
        Task task = task(7L);
        task.setId(5L);
        task.setVisibility("CLASSES");
        when(taskMapper.selectById(5L)).thenReturn(task);
        when(taskTeachingClassMapper.selectCount(any())).thenReturn(0L);

        assertDoesNotThrow(() -> accessControl.assertCanSubmitTask(5L, auth(10L, "STUDENT")));
    }

    @Test
    void submitTask_classScopeOutsideTargetClass_rejected() {
        // P0-4：列表隐藏的非目标班学生，直接打提交接口也必须 403
        Task task = task(7L);
        task.setId(5L);
        task.setVisibility("CLASSES");
        when(taskMapper.selectById(5L)).thenReturn(task);
        when(taskTeachingClassMapper.selectCount(any())).thenReturn(1L);
        doThrow(new BusinessException("该任务未对你所在的教学班开放"))
                .when(activityVisibilityGuard).assertVisibleTask(any(Task.class), any(Authentication.class));

        assertThrows(BusinessException.class,
                () -> accessControl.assertCanSubmitTask(5L, auth(10L, "STUDENT")));
    }
}
