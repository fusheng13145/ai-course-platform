package com.aicourse.service.component.assignment;

import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.assessment.domain.question.QuestionGradingComponent;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 作业题目化判分测试（P0-7）。
 *
 * <p>覆盖：客观题自动判分与错题收录、主观题不自动判分且留待教师、答案与解析仅在答错时给出、
 * 判分结果写回提交记录（作答与明细落既有 submission_data，不加表）。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("作业题目化判分")
class AssignmentQuestionComponentTest {

    private static final Long COURSE_ID = 4178L;
    private static final Long STUDENT_ID = 45L;

    @Mock private QuestionService questionService;
    @Mock private WrongQuestionService wrongQuestionService;
    @Mock private SubmissionMapper submissionMapper;

    private AssignmentQuestionComponent component;

    @BeforeEach
    void setUp() {
        component = new AssignmentQuestionComponent(questionService,
                new QuestionGradingComponent(), wrongQuestionService, submissionMapper);
    }

    @Test
    @DisplayName("客观题：答对得分、答错给正确答案与解析并收录错题")
    void gradesObjectiveQuestions() {
        Task task = task("[101,102]");
        when(questionService.listByIds(any())).thenReturn(Arrays.asList(
                choice(101L, "single", 5, "A"), choice(102L, "single", 5, "C")));

        Map<Long, String> answers = Map.of(101L, "A", 102L, "B");
        AssignmentQuestionComponent.GradeOutcome outcome = component.grade(task, STUDENT_ID, answers);

        assertThat(outcome.objectiveScore()).isEqualByComparingTo(new BigDecimal("5.00"));
        assertThat(outcome.correct()).isEqualTo(1);
        assertThat(outcome.objectiveCount()).isEqualTo(2);
        assertThat(outcome.autoFinalized()).isTrue();

        List<Map<String, Object>> rows = outcome.rows();
        assertThat(rows.get(0).get("correct")).isEqualTo(true);
        // 答对了不给正确答案与解析（泄题无意义）
        assertThat(rows.get(0)).doesNotContainKey("correctAnswer");
        assertThat(rows.get(1).get("correct")).isEqualTo(false);
        assertThat(rows.get(1).get("correctAnswer")).isEqualTo("C");
        assertThat(rows.get(1).get("explanation")).isEqualTo("因为 C 是正确答案");

        verify(wrongQuestionService).recordWrongAnswerInNewTx(STUDENT_ID, 102L, COURSE_ID, "B", "ASSIGNMENT");
    }

    @Test
    @DisplayName("主观题：不自动判分，分值留给教师，判分结果标记未评分")
    void doesNotAutoGradeSubjective() {
        Task task = task("[201]");
        when(questionService.listByIds(any())).thenReturn(
                Collections.singletonList(essay(201L, "essay", 20)));

        AssignmentQuestionComponent.GradeOutcome outcome =
                component.grade(task, STUDENT_ID, Map.of(201L, "我的作答内容"));

        assertThat(outcome.objectiveScore()).isEqualByComparingTo(new BigDecimal("0"));
        assertThat(outcome.autoFinalized()).isFalse();
        assertThat(outcome.rows().get(0).get("graded")).isEqualTo(false);
        assertThat(outcome.rows().get(0).get("subjective")).isEqualTo(true);
        assertThat((BigDecimal) outcome.rows().get(0).get("fullScore")).isEqualByComparingTo(new BigDecimal("20"));
        // 主观题不该进错题本
        verify(wrongQuestionService, never()).recordWrongAnswerInNewTx(anyLong(), anyLong(), anyLong(),
                anyString(), anyString());
    }

    @Test
    @DisplayName("混合题：客观题给分，主观题待教师，总分不自动定稿")
    void mixedPaperKeepsSubjectiveForTeacher() {
        Task task = task("[101,201]");
        when(questionService.listByIds(any())).thenReturn(Arrays.asList(
                choice(101L, "single", 5, "A"), essay(201L, "essay", 20)));

        AssignmentQuestionComponent.GradeOutcome outcome =
                component.grade(task, STUDENT_ID, Map.of(101L, "A", 201L, "作答"));

        assertThat(outcome.objectiveScore()).isEqualByComparingTo(new BigDecimal("5.00"));
        assertThat(outcome.autoFinalized()).isFalse();
        assertThat(outcome.fullScore()).isEqualByComparingTo(new BigDecimal("25.00"));
    }

