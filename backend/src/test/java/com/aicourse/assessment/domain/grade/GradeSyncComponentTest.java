package com.aicourse.assessment.domain.grade;

import com.aicourse.assessment.model.constant.ExamSessionStatus;
import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.learning.model.ChapterQuizAttempt;
import com.aicourse.learning.model.ClassroomQuizActivity;
import com.aicourse.learning.model.ClassroomQuizAnswer;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.course.model.CourseGroupMember;
import com.aicourse.communication.model.DiscussionPost;
import com.aicourse.communication.model.DiscussionTopic;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.model.GradeItem;
import com.aicourse.assessment.model.GradePolicy;
import com.aicourse.assessment.model.GroupTask;
import com.aicourse.assessment.model.GroupTaskSubmission;
import com.aicourse.learning.model.SignIn;
import com.aicourse.learning.model.SignInRecord;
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
import com.aicourse.assessment.model.GradeSyncResultVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 过程性成绩自动汇总组件单测（P0-7）。
 *
 * <p>覆盖：考试/作业两条聚合链路、同来源多次取最新、维度双轨匹配（source 优先、key 回退）、
 * 无自动来源维度交教师手工、来源消失时只清空自动汇总行而不动教师手工行。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("过程性成绩自动汇总")
class GradeSyncComponentTest {

