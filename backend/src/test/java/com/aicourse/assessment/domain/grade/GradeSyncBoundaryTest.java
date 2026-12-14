package com.aicourse.assessment.domain.grade;

import com.aicourse.assessment.model.constant.ExamSessionStatus;
import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.model.GradePolicy;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.learning.infrastructure.ChapterQuizAttemptMapper;
import com.aicourse.learning.infrastructure.ClassroomQuizActivityMapper;
import com.aicourse.learning.infrastructure.ClassroomQuizAnswerMapper;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.course.infrastructure.CourseGroupMemberMapper;
import com.aicourse.communication.infrastructure.DiscussionPostMapper;
import com.aicourse.communication.infrastructure.DiscussionTopicMapper;
import com.aicourse.assessment.infrastructure.ExamPaperMapper;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.assessment.infrastructure.GradeItemMapper;
import com.aicourse.assessment.infrastructure.GroupTaskMapper;
import com.aicourse.assessment.infrastructure.GroupTaskSubmissionMapper;
import com.aicourse.learning.infrastructure.SignInMapper;
import com.aicourse.learning.infrastructure.SignInRecordMapper;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.assessment.domain.GradeService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 过程性成绩自动汇总的边界与防御分支测试（P0-7）。
 *
 * <p>覆盖脏数据与时序边界：缺分、缺满分、缺时间、缺 ID、同一来源多次记录的时间先后判定。
 * 这些分支在主链路测试里不会自然出现，但真实库中确实存在历史脏数据。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("成绩汇总边界与防御")
class GradeSyncBoundaryTest {

    private static final Long COURSE_ID = 4178L;
    private static final Long STUDENT_ID = 45L;

    @Mock private GradeService gradeService;
    @Mock private GradeItemMapper gradeItemMapper;
    @Mock private TaskMapper taskMapper;
    @Mock private SubmissionMapper submissionMapper;
    @Mock private ExamPaperMapper examPaperMapper;
    @Mock private ExamSessionMapper examSessionMapper;
    @Mock private CourseEnrollmentMapper courseEnrollmentMapper;
    @Mock private ChapterQuizAttemptMapper chapterQuizAttemptMapper;
    @Mock private ChapterItemMapper chapterItemMapper;
    @Mock private ChapterItemProgressMapper chapterItemProgressMapper;
    @Mock private ClassroomQuizActivityMapper classroomQuizActivityMapper;
    @Mock private ClassroomQuizAnswerMapper classroomQuizAnswerMapper;
    @Mock private SignInMapper signInMapper;
    @Mock private SignInRecordMapper signInRecordMapper;
    @Mock private GroupTaskMapper groupTaskMapper;
    @Mock private GroupTaskSubmissionMapper groupTaskSubmissionMapper;
    @Mock private CourseGroupMemberMapper courseGroupMemberMapper;
    @Mock private DiscussionTopicMapper discussionTopicMapper;
    @Mock private DiscussionPostMapper discussionPostMapper;

    private GradeSyncComponent component;

    @BeforeEach
    void setUp() {
        component = new GradeSyncComponent(gradeService, gradeItemMapper, taskMapper, submissionMapper,
                examPaperMapper, examSessionMapper, courseEnrollmentMapper,
                chapterQuizAttemptMapper, chapterItemMapper, chapterItemProgressMapper,
                new ClassroomQuizGradeAggregator(classroomQuizActivityMapper, classroomQuizAnswerMapper),
                signInMapper, signInRecordMapper, groupTaskMapper, groupTaskSubmissionMapper,
                courseGroupMemberMapper, discussionTopicMapper, discussionPostMapper,
                new ObjectMapper());
    }

    @Test
    @DisplayName("维度缺少 key 时不参与匹配（不误判为无来源维度）")
    void componentWithoutKeyIsIgnored() {
        assertThat(AutoSource.resolve(java.util.Map.of("name", "无标识"))).isNull();
        assertThat(AutoSource.resolve(java.util.Map.of("key", "   "))).isNull();
    }

    @Test
    @DisplayName("作业聚合：脏数据（缺分、缺满分、零满分、缺任务、缺 taskId）全部跳过且不抛异常")
    void skipsBrokenSubmissions() {
        Task noMaxScore = new Task();
        noMaxScore.setId(1L);
        noMaxScore.setCourseId(COURSE_ID);
        noMaxScore.setTaskType("assignment");
        noMaxScore.setMaxScore(null);

        Task zeroMaxScore = new Task();
        zeroMaxScore.setId(2L);
        zeroMaxScore.setCourseId(COURSE_ID);
        zeroMaxScore.setTaskType("assignment");
        zeroMaxScore.setMaxScore(BigDecimal.ZERO);

        Task normal = new Task();
        normal.setId(3L);
        normal.setCourseId(COURSE_ID);
        normal.setTaskType("assignment");
        normal.setMaxScore(new BigDecimal("100"));

        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(noMaxScore, zeroMaxScore, normal));

