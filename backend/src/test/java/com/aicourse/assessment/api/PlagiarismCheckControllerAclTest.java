package com.aicourse.assessment.api;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.PlagiarismCheck;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.shared.security.SubmissionAccessControl;
import com.aicourse.assessment.domain.PlagiarismCheckService;
import com.aicourse.assessment.domain.SubmissionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 查重控制器对象级授权（B2）端到端回归：使用**真实** {@link SubmissionAccessControl}
 * （{@code @Import}），在 HTTP 层验证「学生读他人查重结果 → 403」已闭环，
 * 而非仅在 mock 上验证调用发生。
 */
@WebMvcTest(PlagiarismCheckController.class)
@Import(SubmissionAccessControl.class)
class PlagiarismCheckControllerAclTest extends ControllerTestBase {

    @MockitoBean
    private PlagiarismCheckService plagiarismCheckService;
    @MockitoBean
    private SubmissionService submissionService;
    @MockitoBean
    private TaskMapper taskMapper;
    @MockitoBean
    private CourseMapper courseMapper;
    // 修复 B2 残留：控制器新增选课服务依赖（教师—学生归属判定），Web 切片需显式 mock 以满足装配。
    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService courseEnrollmentService;
    @MockitoBean
    private com.aicourse.shared.security.CourseAccessControl courseAccessControl;
    // P0-4：SubmissionAccessControl 新增目标班行与可见性守卫两个依赖，Web 切片需显式 mock 以满足装配。
    @MockitoBean
    private com.aicourse.course.infrastructure.TaskTeachingClassMapper taskTeachingClassMapper;
    @MockitoBean
    private com.aicourse.shared.security.ActivityVisibilityGuard activityVisibilityGuard;

    private PlagiarismCheck checkOf(Long id, Long submissionId) {
        PlagiarismCheck c = new PlagiarismCheck();
        c.setId(id);
        c.setSubmissionId(submissionId);
        return c;
    }

    private Submission submission(Long id, Long studentId, Long taskId) {
        Submission s = new Submission();
        s.setId(id);
        s.setStudentId(studentId);
        s.setTaskId(taskId);
        return s;
    }

    private Task taskOf(Long courseId) {
        Task t = new Task();
        t.setCourseId(courseId);
        return t;
    }

    private Course courseOf(Long id, Long teacherId) {
        Course c = new Course();
        c.setId(id);
        c.setTeacherId(teacherId);
        return c;
    }

    @Test
    @DisplayName("GET /plagiarism-checks/{id}：学生读本人提交的查重结果 -> 200，且确实读取归属提交做ACL")
    void getCheckResult_ownSubmission_ok() throws Exception {
        when(plagiarismCheckService.getById(1L)).thenReturn(checkOf(1L, 5L));
        when(submissionService.getById(5L)).thenReturn(submission(5L, 10L, 7L));

        mvc(get("/plagiarism-checks/1").with(withUser(10L, "STUDENT")))
                .andExpect(status().isOk());
        // 归属过滤必须真实执行：先取查重任务、再据其 submissionId 读取提交做 ACL，
        // 最后才调用 getCheckResult。三者的调用共同证明「放行的是本人数据」而非绕过校验。
        verify(submissionService).getById(5L);
        verify(plagiarismCheckService).getCheckResult(1L);
    }

    @Test
    @DisplayName("GET /plagiarism-checks/{id}/matches：学生读本人提交匹配明细 -> 200，读取归属提交做ACL")
    void getMatches_ownSubmission_ok() throws Exception {
        when(plagiarismCheckService.getById(1L)).thenReturn(checkOf(1L, 5L));
        when(submissionService.getById(5L)).thenReturn(submission(5L, 10L, 7L));

        mvc(get("/plagiarism-checks/1/matches").with(withUser(10L, "STUDENT")))
                .andExpect(status().isOk());
        verify(submissionService).getById(5L);
        verify(plagiarismCheckService).getHighSimilarityMatches(eq(1L), any());
    }

    @Test
    @DisplayName("GET /plagiarism-checks/submission/{id}：学生读本人提交历史 -> 200")
    void getSubmissionHistory_ownSubmission_ok() throws Exception {
        when(submissionService.getById(5L)).thenReturn(submission(5L, 10L, 7L));

        mvc(get("/plagiarism-checks/submission/5").with(withUser(10L, "STUDENT")))
                .andExpect(status().isOk());
        verify(submissionService).getById(5L);
        verify(plagiarismCheckService).getSubmissionChecks(5L);
    }

    @Test
    @DisplayName("GET /plagiarism-checks/{id}：学生读他人提交的查重结果 -> 403")
    void getCheckResult_otherSubmission_forbidden() throws Exception {
        when(plagiarismCheckService.getById(1L)).thenReturn(checkOf(1L, 5L));
        when(submissionService.getById(5L)).thenReturn(submission(5L, 99L, 7L));

        mvcForbidden(get("/plagiarism-checks/1").with(withUser(10L, "STUDENT")));
    }

    @Test
    @DisplayName("GET /plagiarism-checks/{id}/matches：学生读他人匹配明细 -> 403")
    void getMatches_otherSubmission_forbidden() throws Exception {
        when(plagiarismCheckService.getById(1L)).thenReturn(checkOf(1L, 5L));
        when(submissionService.getById(5L)).thenReturn(submission(5L, 99L, 7L));

        mvcForbidden(get("/plagiarism-checks/1/matches").with(withUser(10L, "STUDENT")));
    }

    @Test
    @DisplayName("GET /plagiarism-checks/submission/{id}：学生读他人提交历史 -> 403")
    void getSubmissionHistory_otherSubmission_forbidden() throws Exception {
        when(submissionService.getById(5L)).thenReturn(submission(5L, 99L, 7L));

        mvcForbidden(get("/plagiarism-checks/submission/5").with(withUser(10L, "STUDENT")));
    }

    @Test
    @DisplayName("GET /plagiarism-checks/{id}：非本课程教师 -> 403")
    void getCheckResult_otherTeacher_forbidden() throws Exception {
        when(plagiarismCheckService.getById(1L)).thenReturn(checkOf(1L, 5L));
        when(submissionService.getById(5L)).thenReturn(submission(5L, 99L, 7L));
        when(taskMapper.selectById(7L)).thenReturn(taskOf(3L));
        when(courseMapper.selectById(3L)).thenReturn(courseOf(3L, 20L));

        mvcForbidden(get("/plagiarism-checks/1").with(withUser(21L, "TEACHER")));
    }

    private ResultActions mvc(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req) throws Exception {
        // 返回可继续断言的 ResultActions；旧写法在此处吞掉返回值，导致调用方「只跑不验」。
        return mockMvc.perform(req);
    }

    private void mvcForbidden(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req) throws Exception {
        mockMvc.perform(req).andExpect(status().isForbidden());
    }
}
