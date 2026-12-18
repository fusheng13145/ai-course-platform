package com.aicourse.communication.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.communication.model.command.InterventionCreateDTO;
import com.aicourse.course.model.Course;
import com.aicourse.communication.model.InterventionRecord;
import com.aicourse.assessment.model.Question;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.communication.infrastructure.InterventionRecordMapper;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.learning.domain.LearningRiskService;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.communication.model.InterventionRetestVO;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.learning.model.CourseRiskPredictionVO;
import com.aicourse.communication.model.InterventionPracticeQuestionVO;
import com.aicourse.communication.model.InterventionVO;
import com.aicourse.learning.model.StudentRiskVO;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 学情干预闭环单测（L1-11）。 */
class InterventionServiceImplTest {

    private InterventionRecordMapper mapper;
    private CourseService courseService;
    private CourseEnrollmentService enrollmentService;
    private LearningRiskService riskService;
    private UserService userService;
    private WrongQuestionService wrongQuestionService;
    private QuestionService questionService;
    private NotificationService notificationService;
    private LearningRecordService learningRecordService;
    private InterventionServiceImpl service;

    private Course course;
    private User student;

    @BeforeEach
    void setUp() {
        mapper = mock(InterventionRecordMapper.class);
        courseService = mock(CourseService.class);
        enrollmentService = mock(CourseEnrollmentService.class);
        riskService = mock(LearningRiskService.class);
        userService = mock(UserService.class);
        wrongQuestionService = mock(WrongQuestionService.class);
        questionService = mock(QuestionService.class);
        notificationService = mock(NotificationService.class);
        learningRecordService = mock(LearningRecordService.class);
        service = new InterventionServiceImpl(mapper, courseService, enrollmentService, riskService,
                userService, wrongQuestionService, questionService, notificationService, learningRecordService);

        course = new Course();
        course.setId(10L);
        course.setTeacherId(2L);
        course.setName("计算机网络");
        course.setQuestionPracticeEnabled(true);

        student = new User();
        student.setId(4L);
        student.setFullName("王志远");
        student.setUsername("student");
        student.setStudentId("242210709228");
    }

    @Test
    @DisplayName("发起通知干预：风险快照 + 默认 7 天复核 + 学生站内通知")
    void createNoticeSnapshotsRiskAndNotifies() {
        when(courseService.getById(10L)).thenReturn(course);
        when(enrollmentService.hasApprovedEnrollment(4L, 10L)).thenReturn(true);
        when(riskService.predictCourseRisk(10L)).thenReturn(prediction(risk(4L, "HIGH", 82)));
        when(mapper.insert(any(InterventionRecord.class))).thenAnswer(invocation -> {
            InterventionRecord row = invocation.getArgument(0);
            row.setId(99L);
            return 1;
        });
        when(userService.listByIds(any())).thenReturn(List.of(student));

        InterventionCreateDTO dto = new InterventionCreateDTO();
        dto.setCourseId(10L);
        dto.setStudentId(4L);
        dto.setActionType("notice");

        InterventionVO vo = service.create(2L, dto);

        assertThat(vo.getId()).isEqualTo(99L);
        assertThat(vo.getRiskLevel()).isEqualTo("HIGH");
        assertThat(vo.getRiskScore()).isEqualTo(82);
        assertThat(vo.getStatus()).isEqualTo("OPEN");
        assertThat(vo.getStudentName()).isEqualTo("王志远");
        assertThat(vo.getFollowUpAt()).isAfter(LocalDateTime.now().plusDays(6));
        assertThat(vo.getNote()).contains("学习状态");
        verify(notificationService).sendNotification(eq(4L), contains("学习关注"), anyString(),
                eq("COURSE"), eq("INTERVENTION"), eq("HIGH"),
                eq("/student/courses/10/records"), isNull(), eq(99L), eq("INTERVENTION"));
    }