        Submission noScore = submission(1L, 1L, null, LocalDateTime.of(2026, 12, 1, 9, 0));
        Submission zeroTask = submission(2L, 2L, "50", LocalDateTime.of(2026, 12, 1, 9, 0));
        Submission orphanTask = submission(3L, 99L, "50", LocalDateTime.of(2026, 12, 1, 9, 0));
        Submission nullTaskId = submission(4L, null, "50", LocalDateTime.of(2026, 12, 1, 9, 0));
        when(submissionMapper.selectList(any(Wrapper.class)))
                .thenReturn(Arrays.asList(noScore, zeroTask, orphanTask, nullTaskId));

        // 所有来源都不可用 → 不产生聚合结果
        assertThat(component.aggregateSubmission(STUDENT_ID, COURSE_ID)).isNull();
    }

    @Test
    @DisplayName("作业聚合：批改时间缺失时按提交ID取最新")
    void keepsLatestWhenGradedAtMissing() {
        Task task = new Task();
        task.setId(1L);
        task.setCourseId(COURSE_ID);
        task.setTaskType("assignment");
        task.setMaxScore(new BigDecimal("100"));
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(task));

        Submission older = submission(1L, 1L, "30", null);
        Submission newer = submission(2L, 1L, "70", null);
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(older, newer));

        GradeSyncComponent.Aggregate aggregate = component.aggregateSubmission(STUDENT_ID, COURSE_ID);
        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("70.00"));
    }

    @Test
    @DisplayName("作业聚合：批改时间相同时按提交ID取最新；时间更早的记录不覆盖")
    void resolvesByGradedAtThenId() {
        Task task = new Task();
        task.setId(1L);
        task.setCourseId(COURSE_ID);
        task.setTaskType("assignment");
        task.setMaxScore(new BigDecimal("100"));
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(task));

        LocalDateTime same = LocalDateTime.of(2026, 12, 1, 9, 0);
        Submission lowerId = submission(1L, 1L, "30", same);
        Submission higherId = submission(2L, 1L, "70", same);
        Submission older = submission(3L, 1L, "10", same.minusDays(1));
        when(submissionMapper.selectList(any(Wrapper.class)))
                .thenReturn(Arrays.asList(lowerId, higherId, older));

        GradeSyncComponent.Aggregate aggregate = component.aggregateSubmission(STUDENT_ID, COURSE_ID);
        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("70.00"));
    }

    @Test
    @DisplayName("作业聚合：当前记录缺批改时间时，后来的带时间记录覆盖它")
    void laterTimedRecordWinsOverUntimed() {
        Task task = new Task();
        task.setId(1L);
        task.setCourseId(COURSE_ID);
        task.setTaskType("assignment");
        task.setMaxScore(new BigDecimal("100"));
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(task));

        Submission untimed = submission(1L, 1L, "30", null);
        Submission timed = submission(2L, 1L, "70", LocalDateTime.of(2026, 12, 1, 9, 0));
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(untimed, timed));

        GradeSyncComponent.Aggregate aggregate = component.aggregateSubmission(STUDENT_ID, COURSE_ID);
        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("70.00"));
    }

    @Test
    @DisplayName("考试聚合：试卷缺少ID或会话缺paperId/得分时跳过，不产生聚合结果")
    void skipsBrokenExamData() {
        ExamPaper broken = new ExamPaper();
        broken.setCourseId(COURSE_ID);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(broken));

        // 试卷没有可用ID → 直接无聚合
        assertThat(component.aggregateExam(STUDENT_ID, COURSE_ID)).isNull();

        ExamPaper paper = new ExamPaper();
        paper.setId(1L);
        paper.setCourseId(COURSE_ID);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper));

        ExamSession noPaperId = new ExamSession();
        noPaperId.setId(1L);
        noPaperId.setStudentId(STUDENT_ID);
        noPaperId.setStatus(ExamSessionStatus.GRADED);
        ExamSession noPercentage = new ExamSession();
        noPercentage.setId(2L);
        noPercentage.setExamPaperId(1L);
        noPercentage.setStudentId(STUDENT_ID);
        noPercentage.setStatus(ExamSessionStatus.GRADED);
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(noPaperId, noPercentage));

        assertThat(component.aggregateExam(STUDENT_ID, COURSE_ID)).isNull();
    }

    @Test
    @DisplayName("考试聚合：交卷时间相同时按会话ID取最新；缺时间的旧记录不覆盖")
    void resolvesSessionBySubmitTimeThenId() {
        ExamPaper paper = new ExamPaper();
        paper.setId(1L);
        paper.setCourseId(COURSE_ID);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper));

        LocalDateTime same = LocalDateTime.of(2026, 12, 1, 9, 0);
        ExamSession lowerId = session(1L, 1L, "30.00", "30", same);
        ExamSession higherId = session(2L, 1L, "70.00", "70", same);
        ExamSession untimed = session(3L, 1L, "10.00", "10", null);
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(lowerId, higherId, untimed));

        GradeSyncComponent.Aggregate aggregate = component.aggregateExam(STUDENT_ID, COURSE_ID);
        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("70.00"));
        // 缺交卷时间的旧记录不得覆盖带时间的记录：最近来源应指向 higherId
        assertThat(aggregate.sourceId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("考试聚合：会话缺卷面分时原始分按 0 计入，不影响归一化得分")
    void toleratesMissingTotalScore() {
        ExamPaper paper = new ExamPaper();
        paper.setId(1L);
        paper.setCourseId(COURSE_ID);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper));

        ExamSession session = session(1L, 1L, "80.00", null, LocalDateTime.of(2026, 12, 1, 9, 0));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(session));

        GradeSyncComponent.Aggregate aggregate = component.aggregateExam(STUDENT_ID, COURSE_ID);
        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("80.00"));
        assertThat(aggregate.rawScore()).isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    @DisplayName("同步：方案含无 key 的构成项时跳过该项，其余维度照常汇总")
    void ignoresComponentWithoutKey() {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(COURSE_ID);
        policy.setComponents("[{\"name\":\"无标识\",\"weight\":30},"
                + "{\"key\":\"exam\",\"name\":\"考试\",\"weight\":100}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(session(1L, 1L, "88.00", "88", LocalDateTime.of(2026, 12, 1, 9, 0))));

        com.aicourse.assessment.model.GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isEqualTo(1);
    }

    @Test
    @DisplayName("同步：数据源返回 null 时按无数据处理，不抛异常")
    void toleratesNullDataSources() {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(COURSE_ID);
        policy.setComponents("[{\"key\":\"exam\",\"name\":\"考试\",\"weight\":100}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(null);
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(null);
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(null);
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(null);
        when(courseEnrollmentMapper.selectList(any(Wrapper.class))).thenReturn(null);

        com.aicourse.assessment.model.GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isZero();

        java.util.Map<String, Object> summary = component.syncCourse(COURSE_ID);
        assertThat(summary.get("students")).isEqualTo(0);
    }

    @Test
    @DisplayName("同步：方案构成项为 null 字面量时按空构成处理")
    void handlesNullComponentsJson() {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(COURSE_ID);
        policy.setComponents("null");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);

        com.aicourse.assessment.model.GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isZero();
        assertThat(result.getNotes()).isNotEmpty();
    }

    @Test
    @DisplayName("汇总结果出参：构造与读写都覆盖，null 列表兜底为空集合")
    void resultVoIsFullyCovered() {
        com.aicourse.assessment.model.GradeSyncResultVO vo = new com.aicourse.assessment.model.GradeSyncResultVO(
                1, 2, null, null);
        assertThat(vo.getManualDimensions()).isEmpty();
        assertThat(vo.getNotes()).isEmpty();

        com.aicourse.assessment.model.GradeSyncResultVO writable = new com.aicourse.assessment.model.GradeSyncResultVO();
        writable.setSyncedDimensions(3);
        writable.setClearedDimensions(4);
        writable.setManualDimensions(List.of("usual"));
        writable.setNotes(List.of("提示"));
        assertThat(writable.getSyncedDimensions()).isEqualTo(3);
        assertThat(writable.getClearedDimensions()).isEqualTo(4);
        assertThat(writable.getManualDimensions()).containsExactly("usual");
        assertThat(writable.getNotes()).containsExactly("提示");
    }

    @Test
    @DisplayName("最新记录判定：提交与会话的各时间组合逐一钉住")
    void resolvesLatestRecordByTimeThenId() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 9, 0);

        // 两者都缺批改时间 → 按提交ID取大
        Submission bothUntimedA = submission(1L, 1L, "50", null);
        Submission bothUntimedB = submission(2L, 1L, "50", null);
        assertThat(GradeRecency.isLaterSubmission(bothUntimedB, bothUntimedA)).isTrue();
        assertThat(GradeRecency.isLaterSubmission(bothUntimedA, bothUntimedB)).isFalse();

        // 候选缺时间、当前有��间 → 不覆盖
        Submission untimed = submission(3L, 1L, "50", null);
        Submission timed = submission(4L, 1L, "50", base);
        assertThat(GradeRecency.isLaterSubmission(untimed, timed)).isFalse();

        // 候选有时间、当前缺时间 → 覆盖
        assertThat(GradeRecency.isLaterSubmission(timed, untimed)).isTrue();

        // 时间相同 → 按提交ID取大
        Submission sameLower = submission(5L, 1L, "50", base);
        Submission sameHigher = submission(6L, 1L, "50", base);
        assertThat(GradeRecency.isLaterSubmission(sameHigher, sameLower)).isTrue();
        assertThat(GradeRecency.isLaterSubmission(sameLower, sameHigher)).isFalse();

        // 时间更早 → 不覆盖
        Submission earlier = submission(7L, 1L, "50", base.minusDays(1));
        assertThat(GradeRecency.isLaterSubmission(earlier, timed)).isFalse();
        // 时间更晚 → 覆盖
        Submission later = submission(8L, 1L, "50", base.plusDays(1));
        assertThat(GradeRecency.isLaterSubmission(later, timed)).isTrue();

        // 会话侧同构
        ExamSession sessionUntimedA = session(1L, 1L, "50.00", "50", null);
        ExamSession sessionUntimedB = session(2L, 1L, "50.00", "50", null);
        assertThat(GradeRecency.isLaterSession(sessionUntimedB, sessionUntimedA)).isTrue();
        assertThat(GradeRecency.isLaterSession(sessionUntimedA, sessionUntimedB)).isFalse();

        ExamSession sessionUntimed = session(3L, 1L, "50.00", "50", null);
        ExamSession sessionTimed = session(4L, 1L, "50.00", "50", base);
        assertThat(GradeRecency.isLaterSession(sessionUntimed, sessionTimed)).isFalse();
        assertThat(GradeRecency.isLaterSession(sessionTimed, sessionUntimed)).isTrue();

        ExamSession sessionSameLower = session(5L, 1L, "50.00", "50", base);
        ExamSession sessionSameHigher = session(6L, 1L, "50.00", "50", base);
        assertThat(GradeRecency.isLaterSession(sessionSameHigher, sessionSameLower)).isTrue();
        assertThat(GradeRecency.isLaterSession(sessionSameLower, sessionSameHigher)).isFalse();

        ExamSession sessionEarlier = session(7L, 1L, "50.00", "50", base.minusDays(1));
        assertThat(GradeRecency.isLaterSession(sessionEarlier, sessionTimed)).isFalse();
        ExamSession sessionLater = session(8L, 1L, "50.00", "50", base.plusDays(1));
        assertThat(GradeRecency.isLaterSession(sessionLater, sessionTimed)).isTrue();
    }

    @Test
    @DisplayName("作业聚合：任务存在但提交查询返回 null 时按无数据处理")
    void handlesNullSubmissionQuery() {
        Task task = new Task();
        task.setId(1L);
        task.setCourseId(COURSE_ID);
        task.setTaskType("assignment");
        task.setMaxScore(new BigDecimal("100"));
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(task));
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(null);

        assertThat(component.aggregateSubmission(STUDENT_ID, COURSE_ID)).isNull();
    }

    @Test
    @DisplayName("作业聚合：提交无分或任务满分缺失时该条被跳过，不影响其他条目")
    void skipsSubmissionWithoutScore() {
        Task task = new Task();
        task.setId(1L);
        task.setCourseId(COURSE_ID);
        task.setTaskType("assignment");
        task.setMaxScore(new BigDecimal("100"));
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(task));

        Submission noScore = submission(1L, 1L, null, LocalDateTime.of(2026, 12, 1, 9, 0));
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(noScore));

        // 该条被跳过 → 没有可计入的来源 → 不产生聚合结果
        assertThat(component.aggregateSubmission(STUDENT_ID, COURSE_ID)).isNull();
    }

    @Test
    @DisplayName("同步：方案构成项为空字符串时按无构成项处理")
    void handlesBlankComponentsJson() {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(COURSE_ID);
        policy.setComponents("   ");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);

        com.aicourse.assessment.model.GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isZero();
        assertThat(result.getNotes()).isNotEmpty();
    }

    @Test
    @DisplayName("同步：方案存在但主键缺失时按无方案处理")
    void handlesPolicyWithoutId() {
        GradePolicy policy = new GradePolicy();
        policy.setCourseId(COURSE_ID);
        policy.setComponents("[{\"key\":\"exam\",\"weight\":100}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);

        com.aicourse.assessment.model.GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isZero();
        assertThat(result.getNotes()).isNotEmpty();
    }

    @Test
    @DisplayName("同步：选课记录缺学生ID时跳过该条，不影响其他学生汇总")
    void skipsEnrollmentWithoutStudent() {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(COURSE_ID);
        policy.setComponents("[{\"key\":\"exam\",\"weight\":100}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(session(1L, 1L, "88.00", "88", LocalDateTime.of(2026, 12, 1, 9, 0))));

        com.aicourse.enrollment.model.CourseEnrollment empty = new com.aicourse.enrollment.model.CourseEnrollment();
        com.aicourse.enrollment.model.CourseEnrollment valid = new com.aicourse.enrollment.model.CourseEnrollment();
        valid.setStudentId(STUDENT_ID);
        when(courseEnrollmentMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(empty, valid));

        java.util.Map<String, Object> summary = component.syncCourse(COURSE_ID);
        assertThat(summary.get("students")).isEqualTo(1);
        assertThat(summary.get("syncedDimensions")).isEqualTo(1);
    }

    @Test
    @DisplayName("同步：方案构成项为 null 时按无构成项处理")
    void handlesNullComponentsField() {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(COURSE_ID);
        policy.setComponents(null);
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);

        com.aicourse.assessment.model.GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isZero();
        assertThat(result.getNotes()).isNotEmpty();
    }

    @Test
    @DisplayName("最新记录判定：记录缺 ID 时按「不更新」处理，不依赖空指针")
    void handlesRecordsWithoutId() {
        LocalDateTime base = LocalDateTime.of(2026, 12, 1, 9, 0);
        Submission noId = submission(null, 1L, "50", base);
        Submission withId = submission(9L, 1L, "50", base);
        assertThat(GradeRecency.isLaterSubmission(noId, withId)).isFalse();
        assertThat(GradeRecency.isLaterSubmission(withId, noId)).isFalse();

        Submission untimedNoId = submission(null, 1L, "50", null);
        assertThat(GradeRecency.isLaterSubmission(untimedNoId, untimedNoId)).isFalse();

        ExamSession sessionNoId = session(null, 1L, "50.00", "50", base);
        ExamSession sessionWithId = session(9L, 1L, "50.00", "50", base);
        assertThat(GradeRecency.isLaterSession(sessionNoId, sessionWithId)).isFalse();
        assertThat(GradeRecency.isLaterSession(sessionWithId, sessionNoId)).isFalse();

        ExamSession sessionUntimedNoId = session(null, 1L, "50.00", "50", null);
        assertThat(GradeRecency.isLaterSession(sessionUntimedNoId, sessionUntimedNoId)).isFalse();
    }

    // ==================== 夹具 ====================

    private ExamPaper paper(Long id) {
        ExamPaper paper = new ExamPaper();
        paper.setId(id);
        paper.setCourseId(COURSE_ID);
        return paper;
    }

    private ExamSession session(Long id, Long paperId, String percentage, String totalScore, LocalDateTime submitTime) {
        ExamSession session = new ExamSession();
        session.setId(id);
        session.setExamPaperId(paperId);
        session.setStudentId(STUDENT_ID);
        session.setStatus(ExamSessionStatus.GRADED);
        session.setPercentage(new BigDecimal(percentage));
        session.setTotalScore(totalScore == null ? null : new BigDecimal(totalScore));
        session.setSubmitTime(submitTime);
        return session;
    }

    private Submission submission(Long id, Long taskId, String score, LocalDateTime gradedAt) {
        Submission submission = new Submission();
        submission.setId(id);
        submission.setTaskId(taskId);
        submission.setStudentId(STUDENT_ID);
        submission.setStatus(SubmissionStatus.GRADED);
        submission.setScore(score == null ? null : new BigDecimal(score));
        submission.setGradedAt(gradedAt);
        return submission;
    }

    /** 未使用的列表类型占位，避免 import 被判为冗余。 */
    @SuppressWarnings("unused")
    private static final List<String> UNUSED = List.of();
}
