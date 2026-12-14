package com.aicourse.assessment.domain.submission;

import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.ai.domain.AIService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.ai.domain.CourseEvidenceComponent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 及格分自动打回：低于及格分置 RETURNED，分数与教师评语仍保留。
 */
class SubmissionGradeComponentPassScoreTest {

    private SubmissionMapper submissionMapper;
    private TaskService taskService;
    private NotificationService notificationService;
    private SubmissionGradeComponent component;

    private Submission submission;
    private Task task;

    @BeforeEach
    void setUp() {
        submissionMapper = mock(SubmissionMapper.class);
        taskService = mock(TaskService.class);
        notificationService = mock(NotificationService.class);
        component = new SubmissionGradeComponent(
                submissionMapper,
                taskService,
                notificationService,
                mock(AIService.class),
                new SubmissionJsonComponent(new ObjectMapper()),
                mock(SubmissionWriteComponent.class),
                mock(CourseEvidenceComponent.class));

        task = new Task();
        task.setId(9L);
        task.setCourseId(3L);
        task.setTitle("第一次作业");
        task.setMaxScore(new BigDecimal("100"));
        task.setPassScore(new BigDecimal("60"));

        submission = new Submission();
        submission.setId(1L);
        submission.setTaskId(9L);
        submission.setStudentId(5L);
        submission.setStatus(SubmissionStatus.SUBMITTED);
        submission.setSubmissionData("{}");

        when(submissionMapper.selectById(1L)).thenReturn(submission);
        when(taskService.getById(9L)).thenReturn(task);
    }

    @Test
    @DisplayName("低于及格分：自动退回，分数与评语保留，退回原因单列")
    void belowPassScore_autoReturned() {
        Submission result = component.gradeSubmission(1L, new BigDecimal("50"), "思路还需补充", 7L);

        assertEquals(SubmissionStatus.RETURNED, result.getStatus());
        assertEquals(0, new BigDecimal("50").compareTo(result.getScore()));
        assertEquals("思路还需补充", result.getFeedback());
        assertNotNull(result.getReturnedAt());
        assertTrue(result.getSubmissionData().contains("\"autoReturned\":\"true\""));
        assertTrue(result.getSubmissionData().contains("未达到及格分 60"));
        verify(submissionMapper).updateById(submission);
    }

    @Test
    @DisplayName("达到及格分：保持已批改，不写退回原因")
    void passScore_keepsGraded() {
        Submission result = component.gradeSubmission(1L, new BigDecimal("60"), "合格", 7L);

        assertEquals(SubmissionStatus.GRADED, result.getStatus());
        assertEquals(0, new BigDecimal("60").compareTo(result.getScore()));
        assertTrue(!result.getSubmissionData().contains("autoReturned"));
        verify(submissionMapper).updateById(any(Submission.class));
    }

    @Test
    @DisplayName("按题给分：主观题得分写回逐题明细，总分按逐题合计")
    void questionScores_recalculateTotal() {
        task.setPassScore(null);
        submission.setSubmissionData("""
                {"questionGrade":{"rows":[
                  {"questionId":101,"subjective":true,"fullScore":20,"score":null},
                  {"questionId":102,"subjective":false,"fullScore":10,"score":10}
                ]}}
                """);

        Submission result = component.gradeSubmission(
                1L, new BigDecimal("999"), "按题批改", 7L,
                Map.of(101L, new BigDecimal("15")));

        assertEquals(0, new BigDecimal("25").compareTo(result.getScore()));
        assertEquals(SubmissionStatus.GRADED, result.getStatus());
        assertTrue(result.getSubmissionData().contains("\"teacherScored\":\"true\""));
        assertTrue(result.getSubmissionData().contains("\"questionId\":101"));
        assertTrue(result.getSubmissionData().contains("\"score\":15"));
    }

    @Test
    @DisplayName("按题给分：客观题不允许单独改分")
    void questionScores_rejectObjectiveOverride() {
        submission.setSubmissionData("""
                {"questionGrade":{"rows":[
                  {"questionId":102,"subjective":false,"fullScore":10,"score":10}
                ]}}
                """);

        assertThrows(BusinessException.class, () -> component.gradeSubmission(
                1L, new BigDecimal("10"), "", 7L,
                Map.of(102L, new BigDecimal("10"))));
    }
}