    @Test
    @DisplayName("发起加练：只使用未掌握错题，通知直达加练页")
    void createPracticeFillsToThreeQuestions() {
        when(courseService.getById(10L)).thenReturn(course);
        when(enrollmentService.hasApprovedEnrollment(4L, 10L)).thenReturn(true);
        when(riskService.predictCourseRisk(10L)).thenReturn(prediction(risk(4L, "MID", 55)));
        when(wrongQuestionService.generatePracticePaper(4L, 10L, 5))
                .thenReturn(List.of(question(101L), question(102L), question(103L)));
        when(mapper.insert(any(InterventionRecord.class))).thenAnswer(invocation -> {
            InterventionRecord row = invocation.getArgument(0);
            row.setId(100L);
            return 1;
        });
        when(userService.listByIds(any())).thenReturn(List.of(student));

        InterventionCreateDTO dto = new InterventionCreateDTO();
        dto.setCourseId(10L);
        dto.setStudentId(4L);
        dto.setActionType("PRACTICE");

        InterventionVO vo = service.create(2L, dto);

        assertThat(vo.getPracticeQuestionIds()).containsExactly(101L, 102L, 103L);
        verify(questionService, never()).list(any(Wrapper.class));
        assertThat(vo.getNote()).contains("加练");
        verify(notificationService).sendNotification(eq(4L), contains("加练安排"), anyString(),
                eq("COURSE"), eq("INTERVENTION"), eq("MEDIUM"),
                eq("/student/courses/10/practice?intervention=100"), isNull(), eq(100L), eq("INTERVENTION"));
    }

    @Test
    @DisplayName("发起加练：未掌握错题不足 3 道时明确拒绝，不随机补题")
    void createPracticeRejectsInsufficientWrongQuestions() {
        when(courseService.getById(10L)).thenReturn(course);
        when(enrollmentService.hasApprovedEnrollment(4L, 10L)).thenReturn(true);
        when(riskService.predictCourseRisk(10L)).thenReturn(prediction(risk(4L, "MID", 55)));
        when(wrongQuestionService.generatePracticePaper(4L, 10L, 5))
                .thenReturn(List.of(question(101L), question(102L)));

        assertThatThrownBy(() -> service.create(2L, dto(4L, "PRACTICE", null, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未掌握错题仅 2 道")
                .extracting("code").isEqualTo(ApiCode.BAD_REQUEST);
        verify(questionService, never()).list(any(Wrapper.class));
        verify(mapper, never()).insert(any(InterventionRecord.class));
    }

    @Test
    @DisplayName("关闭必须填结论，成功后写 CLOSED 与结论")
    void closeRequiresConclusionAndWritesClosed() {
        InterventionRecord record = new InterventionRecord();
        record.setId(99L);
        record.setCourseId(10L);
        record.setStudentId(4L);
        record.setStatus("OPEN");
        when(mapper.selectById(99L)).thenReturn(record);
        when(courseService.getById(10L)).thenReturn(course);
        when(userService.listByIds(any())).thenReturn(List.of(student));

        assertThatThrownBy(() -> service.close(2L, 99L, "   "))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ApiCode.BAD_REQUEST);
        verify(mapper, never()).updateById(any(InterventionRecord.class));

        InterventionVO vo = service.close(2L, 99L, "已面谈，本周补齐任务点");
        assertThat(vo.getStatus()).isEqualTo("CLOSED");
        assertThat(vo.getConclusion()).isEqualTo("已面谈，本周补齐任务点");
        assertThat(vo.getClosedAt()).isNotNull();
        verify(mapper).updateById(record);
    }

    @Test
    @DisplayName("加练题只给本人，且不返回答案字段")
    void practiceQuestionsAreOwnedAndMasked() {
        InterventionRecord record = new InterventionRecord();
        record.setId(99L);
        record.setStudentId(4L);
        record.setActionType("PRACTICE");
        record.setPracticeQuestionIds("101,102");
        when(mapper.selectById(99L)).thenReturn(record);
        when(questionService.listByIds(any())).thenReturn(List.of(question(101L), question(102L)));

        assertThatThrownBy(() -> service.practiceQuestions(5L, 99L))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ApiCode.NOT_FOUND);

        List<InterventionPracticeQuestionVO> questions = service.practiceQuestions(4L, 99L);
        assertThat(questions).extracting(InterventionPracticeQuestionVO::getId).containsExactly(101L, 102L);
        assertThat(questions.get(0)).hasNoNullFieldsOrPropertiesExcept("options", "difficulty",
                "score", "knowledgePoints");
    }

    @Test
    @DisplayName("课程已结课归档时拒绝发起干预")
    void createRejectsArchivedCourse() {
        course.setCompletedAt(LocalDateTime.now());
        when(courseService.getById(10L)).thenReturn(course);

        InterventionCreateDTO dto = new InterventionCreateDTO();
        dto.setCourseId(10L);
        dto.setStudentId(4L);
        dto.setActionType("NOTICE");

        assertThatThrownBy(() -> service.create(2L, dto))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ApiCode.FORBIDDEN);
        verify(mapper, never()).insert(any(InterventionRecord.class));
    }

