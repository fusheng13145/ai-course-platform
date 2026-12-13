package com.aicourse.learning.domain;

import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.learning.model.SignIn;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.analytics.domain.AnalyticsService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.domain.ExamSessionService;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.learning.domain.SignInService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.learning.domain.StudentDashboardComponent;
import com.aicourse.learning.domain.StudentVisualizationComponent;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学生端学习核心聚合门面单元测试。
 *
 * <p><b>V47（2026-12-05）</b>：章节任务点的完成度与完成态读写已统一到 V46 的
 * {@code chapter_item_progress}，原「按旧任务点计完成度」的 6 个方法（学习中心 / 进度摘要 /
 * 标记完成 / 视频状态 / 视频心跳 / 测验提交）及其组件已下线，对应用例一并移除。
 * 本文件只保留仍在服务上的三个方法：驾驶舱 / 成绩总览 / 学情可视化。</p>
 *
 * <p>依赖若干 Service 接口；内部以 LambdaQueryWrapper 调服务，故 @BeforeEach 注册内部所用实体的
 * TableInfo，且 *.list(any()) 须锚定 any(Wrapper.class)。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StudentLearningServiceImplTest {

    @Mock private CourseEnrollmentService enrollmentService;
    @Mock private CourseService courseService;
    @Mock private TaskService taskService;
    @Mock private SubmissionService submissionService;
    @Mock private NotificationService notificationService;
    @Mock private SignInService signInService;
    @Mock private ExamPaperService examPaperService;
    @Mock private ExamSessionService examSessionService;
    @Mock private AnalyticsService analyticsService;
    @Mock private LearningRecordService learningRecordService;
    @Mock private WrongQuestionService wrongQuestionService;
    @Mock private com.aicourse.learning.domain.StudentTodoComponent todoComponent;

    private StudentLearningServiceImpl service;

    private CourseEnrollment enr;
    private Course course;
    private Task task;

    @BeforeEach
    void setUp() {
        // 注册内部所用实体的 lambda 元数据（LambdaQueryWrapper 急切解析列名所需）
        for (Class<?> e : new Class<?>[]{CourseEnrollment.class, Course.class, Task.class, Submission.class,
                ExamPaper.class, ExamSession.class, SignIn.class, CourseChapter.class}) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), e);
        }

        enr = new CourseEnrollment();
        enr.setStudentId(11L); enr.setCourseId(1L); enr.setIsActive(Boolean.TRUE);
        enr.setProgress(new BigDecimal("50")); enr.setFinalScore(new BigDecimal("60"));

        course = new Course();
        course.setId(1L); course.setName("Java 程序设计"); course.setCoverImage("cover.png");
        course.setCode("CS101"); course.setCredits(new BigDecimal("3.0")); course.setSemester("2026-2027-1");

        task = new Task();
        task.setId(1L); task.setCourseId(1L); task.setChapterId(1L); task.setTaskType("VIDEO");
        task.setTitle("视频任务1"); task.setIsPublished(Boolean.TRUE); task.setMaxScore(new BigDecimal("100"));

        // V47：旧任务点组件（学习中心 / 学生任务 / 任务完成支持）随完成态统一一并下线，
        // 门面只保留驾驶舱与学情可视化两个组件。
        service = new StudentLearningServiceImpl(
                new StudentDashboardComponent(enrollmentService, courseService, taskService, submissionService,
                        examPaperService, examSessionService, signInService, notificationService,
                        learningRecordService, analyticsService),
                new StudentVisualizationComponent(learningRecordService, wrongQuestionService, courseService),
                todoComponent);

        // ===== 默认桩（LENIENT：未触发的桩容忍）=====
        when(enrollmentService.getOne(any(Wrapper.class))).thenReturn(enr);
        when(enrollmentService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        when(enrollmentService.update(any(Wrapper.class))).thenReturn(true);

        when(courseService.getById(anyLong())).thenReturn(course);
        when(courseService.listByIds(any())).thenReturn(new ArrayList<>());

        when(taskService.getById(anyLong())).thenReturn(task);
        when(taskService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        when(taskService.listByIds(any())).thenReturn(new ArrayList<>());
        when(taskService.count(any(Wrapper.class))).thenReturn(0L);

        when(submissionService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        when(submissionService.count(any(Wrapper.class))).thenReturn(0L);

        when(examPaperService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        when(examPaperService.listByIds(any())).thenReturn(new ArrayList<>());
        when(examSessionService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());

        when(signInService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        when(signInService.listMyRecords(anyLong())).thenReturn(new ArrayList<>());

        when(notificationService.getUnreadCount(anyLong())).thenReturn(0L);
        when(notificationService.getUnreadGroupedByCategory(anyLong())).thenReturn(Collections.emptyMap());
        when(learningRecordService.getLearningStats(anyLong())).thenReturn(Collections.emptyMap());
        when(analyticsService.getUserDashboard(anyLong())).thenReturn(Collections.emptyMap());
    }

    // ===================== wrapper 参数捕获辅助 =====================

    /**
     * 取出 wrapper 的实际查询条件值。
     * <p>MyBatis-Plus 把 lambda 条件参数延迟到 {@code getSqlSegment()} 时才落入
     * {@code paramNameValuePairs}，故先触发构建再读取。学生端所有聚合查询都必须被
     * studentId（以及 courseId）限定住——这是「学生只能看到自己数据」的最后一道防线，
     * 用 {@code any(Wrapper.class)} 打桩完全无法发现条件被写错或漏写。</p>
     */
    private static Collection<Object> wrapperParams(Wrapper<?> wrapper) {
        assertNotNull(wrapper, "查询条件 wrapper 不得为 null");
        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> aw =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) wrapper;
        aw.getSqlSegment();
        return aw.getParamNameValuePairs().values();
    }

    /** 断言某个查询被限定在指定学生名下。 */
    private static void assertScopedToStudent(Wrapper<?> wrapper, long studentId) {
        Collection<Object> params = wrapperParams(wrapper);
        assertTrue(params.contains(studentId), "查询条件必须包含 studentId=" + studentId + "，实际参数=" + params);
    }

    // ===================== getStudentDashboard =====================

    @Test
    @DisplayName("getStudentDashboard 空数据返回结构完整")
    void dashboard_empty() {
        Map<String, Object> r = service.getStudentDashboard(11L);
        assertNotNull(r);
        assertEquals(0, ((List<?>) r.get("courses")).size());
        @SuppressWarnings("unchecked")
        Map<String, Object> todos = (Map<String, Object>) r.get("todos");
        assertEquals(0, ((List<?>) todos.get("assignments")).size());
        assertNotNull(r.get("summary"));
    }

    @Test
    @DisplayName("getStudentDashboard 聚合课程/作业/考试/签到/消息")
    void dashboard_rich() {
        CourseEnrollment e = new CourseEnrollment();
        e.setStudentId(11L); e.setCourseId(1L); e.setIsActive(Boolean.TRUE); e.setProgress(new BigDecimal("50"));
        when(enrollmentService.list(any(Wrapper.class))).thenReturn(List.of(e));
        when(courseService.listByIds(any())).thenReturn(List.of(course));

        Task asg = new Task();
        asg.setId(2L); asg.setCourseId(1L); asg.setTaskType("ASSIGNMENT"); asg.setIsPublished(Boolean.TRUE);
        asg.setTitle("作业1"); asg.setDueDate(LocalDateTime.now().plusDays(1));
        when(taskService.list(any(Wrapper.class))).thenReturn(List.of(asg));

        ExamPaper paper = new ExamPaper();
        paper.setId(3L); paper.setCourseId(1L); paper.setTitle("期中");
        paper.setStatus("PUBLISHED"); paper.setStartTime(LocalDateTime.now().minusHours(1));
        paper.setEndTime(LocalDateTime.now().plusHours(1)); paper.setDuration(60);
        when(examPaperService.list(any(Wrapper.class))).thenReturn(List.of(paper));
        when(examSessionService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());

        SignIn sign = new SignIn();
        sign.setId(4L); sign.setCourseId(1L); sign.setTitle("签到1"); sign.setType("NORMAL");
        sign.setStatus("ONGOING"); sign.setClosedAt(LocalDateTime.now().plusMinutes(10));
        when(signInService.list(any(Wrapper.class))).thenReturn(List.of(sign));
        when(signInService.listMyRecords(anyLong())).thenReturn(new ArrayList<>());

        when(notificationService.getUnreadCount(anyLong())).thenReturn(3L);
        when(notificationService.getUnreadGroupedByCategory(anyLong())).thenReturn(Map.of("SYSTEM", 3L));

        Map<String, Object> r = service.getStudentDashboard(11L);
        @SuppressWarnings("unchecked")
        Map<String, Object> todos = (Map<String, Object>) r.get("todos");
        assertEquals(1, ((List<?>) todos.get("assignments")).size());
        assertEquals(1, ((List<?>) todos.get("exams")).size());
        assertEquals(1, ((List<?>) todos.get("signIns")).size());
        assertEquals(3L, r.get("unreadCount"));
        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) r.get("summary");
        assertEquals(1, summary.get("courseCount"));
        assertEquals(1, summary.get("pendingAssignmentCount"));

        // 「我的课程」聚合必须按 studentId 过滤，否则驾驶舱会把别人的选课与进度渲染进来
        ArgumentCaptor<Wrapper> enrCap = ArgumentCaptor.forClass(Wrapper.class);
        verify(enrollmentService).list(enrCap.capture());
        assertScopedToStudent(enrCap.getValue(), 11L);
        // 未读消息数同样要按当前学生取，写死或漏传 userId 会让所有人看到同一个红点
        verify(notificationService).getUnreadCount(11L);
    }

    // ===================== getGrades =====================

    @Test
    @DisplayName("getGrades 聚合作业与考试成绩")
    void grades_ok() {
        CourseEnrollment e = new CourseEnrollment();
        e.setStudentId(11L); e.setCourseId(1L); e.setIsActive(Boolean.TRUE); e.setFinalScore(new BigDecimal("88")); e.setProgress(new BigDecimal("90"));
        when(enrollmentService.list(any(Wrapper.class))).thenReturn(List.of(e));
        when(courseService.listByIds(any())).thenReturn(List.of(course));

        Submission sub = new Submission();
        sub.setId(7L); sub.setTaskId(1L); sub.setStudentId(11L); sub.setScore(new BigDecimal("95"));
        sub.setStatus("GRADED"); sub.setSubmittedAt(LocalDateTime.now());
        when(submissionService.list(any(Wrapper.class))).thenReturn(List.of(sub));
        when(taskService.listByIds(any())).thenReturn(List.of(task));

        ExamSession s = new ExamSession();
        s.setId(8L); s.setStudentId(11L); s.setExamPaperId(3L); s.setPercentage(new BigDecimal("80"));
        s.setStatus("GRADED"); s.setSubmitTime(LocalDateTime.now());
        when(examSessionService.list(any(Wrapper.class))).thenReturn(List.of(s));
        ExamPaper paper = new ExamPaper();
        paper.setId(3L); paper.setCourseId(1L); paper.setTitle("期末"); paper.setTotalScore(new BigDecimal("100"));
        when(examPaperService.listByIds(any())).thenReturn(List.of(paper));

        Map<String, Object> r = service.getGrades(11L);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> courses = (List<Map<String, Object>>) r.get("courses");
        assertEquals(1, courses.size());
        assertEquals("CS101", courses.get(0).get("courseCode"));
        assertEquals(new BigDecimal("3.0"), courses.get(0).get("credits"));
        assertEquals("2026-2027-1", courses.get(0).get("semester"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> assignments = (List<Map<String, Object>>) courses.get(0).get("assignments");
        assertEquals(1, assignments.size());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> exams = (List<Map<String, Object>>) courses.get(0).get("exams");
        assertEquals(1, exams.size());

        // 学情查询必须全部按 studentId 收口：任一 wrapper 丢了学生维度就是「看到全班成绩」的越权
        ArgumentCaptor<Wrapper> enrCap = ArgumentCaptor.forClass(Wrapper.class);
        verify(enrollmentService).list(enrCap.capture());
        assertScopedToStudent(enrCap.getValue(), 11L);
        ArgumentCaptor<Wrapper> subCap = ArgumentCaptor.forClass(Wrapper.class);
        verify(submissionService).list(subCap.capture());
        assertScopedToStudent(subCap.getValue(), 11L);
        ArgumentCaptor<Wrapper> examCap = ArgumentCaptor.forClass(Wrapper.class);
        verify(examSessionService).list(examCap.capture());
        assertScopedToStudent(examCap.getValue(), 11L);
    }

    @Test
    @DisplayName("getGrades 无选课返回空课程列表")
    void grades_empty() {
        when(enrollmentService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        Map<String, Object> r = service.getGrades(11L);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> courses = (List<Map<String, Object>>) r.get("courses");
        assertTrue(courses.isEmpty());
    }
}