    @Test
    @DisplayName("取题：不返回正确答案与解析（答案只在判分后给）")
    void questionsForStudentHidesAnswer() {
        Task task = task("[101]");
        when(questionService.listByIds(any())).thenReturn(
                Collections.singletonList(choice(101L, "single", 5, "A")));

        List<Map<String, Object>> rows = component.questionsForStudent(task);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).doesNotContainKey("correctAnswer");
        assertThat(rows.get(0)).doesNotContainKey("explanation");
        assertThat(rows.get(0).get("content")).isEqualTo("题干");
    }

    @Test
    @DisplayName("写回提交记录：作答与判分明细落既有 submission_data，全客观题直接定分")
    void appliesGradeToSubmission() {
        Task task = task("[101]");
        when(questionService.listByIds(any())).thenReturn(
                Collections.singletonList(choice(101L, "single", 5, "A")));
        AssignmentQuestionComponent.GradeOutcome outcome =
                component.grade(task, STUDENT_ID, Map.of(101L, "A"));

        Submission submission = new Submission();
        submission.setId(900L);
        submission.setSubmissionData("{\"reviewCount\":2}");

        component.applyGradeToSubmission(submission, outcome, Map.of(101L, "A"));

        ArgumentCaptor<Submission> captor = ArgumentCaptor.forClass(Submission.class);
        verify(submissionMapper).updateById(captor.capture());
        Submission update = captor.getValue();
        assertThat(update.getScore()).isEqualByComparingTo(new BigDecimal("5.00"));
        assertThat(update.getStatus()).isEqualTo("GRADED");
        assertThat(update.getSubmissionData()).contains("reviewCount")   // 既有键不能丢
                .contains("answers")
                .contains("questionGrade");

        // 题库统计：客观题判对记一次
        verify(questionService).recordAnswerStats(101L, true);
    }

    @Test
    @DisplayName("全客观题低于及格分：自动退回并写入退回原因")
    void autoFinalizedBelowPassScoreReturns() {
        Task task = task("[101]");
        task.setPassScore(new BigDecimal("10"));
        when(questionService.listByIds(any())).thenReturn(
                Collections.singletonList(choice(101L, "single", 5, "A")));
        Submission submission = new Submission();
        submission.setId(902L);
        submission.setSubmissionData("{}");

        component.gradeAndApply(task, STUDENT_ID, Map.of(101L, "A"), submission);

        ArgumentCaptor<Submission> captor = ArgumentCaptor.forClass(Submission.class);
        verify(submissionMapper).updateById(captor.capture());
        Submission update = captor.getValue();
        assertThat(update.getStatus()).isEqualTo("RETURNED");
        assertThat(update.getScore()).isEqualByComparingTo(new BigDecimal("5.00"));
        assertThat(update.getReturnedAt()).isNotNull();
        assertThat(update.getSubmissionData()).contains("autoReturned").contains("未达到及格分 10");
    }

    @Test
    @DisplayName("写回：只统计已判分的客观题，主观题不计入题库正确率")
    void appliesGradeOnlyCountsObjective() {
        Task task = task("[101,201]");
        when(questionService.listByIds(any())).thenReturn(Arrays.asList(
                choice(101L, "single", 5, "A"), essay(201L, "essay", 20)));
        AssignmentQuestionComponent.GradeOutcome outcome =
                component.grade(task, STUDENT_ID, Map.of(101L, "A", 201L, "我的论述"));

        Submission submission = new Submission();
        submission.setId(901L);
        submission.setSubmissionData("{}");
        component.applyGradeToSubmission(submission, outcome, Map.of(101L, "A", 201L, "我的论述"));

        verify(questionService).recordAnswerStats(101L, true);
        verify(questionService, never()).recordAnswerStats(eq(201L), anyBoolean());
    }

    @Test
    @DisplayName("未挂题的作业：判分结果为空，主观题文本为空串")
    void plainAssignmentHasNoQuestions() {
        Task task = new Task();
        task.setId(10L);
        task.setCourseId(COURSE_ID);

        assertThat(component.questionIdsOf(task)).isEmpty();
        assertThat(component.grade(task, STUDENT_ID, Map.of()).rows()).isEmpty();
        assertThat(component.subjectiveText(task, Map.of())).isEmpty();
        assertThat(component.questionsForStudent(task)).isEmpty();
    }

    @Test
    @DisplayName("挂题载荷损坏时按未挂题处理，不抛异常")
    void brokenQuestionIdsFallsBackToPlain() {
        Task task = new Task();
        task.setId(10L);
        task.setQuestionIds("{not-json");
        assertThat(component.questionIdsOf(task)).isEmpty();
    }

    @Test
    @DisplayName("主观题文本：拼题号与题干，供 AI 批改链路直接使用")
    void buildsSubjectiveText() {
        Task task = task("[201,202]");
        when(questionService.listByIds(any())).thenReturn(Arrays.asList(
                essay(201L, "essay", 20), essay(202L, "essay", 20)));

        String text = component.subjectiveText(task, Map.of(201L, "第一题作答", 202L, "第二题作答"));

        assertThat(text).contains("第 201 题").contains("第一题作答")
                .contains("第 202 题").contains("第二题作答");
    }

    @Test
    @DisplayName("无标准答案的题不自动判分（避免主观题被误记 0 分与错题）")
    void questionWithoutAnswerIsNotAutoGraded() {
        Task task = task("[301]");
        Question noAnswer = new Question();
        noAnswer.setId(301L);
        noAnswer.setType("custom");
        noAnswer.setContent("开放题");
        noAnswer.setScore(new BigDecimal("10"));
        when(questionService.listByIds(any())).thenReturn(Collections.singletonList(noAnswer));

        AssignmentQuestionComponent.GradeOutcome outcome =
                component.grade(task, STUDENT_ID, Map.of(301L, "作答"));

        assertThat(outcome.autoFinalized()).isFalse();
        assertThat(outcome.rows().get(0).get("graded")).isEqualTo(false);
        verify(wrongQuestionService, never()).recordWrongAnswerInNewTx(anyLong(), anyLong(), anyLong(),
                anyString(), anyString());
    }

    // ==================== 夹具 ====================

    private Task task(String questionIds) {
        Task task = new Task();
        task.setId(10L);
        task.setCourseId(COURSE_ID);
        task.setQuestionIds(questionIds);
        return task;
    }

    private Question choice(Long id, String type, int score, String correct) {
        Question q = new Question();
        q.setId(id);
        q.setType(type);
        q.setContent("题干");
        q.setScore(new BigDecimal(score));
        q.setCorrectAnswers("\"" + correct + "\"");
        q.setExplanation("因为 " + correct + " 是正确答案");
        q.setOptions("[\"A\",\"B\",\"C\",\"D\"]");
        return q;
    }

    private Question essay(Long id, String type, int score) {
        Question q = new Question();
        q.setId(id);
        q.setType(type);
        q.setContent("简述题");
        q.setScore(new BigDecimal(score));
        return q;
    }
}
