package com.aicourse.assessment.api;

import com.aicourse.assessment.domain.AssignmentQuestionService;
import com.aicourse.ai.domain.AIService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.shared.security.SubmissionAccessControl;
import com.aicourse.assessment.domain.SubmissionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 提交控制器安全测试：在 HTTP 层验证 IDOR / 水平越权已闭环。
 * 复用 ControllerTestBase 的安全装配（withUser 注入 Long principal）。
 */
@WebMvcTest(SubmissionController.class)
@Import({SubmissionAccessControl.class,com.aicourse.application.submission.SubmissionApplicationService.class})
class SubmissionControllerSecurityTest extends ControllerTestBase {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SubmissionService submissionService;
    @MockitoBean
    private TaskMapper taskMapper;
    @MockitoBean
    private CourseMapper courseMapper;
    @MockitoBean
    private com.aicourse.assessment.domain.PlagiarismCheckService plagiarismCheckService;
    @MockitoBean
    private com.aicourse.shared.security.CourseAccessControl courseAccessControl;
    @MockitoBean
    private com.aicourse.course.domain.TaskService taskService;
    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService enrollmentService;
    @MockitoBean
    private com.aicourse.identity.domain.UserService userService;
    @MockitoBean
    private com.aicourse.communication.domain.NotificationService notificationService;
    // P0-4：SubmissionAccessControl 新增目标班行与可见性守卫两个依赖，Web 切片需显式 mock 以满足装配。
    @MockitoBean
    private com.aicourse.course.infrastructure.TaskTeachingClassMapper taskTeachingClassMapper;
    @MockitoBean
    private com.aicourse.shared.security.ActivityVisibilityGuard activityVisibilityGuard;
    /** 真实 SubmissionApplicationService 的题目化作业契约依赖（本用例只验证越权闭环，判分不参与）。 */
    @MockitoBean
    private com.aicourse.assessment.domain.AssignmentQuestionService assignmentQuestionService;
    /** 提交控制器新增的 AI 依赖（预批改入口）。 */
    @MockitoBean
    private com.aicourse.ai.domain.AIService aiService;
    /** 附件打包门面（本用例只验证越权闭环，不验证 zip 内容）。 */
    @MockitoBean
    private com.aicourse.course.domain.TaskAttachmentArchiveService taskAttachmentArchiveService;


    private Submission submission(Long id, Long studentId, Long taskId) {
        Submission s = new Submission();
        s.setId(id);
        s.setStudentId(studentId);
        s.setTaskId(taskId);
        return s;
    }

    @Test
    void studentReadsOwn_returns200() throws Exception {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 10L, 5L));
        mvc.perform(get("/submissions/1").with(withUser(10L, "STUDENT")))
                .andExpect(status().isOk());
    }

    @Test
    void studentReadsOthers_returns403() throws Exception {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        mvc.perform(get("/submissions/1").with(withUser(10L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void teacherReadsOwnCourse_returns200() throws Exception {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(taskOf(7L));
        when(courseMapper.selectById(7L)).thenReturn(courseOf(7L, 20L));
        mvc.perform(get("/submissions/1").with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk());
    }

    @Test
    void teacherReadsOtherCourse_returns403() throws Exception {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(taskOf(7L));
        when(courseMapper.selectById(7L)).thenReturn(courseOf(7L, 20L));
        mvc.perform(get("/submissions/1").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void teacherGradesOwnCourse_returns200() throws Exception {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(taskOf(7L));
        when(courseMapper.selectById(7L)).thenReturn(courseOf(7L, 20L));
        mvc.perform(post("/submissions/1/grade")
                        .with(withUser(20L, "TEACHER"))
                        .contentType("application/json")
                        .content("{\"score\":90,\"feedback\":\"good\"}"))
                .andExpect(status().isOk());
        // 2026-11-14 P1-2：控制器统一委托服务层 gradeSubmission，不再直写实体
        verify(submissionService).gradeSubmission(eq(1L), any(), eq("good"), eq(20L));
        verify(submissionService, never()).updateById(any(Submission.class));
    }

    @Test
    void teacherGradesOtherCourse_returns403() throws Exception {
        when(submissionService.getById(1L)).thenReturn(submission(1L, 99L, 5L));
        when(taskMapper.selectById(5L)).thenReturn(taskOf(7L));
        when(courseMapper.selectById(7L)).thenReturn(courseOf(7L, 20L));
        mvc.perform(post("/submissions/1/grade")
                        .with(withUser(21L, "TEACHER"))
                        .contentType("application/json")
                        .content("{\"score\":90,\"feedback\":\"good\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentGrades_returns403() throws Exception {
        mvc.perform(post("/submissions/1/grade")
                        .with(withUser(10L, "STUDENT"))
                        .contentType("application/json")
                        .content("{\"score\":90,\"feedback\":\"good\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentDownloadsTaskAttachments_returns403() throws Exception {
        mvc.perform(get("/submissions/task/5/attachments/zip")
                        .with(withUser(10L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentBatchReturns_returns403() throws Exception {
        mvc.perform(post("/submissions/task/5/return")
                        .with(withUser(10L, "STUDENT"))
                        .contentType("application/json")
                        .content("{\"submissionIds\":[1],\"reason\":\"重做\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void teacherDownloadsTaskAttachments_returnsZip() throws Exception {
        when(taskMapper.selectById(5L)).thenReturn(taskOf(7L));
        when(courseMapper.selectById(7L)).thenReturn(courseOf(7L, 20L));
        when(taskAttachmentArchiveService.build(5L)).thenReturn(
                new com.aicourse.course.domain.TaskAttachmentArchiveService.ArchiveResult(
                        "zip-bytes".getBytes(), 1));

        mvc.perform(get("/submissions/task/5/attachments/zip")
                        .with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/zip"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"task-5-attachments.zip\""))
                .andExpect(content().bytes("zip-bytes".getBytes()));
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
}