    @Test
    @DisplayName("列表按 OPEN 优先、复核时间升序，并标记已到期")
    void listSortsOpenAndFlagsOverdue() {
        InterventionRecord closed = new InterventionRecord();
        closed.setId(1L);
        closed.setCourseId(10L);
        closed.setStudentId(4L);
        closed.setStatus("CLOSED");
        closed.setCreatedAt(LocalDateTime.now().minusDays(1));
        InterventionRecord due = new InterventionRecord();
        due.setId(2L);
        due.setCourseId(10L);
        due.setStudentId(4L);
        due.setStatus("OPEN");
        due.setFollowUpAt(LocalDateTime.now().minusDays(1));
        due.setCreatedAt(LocalDateTime.now());
        InterventionRecord later = new InterventionRecord();
        later.setId(3L);
        later.setCourseId(10L);
        later.setStudentId(4L);
        later.setStatus("OPEN");
        later.setFollowUpAt(LocalDateTime.now().plusDays(5));
        later.setCreatedAt(LocalDateTime.now());
        when(courseService.getById(10L)).thenReturn(course);
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(closed, later, due));
        when(userService.listByIds(any())).thenReturn(List.of(student));

        List<InterventionVO> rows = service.listForCourse(2L, 10L, null, false);

        assertThat(rows).extracting(InterventionVO::getId).containsExactly(2L, 3L, 1L);
        assertThat(rows.get(0).isOverdue()).isTrue();
        assertThat(rows.get(1).isOverdue()).isFalse();
    }

    @Test
    @DisplayName("发起面谈：缺省说明写明截止日，通知落到学习记录页")
    void createMeetingUsesMeetingNote() {
        when(courseService.getById(10L)).thenReturn(course);
        when(enrollmentService.hasApprovedEnrollment(4L, 10L)).thenReturn(true);
        when(riskService.predictCourseRisk(10L)).thenReturn(prediction(risk(4L, "MID", 55)));
        when(mapper.insert(any(InterventionRecord.class))).thenAnswer(invocation -> {
            InterventionRecord row = invocation.getArgument(0);
            row.setId(101L);
            return 1;
        });
        when(userService.listByIds(any())).thenReturn(List.of(student));

        InterventionVO vo = service.create(2L, dto(4L, "MEETING", null, null));

        assertThat(vo.getNote()).contains("面谈").contains("前完成");
        verify(notificationService).sendNotification(eq(4L), contains("面谈邀请"), anyString(),
                eq("COURSE"), eq("INTERVENTION"), eq("MEDIUM"),
                eq("/student/courses/10/records"), isNull(), eq(101L), eq("INTERVENTION"));
    }

    @Test
    @DisplayName("发起校验：非法动作/未选课/不在风险名单/复核时间过期都拒绝")
    void createRejectsInvalidInputs() {
        when(courseService.getById(10L)).thenReturn(course);
        when(enrollmentService.hasApprovedEnrollment(4L, 10L)).thenReturn(true);
        when(riskService.predictCourseRisk(10L)).thenReturn(prediction(risk(4L, "HIGH", 82)));

        assertBadRequest(() -> service.create(2L, dto(4L, "PHONE", null, null)));
        assertBadRequest(() -> service.create(2L, dto(4L, "NOTICE", null, LocalDateTime.now().minusDays(1))));

        when(enrollmentService.hasApprovedEnrollment(4L, 10L)).thenReturn(false);
        assertBadRequest(() -> service.create(2L, dto(4L, "NOTICE", null, null)));

        when(enrollmentService.hasApprovedEnrollment(4L, 10L)).thenReturn(true);
        when(riskService.predictCourseRisk(10L)).thenReturn(prediction());
        assertBadRequest(() -> service.create(2L, dto(4L, "NOTICE", null, null)));
        verify(mapper, never()).insert(any(InterventionRecord.class));
    }

    @Test
    @DisplayName("非课程负责人不能发起或关闭干预")
    void createAndCloseRejectNonOwner() {
        when(courseService.getById(10L)).thenReturn(course);

        assertThatThrownBy(() -> service.create(99L, dto(4L, "NOTICE", null, null)))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ApiCode.FORBIDDEN);

        InterventionRecord record = new InterventionRecord();
        record.setId(99L);
        record.setCourseId(10L);
        record.setStatus("OPEN");
        when(mapper.selectById(99L)).thenReturn(record);
        assertThatThrownBy(() -> service.close(99L, 99L, "结论"))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ApiCode.FORBIDDEN);
        verify(mapper, never()).updateById(any(InterventionRecord.class));
    }

    @Test
    @DisplayName("重复关闭幂等：已关闭记录不再写库")
    void closeAlreadyClosedIsIdempotent() {
        InterventionRecord record = new InterventionRecord();
        record.setId(99L);
        record.setCourseId(10L);
        record.setStudentId(4L);
        record.setStatus("CLOSED");
        record.setConclusion("原结论");
        when(mapper.selectById(99L)).thenReturn(record);
        when(courseService.getById(10L)).thenReturn(course);
        when(userService.listByIds(any())).thenReturn(List.of(student));

        InterventionVO vo = service.close(2L, 99L, "新结论");

        assertThat(vo.getConclusion()).isEqualTo("原结论");
        verify(mapper, never()).updateById(any(InterventionRecord.class));
    }

    @Test
    @DisplayName("加练拒绝：未开放刷题、题量不足、非 PRACTICE、空题单")
    void practiceRejectsInvalidCases() {
        course.setQuestionPracticeEnabled(false);
        when(courseService.getById(10L)).thenReturn(course);
        when(enrollmentService.hasApprovedEnrollment(4L, 10L)).thenReturn(true);
        when(riskService.predictCourseRisk(10L)).thenReturn(prediction(risk(4L, "HIGH", 82)));
        assertBadRequest(() -> service.create(2L, dto(4L, "PRACTICE", null, null)));

        course.setQuestionPracticeEnabled(true);
        when(wrongQuestionService.generatePracticePaper(4L, 10L, 5)).thenReturn(List.of());
        when(questionService.list(any(Wrapper.class))).thenReturn(List.of());
        assertBadRequest(() -> service.create(2L, dto(4L, "PRACTICE", null, null)));

        InterventionRecord notice = new InterventionRecord();
        notice.setId(99L);
        notice.setStudentId(4L);
        notice.setActionType("NOTICE");
        when(mapper.selectById(99L)).thenReturn(notice);
        assertBadRequest(() -> service.practiceQuestions(4L, 99L));

        InterventionRecord empty = new InterventionRecord();
        empty.setId(100L);
        empty.setStudentId(4L);
        empty.setActionType("PRACTICE");
        empty.setPracticeQuestionIds(" ");
        when(mapper.selectById(100L)).thenReturn(empty);
        assertThat(service.practiceQuestions(4L, 100L)).isEmpty();
    }

    @Test
    @DisplayName("再测证据：汇总干预发起后的练习记录与覆盖知识点，仅课程负责人可查")
    void retestEvidenceSummarizesPracticeRecords() {
        InterventionRecord record = new InterventionRecord();
        record.setId(99L);
        record.setCourseId(10L);
        record.setStudentId(4L);
        record.setStatus("OPEN");
        record.setCreatedAt(LocalDateTime.now().minusDays(1));
        when(mapper.selectById(99L)).thenReturn(record);
        when(courseService.getById(10L)).thenReturn(course);
        LearningRecord first = new LearningRecord();
        first.setId(1L);
        first.setCreatedAt(LocalDateTime.now().minusHours(2));
        first.setMetadata("{\"questionId\":101,\"knowledgePointId\":7100045,\"correct\":true}");
        LearningRecord second = new LearningRecord();
        second.setId(2L);
        second.setCreatedAt(LocalDateTime.now().minusHours(1));
        second.setMetadata("{\"questionId\":102,\"knowledgePointId\":7100045,\"correct\":false}");
        when(learningRecordService.list(any(Wrapper.class))).thenReturn(List.of(second, first));

        InterventionRetestVO retest = service.retestEvidence(2L, 99L);

        assertThat(retest.getPracticeCount()).isEqualTo(2);
        assertThat(retest.getCorrectCount()).isEqualTo(1);
        assertThat(retest.getKnowledgePointIds()).containsExactly(7100045L);
        assertThat(retest.isHasEvidence()).isTrue();
        assertThat(retest.getLastPracticedAt()).isNotNull();
        assertThatThrownBy(() -> service.retestEvidence(3L, 99L))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ApiCode.FORBIDDEN);
    }

    @Test
    @DisplayName("关闭干预返回的 VO 附带再测证据摘要")
    void closeIncludesRetestEvidence() {
        InterventionRecord record = new InterventionRecord();
        record.setId(99L);
        record.setCourseId(10L);
        record.setStudentId(4L);
        record.setStatus("OPEN");
        record.setCreatedAt(LocalDateTime.now().minusDays(1));
        when(mapper.selectById(99L)).thenReturn(record);
        when(courseService.getById(10L)).thenReturn(course);
        when(userService.listByIds(any())).thenReturn(List.of(student));
        when(learningRecordService.list(any(Wrapper.class))).thenReturn(List.of());

        InterventionVO vo = service.close(2L, 99L, "已复测");

        assertThat(vo.getRetest()).isNotNull();
        assertThat(vo.getRetest().isHasEvidence()).isFalse();
    }

    @Test
    @DisplayName("待复核筛选与题单过滤：只留启用题，未知ID跳过")
    void dueOnlyAndActiveQuestionFiltering() {
        InterventionRecord due = new InterventionRecord();
        due.setId(2L);
        due.setCourseId(10L);
        due.setStudentId(4L);
        due.setStatus("OPEN");
        due.setFollowUpAt(LocalDateTime.now().minusDays(1));
        when(courseService.getById(10L)).thenReturn(course);
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(due));
        when(userService.listByIds(any())).thenReturn(List.of(student));

        assertThat(service.listForCourse(2L, 10L, "OPEN", true))
                .extracting(InterventionVO::getId).containsExactly(2L);

        InterventionRecord record = new InterventionRecord();
        record.setId(99L);
        record.setStudentId(4L);
        record.setActionType("PRACTICE");
        record.setPracticeQuestionIds("101,102,103");
        Question inactive = question(102L);
        inactive.setIsActive(false);
        when(mapper.selectById(99L)).thenReturn(record);
        when(questionService.listByIds(any())).thenReturn(List.of(question(101L), inactive));
        assertThat(service.practiceQuestions(4L, 99L))
                .extracting(InterventionPracticeQuestionVO::getId).containsExactly(101L);
    }

    private InterventionCreateDTO dto(Long studentId, String actionType, String note,
                                      LocalDateTime followUpAt) {
        InterventionCreateDTO dto = new InterventionCreateDTO();
        dto.setCourseId(10L);
        dto.setStudentId(studentId);
        dto.setActionType(actionType);
        dto.setNote(note);
        dto.setFollowUpAt(followUpAt);
        return dto;
    }

    private void assertBadRequest(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ApiCode.BAD_REQUEST);
    }

    private CourseRiskPredictionVO prediction(StudentRiskVO... students) {
        CourseRiskPredictionVO vo = new CourseRiskPredictionVO();
        vo.setStudents(List.of(students));
        return vo;
    }

    private StudentRiskVO risk(Long studentId, String tier, int score) {
        StudentRiskVO vo = new StudentRiskVO();
        vo.setStudentId(studentId);
        vo.setRiskTier(tier);
        vo.setRiskScore(score);
        return vo;
    }

    private Question question(Long id) {
        Question question = new Question();
        question.setId(id);
        question.setType("SINGLE");
        question.setContent("题目 " + id);
        question.setIsActive(true);
        question.setCourseId(10L);
        return question;
    }
}

