package com.aicourse.assessment.domain.submission;

import com.aicourse.assessment.model.command.RubricScoreDTO;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.course.model.TaskRubricCriterion;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.ai.domain.AIService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.course.domain.TaskRubricService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.ai.domain.CourseEvidenceComponent;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("量规给分")
class SubmissionRubricGradeTest {

    @Mock private SubmissionMapper submissionMapper;
    @Mock private TaskService taskService;
    @Mock private NotificationService notificationService;
    @Mock private AIService aiService;
    @Mock private SubmissionWriteComponent writeComponent;
    @Mock private CourseEvidenceComponent evidence;
    @Mock private TaskRubricService rubricService;

    private SubmissionGradeComponent component;

    @BeforeEach
    void setUp() {
        component = new SubmissionGradeComponent(submissionMapper, taskService, notificationService,
                aiService, new SubmissionJsonComponent(new ObjectMapper()), writeComponent, evidence,
                null, rubricService);
    }

    @Test
    @DisplayName("各分项合计作为总分，并写回 rubricGrade 明细")
    void rubricScoresBecomeTotal() {
        Submission submission = new Submission();
        submission.setId(9L);
        submission.setTaskId(7L);
        submission.setStudentId(45L);
        submission.setStatus("SUBMITTED");
        submission.setSubmissionData("{}");
        Task task = new Task();
        task.setId(7L);
        task.setCourseId(4178L);
        task.setTitle("课程报告");
        task.setMaxScore(new BigDecimal("100"));
        when(submissionMapper.selectById(9L)).thenReturn(submission);
        when(taskService.getById(7L)).thenReturn(task);
        when(rubricService.listByTask(7L)).thenReturn(List.of(
                criterion(1L, "论点", "40"), criterion(2L, "论证", "60")));

        component.gradeSubmissionWithRubric(9L, new BigDecimal("90"), "总体不错", 5L, List.of(
                score(1L, "35", "论点清晰"), score(2L, "55", null)));

        ArgumentCaptor<Submission> captor = ArgumentCaptor.forClass(Submission.class);
        verify(submissionMapper).updateById(captor.capture());
        Submission saved = captor.getValue();
        assertThat(saved.getScore()).isEqualByComparingTo("90");
        assertThat(saved.getStatus()).isEqualTo("GRADED");
        assertThat(saved.getSubmissionData()).contains("rubricGrade").contains("\"totalScore\":90");
        assertThat(saved.getSubmissionData()).contains("论点清晰");
    }

    @Test
    @DisplayName("分项缺失、越界或任务未配置量规时拒绝给分")
    void rejectsInvalidRubricScores() {
        Submission submission = new Submission();
        submission.setId(9L);
        submission.setTaskId(7L);
        submission.setStatus("SUBMITTED");
        submission.setSubmissionData("{}");
        Task task = new Task();
        task.setId(7L);
        task.setMaxScore(new BigDecimal("100"));
        when(submissionMapper.selectById(9L)).thenReturn(submission);
        when(taskService.getById(7L)).thenReturn(task);

        when(rubricService.listByTask(7L)).thenReturn(List.of(criterion(1L, "论点", "40")));
        assertThatThrownBy(() -> component.gradeSubmissionWithRubric(9L, new BigDecimal("10"),
                null, 5L, List.of(score(1L, "50", null))))
                .isInstanceOf(BusinessException.class);

        when(rubricService.listByTask(7L)).thenReturn(List.of());
        assertThatThrownBy(() -> component.gradeSubmissionWithRubric(9L, new BigDecimal("10"),
                null, 5L, List.of(score(1L, "10", null))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("量规不可用、分项为空、重复给分、数量不一致、缺分项或负分均拒绝")
    void rejectsAllRubricMismatches() {
        Submission submission = new Submission();
        submission.setId(9L);
        submission.setTaskId(7L);
        submission.setStatus("SUBMITTED");
        submission.setSubmissionData("{}");
        Task task = new Task();
        task.setId(7L);
        task.setMaxScore(new BigDecimal("100"));
        when(submissionMapper.selectById(9L)).thenReturn(submission);
        when(taskService.getById(7L)).thenReturn(task);

        when(rubricService.listByTask(7L)).thenReturn(List.of(criterion(1L, "论点", "40")));
        assertThatThrownBy(() -> component.gradeSubmissionWithRubric(9L, new BigDecimal("10"),
                null, 5L, List.of(new RubricScoreDTO())))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> component.gradeSubmissionWithRubric(9L, new BigDecimal("10"),
                null, 5L, List.of(score(1L, "10", null), score(1L, "20", null))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> component.gradeSubmissionWithRubric(9L, new BigDecimal("10"),
                null, 5L, List.of(score(2L, "10", null))))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> component.gradeSubmissionWithRubric(9L, new BigDecimal("10"),
                null, 5L, List.of(score(1L, "-1", null))))
                .isInstanceOf(BusinessException.class);

        when(rubricService.listByTask(7L)).thenReturn(null);
        assertThatThrownBy(() -> component.gradeSubmissionWithRubric(9L, new BigDecimal("10"),
                null, 5L, List.of(score(1L, "10", null))))
                .isInstanceOf(BusinessException.class);

        SubmissionGradeComponent withoutRubric = new SubmissionGradeComponent(submissionMapper,
                taskService, notificationService, aiService,
                new SubmissionJsonComponent(new ObjectMapper()), writeComponent, evidence, null, null);
        assertThatThrownBy(() -> withoutRubric.gradeSubmissionWithRubric(9L, new BigDecimal("10"),
                null, 5L, List.of(score(1L, "10", null))))
                .isInstanceOf(BusinessException.class);
    }

    private TaskRubricCriterion criterion(Long id, String name, String max) {
        TaskRubricCriterion item = new TaskRubricCriterion();
        item.setId(id);
        item.setName(name);
        item.setMaxScore(new BigDecimal(max));
        return item;
    }

    private RubricScoreDTO score(Long criterionId, String value, String comment) {
        RubricScoreDTO dto = new RubricScoreDTO();
        dto.setCriterionId(criterionId);
        dto.setScore(new BigDecimal(value));
        dto.setComment(comment);
        return dto;
    }
}
