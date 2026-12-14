package com.aicourse.learning.domain;

import com.aicourse.learning.model.ClassroomQuizActivity;
import com.aicourse.learning.model.ClassroomQuizAnswer;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.learning.infrastructure.ClassroomQuizActivityMapper;
import com.aicourse.learning.infrastructure.ClassroomQuizAnswerMapper;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent;
import com.aicourse.assessment.domain.question.QuestionGradingComponent;
import com.aicourse.learning.model.ClassroomQuizVOs;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("随堂练习服务")
class ClassroomQuizServiceImplTest {

    @Mock private ClassroomQuizActivityMapper activityMapper;
    @Mock private ClassroomQuizAnswerMapper answerMapper;
    @Mock private CourseEnrollmentMapper enrollmentMapper;
    @Mock private QuestionService questionService;
    @Mock private WrongQuestionService wrongQuestionService;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private GradeAutoRecalcComponent gradeAutoRecalc;
    @Mock private Authentication auth;

    private ClassroomQuizServiceImpl service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                ClassroomQuizActivity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                ClassroomQuizAnswer.class);
        service = new ClassroomQuizServiceImpl(answerMapper, enrollmentMapper, questionService,
                wrongQuestionService, new QuestionGradingComponent(), courseAccessControl, gradeAutoRecalc);
        ReflectionTestUtils.setField(service, "baseMapper", activityMapper);
        doNothing().when(courseAccessControl).assertCanManageCourseForWrite(anyLong(), any());
        doNothing().when(courseAccessControl).assertCanReadCourse(anyLong(), any());
        when(auth.getPrincipal()).thenReturn(9L);
    }

    private Question question(Long id, String type, String answer, String score) {
        Question q = new Question();
        q.setId(id);
        q.setCourseId(4178L);
        q.setType(type);
        q.setIsActive(true);
        q.setContent("题目" + id);
        q.setOptions("[\"A. 甲\",\"B. 乙\"]");
        q.setCorrectAnswers(answer);
        q.setScore(new BigDecimal(score));
        q.setDifficulty("EASY");
        return q;
    }

    private ClassroomQuizActivity activity(Long id, String status) {
        ClassroomQuizActivity a = new ClassroomQuizActivity();
        a.setId(id);
        a.setCourseId(4178L);
        a.setTeacherId(2L);
        a.setTitle("第4章 随堂练习");
        a.setQuestionIds("[101,102]");
        a.setTimeLimitSeconds(300);
        a.setStatus(status);
        a.setStartedAt(LocalDateTime.now().minusMinutes(1));
        return a;
    }

    @Test
    @DisplayName("发起：只允许本课程启用客观题，落库为 OPEN")
    void create_ok() {
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5"),
                        question(102L, "TRUE_FALSE", "TRUE", "5")));
        when(activityMapper.insert(any(ClassroomQuizActivity.class))).thenReturn(1);

        ClassroomQuizVOs.ActivityVO vo = service.create(4178L, " 第4章 随堂练习 ",
                List.of(101L, 102L), 120, 2L, auth);

        assertThat(vo.getTitle()).isEqualTo("第4章 随堂练习");
        assertThat(vo.getStatus()).isEqualTo(ClassroomQuizActivity.STATUS_OPEN);
        assertThat(vo.getQuestionCount()).isEqualTo(2);
        assertThat(vo.getTimeLimitSeconds()).isEqualTo(120);
        verify(activityMapper).insert(any(ClassroomQuizActivity.class));
    }

    @Test
    @DisplayName("发起：主观题拒绝")
    void create_rejectsEssay() {
        when(questionService.listByIds(List.of(101L)))
                .thenReturn(List.of(question(101L, "ESSAY", "参考答案", "10")));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.create(4178L, "练习", List.of(101L), 120, 2L, auth));
        assertThat(ex.getMessage()).contains("客观题");
        verify(activityMapper, never()).insert(any(ClassroomQuizActivity.class));
    }

    @Test
    @DisplayName("提交：逐题判分、错题入本、百分比正确")
    void submit_gradesAndRecordsWrong() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_OPEN));
        when(answerMapper.selectCount(any())).thenReturn(0L);
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5"),
                        question(102L, "TRUE_FALSE", "TRUE", "5")));
        when(answerMapper.insert(any(ClassroomQuizAnswer.class))).thenReturn(1);

        ClassroomQuizVOs.SubmitResultVO vo = service.submit(1L,
                Map.of(101L, "A", 102L, "FALSE"), 30, auth);

        assertThat(vo.getScore()).isEqualByComparingTo("5");
        assertThat(vo.getFullScore()).isEqualByComparingTo("10");
        assertThat(vo.getPercentage()).isEqualByComparingTo("50.00");
        assertThat(vo.getCorrectCount()).isEqualTo(1);
        assertThat(vo.getQuestions()).hasSize(2);
        verify(wrongQuestionService).recordWrongAnswerInNewTx(9L, 102L, 4178L, "FALSE", "CLASSROOM_QUIZ");
        verify(questionService).recordAnswerStats(101L, true);
        verify(questionService).recordAnswerStats(102L, false);
    }

    @Test
    @DisplayName("提交：重复作答拒绝")
    void submit_duplicateRejected() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_OPEN));
        when(answerMapper.selectCount(any())).thenReturn(1L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.submit(1L, Map.of(101L, "A"), 10, auth));
        assertThat(ex.getMessage()).contains("已提交");
    }

    @Test
    @DisplayName("提交：活动已结束拒绝")
    void submit_closedRejected() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_CLOSED));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.submit(1L, Map.of(101L, "A"), 10, auth));
        assertThat(ex.getMessage()).contains("已结束");
    }

    @Test
    @DisplayName("结束：关闭后触发课程成绩重算")
    void close_triggersRecalc() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_OPEN));
        when(activityMapper.updateById(any(ClassroomQuizActivity.class))).thenReturn(1);
        when(answerMapper.selectList(any())).thenReturn(List.of());
        when(enrollmentMapper.selectCount(any())).thenReturn(4L);

        ClassroomQuizVOs.ActivityVO vo = service.close(1L, 2L, auth);

        assertThat(vo.getStatus()).isEqualTo(ClassroomQuizActivity.STATUS_CLOSED);
        verify(gradeAutoRecalc).recalcCourseAfterCommit(4178L);
    }

    @Test
    @DisplayName("删除：仅允许已结束活动，级联作答并重算")
    void delete_closed_removesAnswersAndRecalc() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_CLOSED));
        when(answerMapper.delete(any())).thenReturn(1);
        when(activityMapper.deleteById(1L)).thenReturn(1);

        service.delete(1L, 2L, auth);

        verify(answerMapper).delete(any());
        verify(activityMapper).deleteById(1L);
        verify(gradeAutoRecalc).recalcCourseAfterCommit(4178L);
    }

    @Test
    @DisplayName("删除：进行中活动拒绝删除")
    void delete_open_rejected() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_OPEN));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.delete(1L, 2L, auth));
        assertThat(ex.getMessage()).contains("先结束");
        verify(activityMapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("学生取题：未提交不带正确答案")
    void listForStudent_hidesAnswersBeforeSubmit() {
        when(activityMapper.selectList(any())).thenReturn(List.of(activity(1L, ClassroomQuizActivity.STATUS_OPEN)));
        when(answerMapper.selectList(any())).thenReturn(List.of());
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5"),
                        question(102L, "TRUE_FALSE", "TRUE", "5")));

        List<ClassroomQuizVOs.StudentActivityVO> rows = service.listForStudent(4178L, auth);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).isSubmitted()).isFalse();
        assertThat(rows.get(0).getQuestions().get(0).getCorrectAnswer()).isNull();
        assertThat(rows.get(0).getQuestions().get(0).getExplanation()).isNull();
    }

    @Test
    @DisplayName("学生取题：提交后从判分快照回填答案与解析")
    void listForStudent_showsAnswersAfterSubmit() {
        ClassroomQuizAnswer mine = new ClassroomQuizAnswer();
        mine.setId(3L);
        mine.setActivityId(1L);
        mine.setStudentId(9L);
        mine.setScore(new BigDecimal("5"));
        mine.setFullScore(new BigDecimal("10"));
        mine.setCorrectCount(1);
        mine.setQuestionCount(2);
        mine.setResult("[{\"questionId\":101,\"studentAnswer\":\"A\",\"correctAnswer\":\"A\","
                + "\"correct\":true,\"explanation\":\"解析\"}]");
        when(activityMapper.selectList(any())).thenReturn(List.of(activity(1L, ClassroomQuizActivity.STATUS_CLOSED)));
        when(answerMapper.selectList(any())).thenReturn(List.of(mine));
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5"),
                        question(102L, "TRUE_FALSE", "TRUE", "5")));

        List<ClassroomQuizVOs.StudentActivityVO> rows = service.listForStudent(4178L, auth);

        assertThat(rows.get(0).isSubmitted()).isTrue();
        assertThat(rows.get(0).getMyScore()).isEqualByComparingTo("5");
        assertThat(rows.get(0).getQuestions().get(0).getCorrectAnswer()).isEqualTo("A");
        assertThat(rows.get(0).getQuestions().get(0).getExplanation()).isEqualTo("解析");
    }

    @Test
    @DisplayName("分布：分数段、逐题正确率与未提交人数")
    void distribution_bucketsAndQuestionRates() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_CLOSED));
        when(enrollmentMapper.selectCount(any())).thenReturn(4L);
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5"),
                        question(102L, "TRUE_FALSE", "TRUE", "5")));
        ClassroomQuizAnswer a1 = new ClassroomQuizAnswer();
        a1.setScore(new BigDecimal("10"));
        a1.setFullScore(new BigDecimal("10"));
        a1.setResult("[{\"questionId\":101,\"studentAnswer\":\"A\",\"correct\":true},"
                + "{\"questionId\":102,\"studentAnswer\":\"TRUE\",\"correct\":true}]");
        ClassroomQuizAnswer a2 = new ClassroomQuizAnswer();
        a2.setScore(new BigDecimal("0"));
        a2.setFullScore(new BigDecimal("10"));
        a2.setResult("[{\"questionId\":101,\"studentAnswer\":\"B\",\"correct\":false},"
                + "{\"questionId\":102,\"studentAnswer\":\"\",\"correct\":false}]");
        when(answerMapper.selectList(any())).thenReturn(List.of(a1, a2));

        ClassroomQuizVOs.DistributionVO vo = service.distribution(1L, 2L, auth);

        assertThat(vo.getSubmittedCount()).isEqualTo(2);
        assertThat(vo.getNotSubmittedCount()).isEqualTo(2);
        assertThat(vo.getAveragePercentage()).isEqualByComparingTo("50.00");
        assertThat(vo.getBuckets().get(0).getCount()).isEqualTo(1);
        assertThat(vo.getBuckets().get(4).getCount()).isEqualTo(1);
        assertThat(vo.getQuestions().get(0).getAnsweredCount()).isEqualTo(2);
        assertThat(vo.getQuestions().get(0).getCorrectRate()).isEqualByComparingTo("50.00");
        assertThat(vo.getQuestions().get(1).getAnsweredCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("学生取题：课程为空拒绝，无活动返回空")
    void listForStudent_nullAndEmpty() {
        assertThrows(BusinessException.class, () -> service.listForStudent(null, auth));
        when(activityMapper.selectList(any())).thenReturn(List.of());
        assertThat(service.listForStudent(4178L, auth)).isEmpty();
    }

    @Test
    @DisplayName("学生取题：题目ID损坏只跳过，不整页失败")
    void listForStudent_malformedQuestionIds() {
        ClassroomQuizActivity broken = activity(1L, ClassroomQuizActivity.STATUS_OPEN);
        broken.setQuestionIds("not-json");
        when(activityMapper.selectList(any())).thenReturn(List.of(broken));
        when(answerMapper.selectList(any())).thenReturn(null);

        List<ClassroomQuizVOs.StudentActivityVO> rows = service.listForStudent(4178L, auth);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getQuestionCount()).isZero();
        assertThat(rows.get(0).getQuestions()).isEmpty();
    }

    @Test
    @DisplayName("学生取题：停用题目不进历史题面；超时活动不再接收")
    void listForStudent_skipsInactiveAndExpired() {
        ClassroomQuizActivity expired = activity(1L, ClassroomQuizActivity.STATUS_OPEN);
        expired.setStartedAt(LocalDateTime.now().minusMinutes(20));
        when(activityMapper.selectList(any())).thenReturn(List.of(expired));
        when(answerMapper.selectList(any())).thenReturn(List.of());
        Question inactive = question(101L, "SINGLE_CHOICE", "A", "5");
        inactive.setIsActive(false);
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(inactive, question(102L, "TRUE_FALSE", "TRUE", "5")));

        List<ClassroomQuizVOs.StudentActivityVO> rows = service.listForStudent(4178L, auth);

        assertThat(rows.get(0).isAccepting()).isFalse();
        assertThat(rows.get(0).getQuestions()).extracting(ClassroomQuizVOs.QuestionVO::getId)
                .containsExactly(102L);
    }

    @Test
    @DisplayName("学生取题：判分快照损坏时不带答案，不连累页面")
    void listForStudent_brokenSnapshot() {
        ClassroomQuizAnswer mine = new ClassroomQuizAnswer();
        mine.setActivityId(1L);
        mine.setStudentId(9L);
        mine.setResult("not-json");
        when(activityMapper.selectList(any())).thenReturn(List.of(activity(1L, ClassroomQuizActivity.STATUS_CLOSED)));
        when(answerMapper.selectList(any())).thenReturn(List.of(mine));
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5"),
                        question(102L, "TRUE_FALSE", "TRUE", "5")));

        List<ClassroomQuizVOs.StudentActivityVO> rows = service.listForStudent(4178L, auth);

        assertThat(rows.get(0).isSubmitted()).isTrue();
        assertThat(rows.get(0).getQuestions()).allMatch(q -> q.getCorrectAnswer() == null);
    }

    @Test
    @DisplayName("提交：超出限时拒绝；timeSpent 超限也拒绝")
    void submit_timeoutRejected() {
        ClassroomQuizActivity expired = activity(1L, ClassroomQuizActivity.STATUS_OPEN);
        expired.setStartedAt(LocalDateTime.now().minusMinutes(20));
        when(activityMapper.selectById(1L)).thenReturn(expired);

        BusinessException late = assertThrows(BusinessException.class,
                () -> service.submit(1L, Map.of(101L, "A"), 10, auth));
        assertThat(late.getMessage()).contains("超时");

        ClassroomQuizActivity fresh = activity(1L, ClassroomQuizActivity.STATUS_OPEN);
        when(activityMapper.selectById(1L)).thenReturn(fresh);
        BusinessException slow = assertThrows(BusinessException.class,
                () -> service.submit(1L, Map.of(101L, "A"), 400, auth));
        assertThat(slow.getMessage()).contains("超时");
    }

    @Test
    @DisplayName("提交：空作答按 0 分，未作答的错题不入错题本")
    void submit_nullAnswers_noWrongRecord() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_OPEN));
        when(answerMapper.selectCount(any())).thenReturn(0L);
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5"),
                        question(102L, "TRUE_FALSE", "TRUE", "5")));
        when(answerMapper.insert(any(ClassroomQuizAnswer.class))).thenReturn(1);

        ClassroomQuizVOs.SubmitResultVO vo = service.submit(1L, null, 10, auth);

        assertThat(vo.getScore()).isEqualByComparingTo("0");
        assertThat(vo.getPercentage()).isEqualByComparingTo("0.00");
        verify(wrongQuestionService, never()).recordWrongAnswerInNewTx(anyLong(), anyLong(),
                anyLong(), anyString(), anyString());
    }

    @Test
    @DisplayName("提交：并发唯一键冲突转成业务提示")
    void submit_duplicateKey() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_OPEN));
        when(answerMapper.selectCount(any())).thenReturn(0L);
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5"),
                        question(102L, "TRUE_FALSE", "TRUE", "5")));
        when(answerMapper.insert(any(ClassroomQuizAnswer.class)))
                .thenThrow(new DuplicateKeyException("dup"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.submit(1L, Map.of(101L, "A"), 10, auth));
        assertThat(ex.getMessage()).contains("重复");
    }

    @Test
    @DisplayName("分布：无人作答时均值为空、逐题正确率为 0")
    void distribution_emptyAnswers() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_CLOSED));
        when(enrollmentMapper.selectCount(any())).thenReturn(4L);
        when(answerMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5")));

        ClassroomQuizVOs.DistributionVO vo = service.distribution(1L, 2L, auth);

        assertThat(vo.getAverageScore()).isNull();
        assertThat(vo.getAveragePercentage()).isNull();
        assertThat(vo.getQuestions().get(0).getCorrectRate()).isEqualByComparingTo("0");
        assertThat(vo.getBuckets()).extracting(ClassroomQuizVOs.BucketVO::getCount)
                .containsExactly(0L, 0L, 0L, 0L, 0L);
    }

    @Test
    @DisplayName("分布：五档边界各归其位；空分数与坏快照跳过")
    void distribution_bucketBoundaries() {
        when(activityMapper.selectById(1L)).thenReturn(activity(1L, ClassroomQuizActivity.STATUS_CLOSED));
        when(enrollmentMapper.selectCount(any())).thenReturn(5L);
        when(questionService.listByIds(List.of(101L, 102L)))
                .thenReturn(List.of(question(101L, "SINGLE_CHOICE", "A", "5")));
        List<ClassroomQuizAnswer> rows = new ArrayList<>();
        for (String percent : List.of("60", "70", "80", "90")) {
            ClassroomQuizAnswer row = new ClassroomQuizAnswer();
            row.setScore(new BigDecimal(percent));
            row.setFullScore(new BigDecimal("100"));
            rows.add(row);
        }
        ClassroomQuizAnswer noScore = new ClassroomQuizAnswer();
        noScore.setResult("[{\"questionId\":101,\"studentAnswer\":\"A\",\"correct\":\"true\"}]");
        rows.add(noScore);
        ClassroomQuizAnswer broken = new ClassroomQuizAnswer();
        broken.setScore(new BigDecimal("100"));
        broken.setFullScore(new BigDecimal("100"));
        broken.setResult("not-json");
        rows.add(broken);
        when(answerMapper.selectList(any())).thenReturn(rows);

        ClassroomQuizVOs.DistributionVO vo = service.distribution(1L, 2L, auth);

        assertThat(vo.getBuckets()).extracting(ClassroomQuizVOs.BucketVO::getCount)
                .containsExactly(1L, 1L, 1L, 1L, 2L);
        assertThat(vo.getQuestions().get(0).getAnsweredCount()).isEqualTo(1);
        assertThat(vo.getQuestions().get(0).getCorrectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("发起：空题、重复题、超 20 题都拒绝")
    void create_rejectsBadQuestionIds() {
        assertThrows(BusinessException.class, () -> service.create(4178L, "t", null, 60, 2L, auth));
        assertThrows(BusinessException.class,
                () -> service.create(4178L, "t", List.of(101L, 101L), 60, 2L, auth));
        List<Long> many = new ArrayList<>();
        for (long i = 1; i <= 21; i++) {
            many.add(i);
        }
        assertThrows(BusinessException.class, () -> service.create(4178L, "t", many, 60, 2L, auth));
    }

    @Test
    @DisplayName("发起：题目不属于本课程/已停用/类型为空都拒绝")
    void create_rejectsForeignOrInactiveQuestion() {
        Question foreign = question(101L, "SINGLE_CHOICE", "A", "5");
        foreign.setCourseId(1L);
        when(questionService.listByIds(List.of(101L))).thenReturn(List.of(foreign));
        assertThrows(BusinessException.class,
                () -> service.create(4178L, "t", List.of(101L), 60, 2L, auth));

        Question inactive = question(101L, "SINGLE_CHOICE", "A", "5");
        inactive.setIsActive(false);
        when(questionService.listByIds(List.of(101L))).thenReturn(List.of(inactive));
        assertThrows(BusinessException.class,
                () -> service.create(4178L, "t", List.of(101L), 60, 2L, auth));

        Question noType = question(101L, null, "A", "5");
        when(questionService.listByIds(List.of(101L))).thenReturn(List.of(noType));
        assertThrows(BusinessException.class,
                () -> service.create(4178L, "t", List.of(101L), 60, 2L, auth));
    }
}