    private static final Long POLICY_ID = 580031L;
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
    private ClassroomQuizGradeAggregator classroomQuizAggregator;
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
        // Lambda 条件构造需要实体元数据缓存；无 Spring 上下文时手动初始化。
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), GradeItem.class);
        for (Class<?> entity : List.of(ChapterItem.class, ChapterItemProgress.class,
                ChapterQuizAttempt.class, ClassroomQuizActivity.class, ClassroomQuizAnswer.class,
                SignIn.class, SignInRecord.class,
                GroupTask.class, GroupTaskSubmission.class, CourseGroupMember.class,
                DiscussionTopic.class, DiscussionPost.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), entity);
        }
        classroomQuizAggregator = new ClassroomQuizGradeAggregator(
                classroomQuizActivityMapper, classroomQuizAnswerMapper);
        component = new GradeSyncComponent(gradeService, gradeItemMapper, taskMapper, submissionMapper,
                examPaperMapper, examSessionMapper, courseEnrollmentMapper,
                chapterQuizAttemptMapper, chapterItemMapper, chapterItemProgressMapper,
                classroomQuizAggregator,
                signInMapper, signInRecordMapper, groupTaskMapper, groupTaskSubmissionMapper,
                courseGroupMemberMapper, discussionTopicMapper, discussionPostMapper,
                new ObjectMapper());
    }

    @Test
    @DisplayName("随堂练习聚合：只取已关闭活动，按百分比平均，未提交不按 0")
    void aggregatesClosedClassroomQuizOnly() {
        ClassroomQuizActivity closed = new ClassroomQuizActivity();
        closed.setId(1L);
        closed.setCourseId(COURSE_ID);
        closed.setStatus(ClassroomQuizActivity.STATUS_CLOSED);
        when(classroomQuizActivityMapper.selectList(any()))
                .thenReturn(List.of(closed));
        ClassroomQuizAnswer first = new ClassroomQuizAnswer();
        first.setId(11L);
        first.setScore(new BigDecimal("8"));
        first.setFullScore(new BigDecimal("10"));
        first.setSubmittedAt(LocalDateTime.now().minusMinutes(2));
        ClassroomQuizAnswer second = new ClassroomQuizAnswer();
        second.setId(12L);
        second.setScore(new BigDecimal("6"));
        second.setFullScore(new BigDecimal("10"));
        second.setSubmittedAt(LocalDateTime.now());
        when(classroomQuizAnswerMapper.selectList(any())).thenReturn(List.of(first, second));

        GradeSyncComponent.Aggregate aggregate =
                classroomQuizAggregator.aggregate(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo("70.00");
        assertThat(aggregate.sourceId()).isEqualTo(12L);
        assertThat(AutoSource.resolve(Map.of("key", "practice", "source", "classroom_quiz")))
                .isEqualTo(AutoSource.CLASSROOM_QUIZ);
    }

    // ==================== 维度匹配 ====================

    @Test
    @DisplayName("维度匹配：source 优先于 key；无 source 时按 key 别名回退")
    void resolvesSourceBySourceThenKey() {
        assertThat(AutoSource.resolve(Map.of("key", "anything", "source", "exam")))
                .isEqualTo(AutoSource.EXAM);
        assertThat(AutoSource.resolve(Map.of("key", "anything", "source", "submission")))
                .isEqualTo(AutoSource.SUBMISSION);
        // 存量方案只有 key：靠别名回退才能自动汇总
        assertThat(AutoSource.resolve(Map.of("key", "exam")))
                .isEqualTo(AutoSource.EXAM);
        assertThat(AutoSource.resolve(Map.of("key", "assignment")))
                .isEqualTo(AutoSource.SUBMISSION);
        // 前端默认模板的 SIGN_IN / sign_in 必须能解析，否则「出勤 10%」永远只能手工录
        assertThat(AutoSource.resolve(Map.of("key", "SIGN_IN", "source", "sign_in")))
                .isEqualTo(AutoSource.SIGN_IN);
        assertThat(AutoSource.resolve(Map.of("key", "QUIZ", "source", "quiz")))
                .isEqualTo(AutoSource.QUIZ);
        assertThat(AutoSource.resolve(Map.of("key", "TASK_POINT", "source", "task_point")))
                .isEqualTo(AutoSource.TASK_POINT);
        assertThat(AutoSource.resolve(Map.of("key", "attendance")))
                .isEqualTo(AutoSource.SIGN_IN);
        assertThat(AutoSource.resolve(Map.of("key", "DISCUSSION", "source", "discussion_participation")))
                .isEqualTo(AutoSource.DISCUSSION_PARTICIPATION);
        assertThat(AutoSource.resolve(Map.of("key", "DISCUSSION", "source", "discussion_score")))
                .isEqualTo(AutoSource.DISCUSSION_QUALITY);
        // 综合维度与未知 source 没有自动来源
        assertThat(AutoSource.resolve(Map.of("key", "usual"))).isNull();
        assertThat(AutoSource.resolve(Map.of("key", "peer", "source", "peer_review"))).isNull();
        assertThat(AutoSource.resolve(null)).isNull();
    }

    // ==================== 考试聚合 ====================

    @Test
    @DisplayName("考试维度：跨卷取最新一场已判分的百分比平均")
    void aggregatesExamDimension() {
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(paper(1L), paper(2L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                session(1L, 1L, "80.00", "80", LocalDateTime.of(2026, 12, 1, 10, 0)),
                session(2L, 2L, "100.00", "100", LocalDateTime.of(2026, 12, 2, 10, 0))));

        GradeSyncComponent.Aggregate aggregate = component.aggregateExam(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("90.00"));
        assertThat(aggregate.rawScore()).isEqualByComparingTo(new BigDecimal("90.00"));
        assertThat(aggregate.remark()).contains("2 场");
    }

    @Test
    @DisplayName("考试维度：同一试卷多次作答只取最新一场")
    void keepsLatestSessionPerPaper() {
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                session(1L, 1L, "40.00", "40", LocalDateTime.of(2026, 12, 1, 10, 0)),
                session(2L, 1L, "90.00", "90", LocalDateTime.of(2026, 12, 3, 10, 0))));

        GradeSyncComponent.Aggregate aggregate = component.aggregateExam(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("90.00"));
    }

    @Test
    @DisplayName("考试维度：没有已判分会话时无聚合结果")
    void noExamAggregateWithoutGradedSessions() {
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        assertThat(component.aggregateExam(STUDENT_ID, COURSE_ID)).isNull();
    }

    // ==================== 作业聚合 ====================

    @Test
    @DisplayName("作业维度：跨任务取得分百分比平均，原始分取平均")
    void aggregatesSubmissionDimension() {
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                task(1L, "100"), task(2L, "50")));
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                submission(1L, 1L, "90", LocalDateTime.of(2026, 12, 1, 9, 0)),
                submission(2L, 2L, "45", LocalDateTime.of(2026, 12, 1, 10, 0))));

        GradeSyncComponent.Aggregate aggregate = component.aggregateSubmission(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("90.00"));
        assertThat(aggregate.rawScore()).isEqualByComparingTo(new BigDecimal("67.50"));
        assertThat(aggregate.remark()).contains("2 个任务");
    }

    @Test
    @DisplayName("作业维度：同一任务重做只取最新一次已批改")
    void keepsLatestSubmissionPerTask() {
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(task(1L, "100")));
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                submission(1L, 1L, "30", LocalDateTime.of(2026, 12, 1, 9, 0)),
                submission(2L, 1L, "80", LocalDateTime.of(2026, 12, 2, 9, 0))));

        GradeSyncComponent.Aggregate aggregate = component.aggregateSubmission(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("80.00"));
    }

    @Test
    @DisplayName("作业维度：非作业类型任务不计入")
    void ignoresNonAssignmentTasks() {
        Task quiz = task(1L, "100");
        quiz.setTaskType("quiz");
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(quiz));
        assertThat(component.aggregateSubmission(STUDENT_ID, COURSE_ID)).isNull();
    }

    // ==================== 测验 / 任务点 / 签到聚合 ====================

    @Test
    @DisplayName("测验维度：同一任务点取最高一次，跨任务点取最高百分比平均")
    void aggregatesQuizDimension() {
        when(chapterQuizAttemptMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                quizAttempt(1L, 10L, "60", "100"),
                quizAttempt(2L, 10L, "90", "100"),
                quizAttempt(3L, 11L, "8", "10")));

        GradeSyncComponent.Aggregate aggregate = component.aggregateQuiz(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("85.00"));
        assertThat(aggregate.remark()).contains("2 个任务点");
    }

    @Test
    @DisplayName("测验维度：满分缺失或为 0 的脏数据不计，全部脏数据时无结果")
    void skipsBrokenQuizAttempts() {
        when(chapterQuizAttemptMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                quizAttempt(1L, 10L, "60", "0"),
                quizAttempt(2L, null, "60", "100"),
                quizAttempt(3L, 11L, null, "100")));

        assertThat(component.aggregateQuiz(STUDENT_ID, COURSE_ID)).isNull();
    }

    @Test
    @DisplayName("任务点维度：按已发布任务点的完成率计分")
    void aggregatesTaskPointDimension() {
        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                item(1L, true, true), item(2L, true, true), item(3L, true, true)));
        when(chapterItemProgressMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                progress(1L, 1L, true), progress(2L, 2L, true)));

        GradeSyncComponent.Aggregate aggregate = component.aggregateTaskPoint(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("66.67"));
        assertThat(aggregate.remark()).contains("2/3");
    }

    @Test
    @DisplayName("任务点维度：完全没有进度、或课程未配置任务点时无结果")
    void noTaskPointAggregateWithoutProgressOrItems() {
        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        assertThat(component.aggregateTaskPoint(STUDENT_ID, COURSE_ID)).isNull();

        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(item(1L, true, true)));
        when(chapterItemProgressMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        assertThat(component.aggregateTaskPoint(STUDENT_ID, COURSE_ID)).isNull();
    }

    @Test
    @DisplayName("签到维度：已结束签到中签到/迟到算出勤，请假不计分母")
    void aggregatesSignInDimension() {
        when(signInMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                closedSignIn(1L), closedSignIn(2L), closedSignIn(3L)));
        when(signInRecordMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                signInRecord(1L, 1L, SignInRecord.STATUS_SIGNED),
                signInRecord(2L, 2L, SignInRecord.STATUS_LATE),
                signInRecord(3L, 3L, SignInRecord.STATUS_LEAVE)));

        GradeSyncComponent.Aggregate aggregate = component.aggregateSignIn(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(aggregate.remark()).contains("2/2");
    }

    @Test
    @DisplayName("签到维度：缺勤计入分母；无已结束签到或全部请假时无结果")
    void signInDimensionCountsAbsence() {
        when(signInMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                closedSignIn(1L), closedSignIn(2L)));
        when(signInRecordMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                signInRecord(1L, 1L, SignInRecord.STATUS_SIGNED),
                signInRecord(2L, 2L, SignInRecord.STATUS_ABSENT)));
        assertThat(component.aggregateSignIn(STUDENT_ID, COURSE_ID).score())
                .isEqualByComparingTo(new BigDecimal("50.00"));

        when(signInMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        assertThat(component.aggregateSignIn(STUDENT_ID, COURSE_ID)).isNull();

        when(signInMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(closedSignIn(1L)));
        when(signInRecordMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(signInRecord(1L, 1L, SignInRecord.STATUS_LEAVE)));
        assertThat(component.aggregateSignIn(STUDENT_ID, COURSE_ID)).isNull();
    }

    // ==================== 分组任务聚合 ====================

    @Test
    @DisplayName("分组任务维度：按学生所在小组的已评分提交百分比平均")
    void aggregatesGroupTaskDimension() {
        when(courseGroupMemberMapper.selectOne(any(Wrapper.class))).thenReturn(groupMember(7L));
        when(groupTaskMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                groupTask(1L, "100"), groupTask(2L, "50")));
        when(groupTaskSubmissionMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                groupTaskSubmission(11L, 1L, "80", LocalDateTime.of(2026, 12, 1, 9, 0)),
                groupTaskSubmission(12L, 2L, "40", LocalDateTime.of(2026, 12, 2, 9, 0))));

        GradeSyncComponent.Aggregate aggregate = component.aggregateGroupTask(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("80.00"));
        assertThat(aggregate.rawScore()).isEqualByComparingTo(new BigDecimal("60.00"));
        assertThat(aggregate.remark()).contains("2 个已评分任务");
    }

    @Test
    @DisplayName("分组任务维度：未分组、未评分或任务无满分时不计入")
    void groupTaskDimensionSkipsMissingData() {
        when(courseGroupMemberMapper.selectOne(any(Wrapper.class))).thenReturn(null);
        assertThat(component.aggregateGroupTask(STUDENT_ID, COURSE_ID)).isNull();

        when(courseGroupMemberMapper.selectOne(any(Wrapper.class))).thenReturn(groupMember(7L));
        when(groupTaskMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(groupTask(1L, "100")));
        when(groupTaskSubmissionMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        assertThat(component.aggregateGroupTask(STUDENT_ID, COURSE_ID)).isNull();
    }

    // ==================== 讨论聚合 ====================

    @Test
    @DisplayName("讨论参与维度：发起或回复过的话题数 / 课程话题总数")
    void aggregatesDiscussionParticipation() {
        when(discussionTopicMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                discussionTopic(1L, STUDENT_ID), discussionTopic(2L, 99L), discussionTopic(3L, 99L)));
        when(discussionPostMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                discussionPost(11L, 2L, STUDENT_ID, null), discussionPost(12L, 3L, STUDENT_ID, null)));

        GradeSyncComponent.Aggregate aggregate =
                component.aggregateDiscussionParticipation(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(aggregate.rawScore()).isEqualByComparingTo(new BigDecimal("3"));
        assertThat(aggregate.remark()).contains("3/3 个话题");
    }

    @Test
    @DisplayName("讨论质量维度：只取已评分回复的平均，无评分时不合成 0 分")
    void aggregatesDiscussionQuality() {
        when(discussionTopicMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(discussionTopic(1L, 99L)));
        when(discussionPostMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                discussionPost(11L, 1L, STUDENT_ID, new BigDecimal("80")),
                discussionPost(12L, 1L, STUDENT_ID, new BigDecimal("90"))));

        GradeSyncComponent.Aggregate aggregate =
                component.aggregateDiscussionQuality(STUDENT_ID, COURSE_ID);

        assertThat(aggregate).isNotNull();
        assertThat(aggregate.score()).isEqualByComparingTo(new BigDecimal("85.00"));
        assertThat(aggregate.rawScore()).isEqualByComparingTo(new BigDecimal("2"));
        assertThat(aggregate.remark()).contains("2 条已评分回复");
    }

    @Test
    @DisplayName("讨论维度：无话题或无评分回复时返回空，不写 0 分")
    void discussionDimensionsSkipMissingData() {
        when(discussionTopicMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        assertThat(component.aggregateDiscussionParticipation(STUDENT_ID, COURSE_ID)).isNull();
        assertThat(component.aggregateDiscussionQuality(STUDENT_ID, COURSE_ID)).isNull();

        when(discussionTopicMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(discussionTopic(1L, 99L)));
        when(discussionPostMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        assertThat(component.aggregateDiscussionParticipation(STUDENT_ID, COURSE_ID)).isNotNull();
        assertThat(component.aggregateDiscussionQuality(STUDENT_ID, COURSE_ID)).isNull();
    }

    private DiscussionTopic discussionTopic(Long id, Long creatorId) {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(id);
        topic.setCreatorId(creatorId);
        return topic;
    }

    private DiscussionPost discussionPost(Long id, Long topicId, Long authorId, BigDecimal score) {
        DiscussionPost post = new DiscussionPost();
        post.setId(id);
        post.setTopicId(topicId);
        post.setAuthorId(authorId);
        post.setScore(score);
        post.setScoredAt(score == null ? null : LocalDateTime.of(2026, 12, 1, 9, 0));
        return post;
    }

    // ==================== 同步写入 ====================

    @Test
    @DisplayName("同步：自动维度写入明细，手工维度不写并回执提示")
    void syncWritesAutoDimensionsOnly() {
        GradePolicy policy = policy("[{\"key\":\"usual\",\"name\":\"日常\",\"weight\":30},"
                + "{\"key\":\"assignment\",\"name\":\"作业\",\"weight\":30},"
                + "{\"key\":\"exam\",\"name\":\"考试\",\"weight\":40}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(task(1L, "100")));
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(submission(1L, 1L, "90", LocalDateTime.of(2026, 12, 1, 9, 0))));
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(session(1L, 1L, "70.00", "70", LocalDateTime.of(2026, 12, 1, 10, 0))));

        GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);

        assertThat(result.getSyncedDimensions()).isEqualTo(2);
        assertThat(result.getManualDimensions()).containsExactly("usual");
        verify(gradeService).upsertItem(eq(POLICY_ID), eq(STUDENT_ID), eq("assignment"),
                eq(new BigDecimal("90.00")), eq(new BigDecimal("90.00")), anyLong(), isNull(),
                anyString());
        verify(gradeService).upsertItem(eq(POLICY_ID), eq(STUDENT_ID), eq("exam"),
                eq(new BigDecimal("70.00")), eq(new BigDecimal("70.00")), anyLong(), isNull(),
                anyString());
        verify(gradeService, never()).upsertItem(eq(POLICY_ID), eq(STUDENT_ID), eq("usual"),
                any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("同步：讨论参与与讨论质量维度进入总评明细")
    void syncWritesDiscussionDimensions() {
        GradePolicy policy = policy("[{\"key\":\"DISCUSSION_PARTICIPATION\",\"name\":\"讨论参与\",\"weight\":10,\"source\":\"discussion_participation\"},"
                + "{\"key\":\"DISCUSSION\",\"name\":\"讨论质量\",\"weight\":20,\"source\":\"discussion_score\"}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        when(discussionTopicMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                discussionTopic(1L, STUDENT_ID), discussionTopic(2L, 99L)));
        when(discussionPostMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                discussionPost(11L, 2L, STUDENT_ID, null),
                discussionPost(12L, 2L, STUDENT_ID, new BigDecimal("88"))));

        GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);

        assertThat(result.getSyncedDimensions()).isEqualTo(2);
        verify(gradeService).upsertItem(eq(POLICY_ID), eq(STUDENT_ID), eq("DISCUSSION_PARTICIPATION"),
                eq(new BigDecimal("100.00")), eq(new BigDecimal("2")), isNull(), isNull(), anyString());
        verify(gradeService).upsertItem(eq(POLICY_ID), eq(STUDENT_ID), eq("DISCUSSION"),
                eq(new BigDecimal("88.00")), eq(new BigDecimal("1")), anyLong(), isNull(), anyString());
    }

    @Test
    @DisplayName("同步：课程无成绩方案时给出提示且不写明细")
    void syncWithoutPolicyIsNoop() {
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(null);
        GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isZero();
        assertThat(result.getNotes()).isNotEmpty();
        verify(gradeService, never()).upsertItem(anyLong(), anyLong(), anyString(),
                any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("同步：方案没有构成项时跳过")
    void syncWithoutComponentsIsNoop() {
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy("[]"));
        GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isZero();
        verify(gradeService, never()).upsertItem(anyLong(), anyLong(), anyString(),
                any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("同步：来源消失时清空自动汇总行，不动教师手工录入的行")
    void clearsOnlyAutoRowsWhenSourceDisappears() {
        GradePolicy policy = policy("[{\"key\":\"exam\",\"name\":\"考试\",\"weight\":40}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(gradeItemMapper.selectOne(any(Wrapper.class))).thenReturn(autoRow("自动汇总：考试维度按 1 场已判分会话的最新一次平均"));

        GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);

        assertThat(result.getClearedDimensions()).isEqualTo(1);
        verify(gradeItemMapper).update(isNull(), any(
                com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("同步：来源消失但既有行是教师手工录入时不覆盖")
    void keepsManualRowWhenSourceDisappears() {
        GradePolicy policy = policy("[{\"key\":\"exam\",\"name\":\"考试\",\"weight\":40}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(gradeItemMapper.selectOne(any(Wrapper.class))).thenReturn(autoRow("教师线下阅卷补录"));

        GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);

        assertThat(result.getClearedDimensions()).isZero();
        verify(gradeItemMapper, never()).update(any(), any(
                com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("全班重算：按在读学生逐个汇总并回执统计")
    void syncCourseAggregatesAllEnrolledStudents() {
        GradePolicy policy = policy("[{\"key\":\"exam\",\"name\":\"考试\",\"weight\":40}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        CourseEnrollment first = new CourseEnrollment();
        first.setStudentId(1L);
        CourseEnrollment second = new CourseEnrollment();
        second.setStudentId(2L);
        when(courseEnrollmentMapper.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(first, second));
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(session(1L, 1L, "60.00", "60", LocalDateTime.of(2026, 12, 1, 10, 0))));

        java.util.Map<String, Object> summary = component.syncCourse(COURSE_ID);

        assertThat(summary.get("students")).isEqualTo(2);
        assertThat(summary.get("syncedDimensions")).isEqualTo(2);
    }

    @Test
    @DisplayName("备注标记：仅自动汇总写入的备注被识别为自动行")
    void detectsAutoRemark() {
        assertThat(GradeSyncComponent.isAutoRemark("自动汇总：考试维度按 1 场已判分会话的最新一次平均")).isTrue();
        assertThat(GradeSyncComponent.isAutoRemark("自动汇总：暂无来源数据")).isTrue();
        assertThat(GradeSyncComponent.isAutoRemark("教师手工录入")).isFalse();
        assertThat(GradeSyncComponent.isAutoRemark(null)).isFalse();
    }

    @Test
    @DisplayName("同步：入参为空时安全返回")
    void syncWithNullArgsIsSafe() {
        assertThat(component.syncStudentCourse(null, COURSE_ID).getSyncedDimensions()).isZero();
        assertThat(component.syncStudentCourse(STUDENT_ID, null).getSyncedDimensions()).isZero();
        assertThat(component.syncCourse(null)).containsEntry("students", 0);
    }

    @Test
    @DisplayName("同步：方案构成项 JSON 非法时安全跳过")
    void syncWithBrokenComponentsJson() {
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy("{not-json"));
        GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);
        assertThat(result.getSyncedDimensions()).isZero();
        assertThat(result.getNotes()).isNotEmpty();
    }

    @Test
    @DisplayName("同步：五类自动来源一次汇总，各自写入对应维度")
    void syncWritesAllFiveAutoSources() {
        GradePolicy policy = policy("[{\"key\":\"attendance\",\"name\":\"出勤\",\"weight\":10,\"source\":\"sign_in\"},"
                + "{\"key\":\"quiz\",\"name\":\"测验\",\"weight\":20,\"source\":\"quiz\"},"
                + "{\"key\":\"task_point\",\"name\":\"任务点\",\"weight\":10,\"source\":\"task_point\"},"
                + "{\"key\":\"assignment\",\"name\":\"作业\",\"weight\":30,\"source\":\"submission\"},"
                + "{\"key\":\"exam\",\"name\":\"考试\",\"weight\":30,\"source\":\"exam\"}]");
        when(gradeService.getPolicy(COURSE_ID)).thenReturn(policy);
        when(signInMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(closedSignIn(1L)));
        when(signInRecordMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(signInRecord(1L, 1L, SignInRecord.STATUS_SIGNED)));
        when(chapterQuizAttemptMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(quizAttempt(1L, 11L, "8", "10")));
        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(item(1L, true, true)));
        when(chapterItemProgressMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(progress(1L, 1L, true)));
        when(taskMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(task(1L, "100")));
        when(submissionMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(submission(1L, 1L, "90", LocalDateTime.of(2026, 12, 1, 9, 0))));
        when(examPaperMapper.selectList(any(Wrapper.class))).thenReturn(Collections.singletonList(paper(1L)));
        when(examSessionMapper.selectList(any(Wrapper.class))).thenReturn(
                Collections.singletonList(session(1L, 1L, "70.00", "70", LocalDateTime.of(2026, 12, 1, 10, 0))));

        GradeSyncResultVO result = component.syncStudentCourse(STUDENT_ID, COURSE_ID);

        assertThat(result.getSyncedDimensions()).isEqualTo(5);
        assertThat(result.getManualDimensions()).isEmpty();
        verify(gradeService).upsertItem(eq(POLICY_ID), eq(STUDENT_ID), eq("attendance"),
                eq(new BigDecimal("100.00")), any(), any(), isNull(), anyString());
        verify(gradeService).upsertItem(eq(POLICY_ID), eq(STUDENT_ID), eq("quiz"),
                eq(new BigDecimal("80.00")), isNull(), any(), isNull(), anyString());
        verify(gradeService).upsertItem(eq(POLICY_ID), eq(STUDENT_ID), eq("task_point"),
                eq(new BigDecimal("100.00")), any(), any(), isNull(), anyString());
    }

    // ==================== 夹具 ====================

    private GradePolicy policy(String components) {
        GradePolicy policy = new GradePolicy();
        policy.setId(POLICY_ID);
        policy.setCourseId(COURSE_ID);
        policy.setName("network-standard");
        policy.setComponents(components);
        return policy;
    }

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
        session.setTotalScore(new BigDecimal(totalScore));
        session.setSubmitTime(submitTime);
        return session;
    }

    private Task task(Long id, String maxScore) {
        Task task = new Task();
        task.setId(id);
        task.setCourseId(COURSE_ID);
        task.setTaskType("assignment");
        task.setMaxScore(new BigDecimal(maxScore));
        return task;
    }

    private Submission submission(Long id, Long taskId, String score, LocalDateTime gradedAt) {
        Submission submission = new Submission();
        submission.setId(id);
        submission.setTaskId(taskId);
        submission.setStudentId(STUDENT_ID);
        submission.setStatus(SubmissionStatus.GRADED);
        submission.setScore(new BigDecimal(score));
        submission.setGradedAt(gradedAt);
        return submission;
    }

    private ChapterQuizAttempt quizAttempt(Long id, Long itemId, String total, String full) {
        ChapterQuizAttempt attempt = new ChapterQuizAttempt();
        attempt.setId(id);
        attempt.setItemId(itemId);
        attempt.setCourseId(COURSE_ID);
        attempt.setStudentId(STUDENT_ID);
        attempt.setTotalScore(total == null ? null : new BigDecimal(total));
        attempt.setFullScore(full == null ? null : new BigDecimal(full));
        return attempt;
    }

    private ChapterItem item(Long id, boolean taskPoint, boolean published) {
        ChapterItem item = new ChapterItem();
        item.setId(id);
        item.setCourseId(COURSE_ID);
        item.setIsTaskPoint(taskPoint);
        item.setIsPublished(published);
        return item;
    }

    private ChapterItemProgress progress(Long id, Long itemId, boolean completed) {
        ChapterItemProgress progress = new ChapterItemProgress();
        progress.setId(id);
        progress.setItemId(itemId);
        progress.setCourseId(COURSE_ID);
        progress.setStudentId(STUDENT_ID);
        progress.setCompleted(completed);
        return progress;
    }

    private SignIn closedSignIn(Long id) {
        SignIn signIn = new SignIn();
        signIn.setId(id);
        signIn.setCourseId(COURSE_ID);
        signIn.setStatus(SignIn.STATUS_CLOSED);
        return signIn;
    }

    private SignInRecord signInRecord(Long id, Long signInId, String status) {
        SignInRecord record = new SignInRecord();
        record.setId(id);
        record.setSignInId(signInId);
        record.setStudentId(STUDENT_ID);
        record.setStatus(status);
        return record;
    }

    private CourseGroupMember groupMember(Long groupId) {
        CourseGroupMember member = new CourseGroupMember();
        member.setGroupId(groupId);
        member.setCourseId(COURSE_ID);
        member.setStudentId(STUDENT_ID);
        return member;
    }

    private GroupTask groupTask(Long id, String maxScore) {
        GroupTask task = new GroupTask();
        task.setId(id);
        task.setCourseId(COURSE_ID);
        task.setStatus("PUBLISHED");
        task.setMaxScore(new BigDecimal(maxScore));
        return task;
    }

    private GroupTaskSubmission groupTaskSubmission(Long id, Long taskId, String score, LocalDateTime gradedAt) {
        GroupTaskSubmission submission = new GroupTaskSubmission();
        submission.setId(id);
        submission.setTaskId(taskId);
        submission.setCourseId(COURSE_ID);
        submission.setGroupId(7L);
        submission.setStatus("GRADED");
        submission.setScore(new BigDecimal(score));
        submission.setGradedAt(gradedAt);
        return submission;
    }

    private GradeItem autoRow(String remark) {        GradeItem item = new GradeItem();
        item.setPolicyId(POLICY_ID);
        item.setStudentId(STUDENT_ID);
        item.setComponentKey("exam");
        item.setScore(new BigDecimal("88.00"));
        item.setRemark(remark);
        return item;
    }
}
