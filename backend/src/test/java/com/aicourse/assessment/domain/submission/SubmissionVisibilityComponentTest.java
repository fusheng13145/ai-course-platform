package com.aicourse.assessment.domain.submission;

import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.assessment.model.SubmissionVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class SubmissionVisibilityComponentTest {

    private final SubmissionVisibilityComponent component = new SubmissionVisibilityComponent();

    private SubmissionVO vo(String submissionData) {
        Submission s = new Submission();
        s.setId(1L);
        s.setTaskId(2L);
        s.setScore(new java.math.BigDecimal("85"));
        s.setPercentage(new java.math.BigDecimal("85"));
        s.setFeedback("很好");
        s.setSubmissionData(submissionData);
        return SubmissionVO.from(s);
    }

    private Task task(LocalDateTime scoreAt, LocalDateTime answerAt) {
        Task t = new Task();
        t.setId(2L);
        t.setScoreVisibleAt(scoreAt);
        t.setAnswerVisibleAt(answerAt);
        return t;
    }

    @Test
    @DisplayName("未到分数/答案公布时间：分数、评语、正确答案与解析全部裁掉")
    void hidesScoreAndAnswerBeforeRelease() {
        String data = "{\"answers\":{\"10\":\"A\"},\"questionGrade\":{\"objectiveScore\":5,"
                + "\"fullScore\":10,\"correct\":1,\"rows\":[{\"questionId\":10,\"score\":5,"
                + "\"correct\":true,\"correctAnswer\":\"A\",\"explanation\":\"因为 A\"}]}}";
        SubmissionVO vo = vo(data);
        component.applyForStudent(vo, task(LocalDateTime.now().plusDays(1), LocalDateTime.now().plusDays(1)));

        assertNull(vo.getScore());
        assertNull(vo.getFeedback());
        assertFalse(vo.getSubmissionData().contains("correctAnswer"));
        assertFalse(vo.getSubmissionData().contains("explanation"));
        assertFalse(vo.getSubmissionData().contains("objectiveScore"));
        assertTrue(vo.getSubmissionData().contains("\"answers\""));
    }

    @Test
    @DisplayName("只隐藏答案：保留分数与对错，但不泄正确答案/解析")
    void hidesAnswerOnly() {
        String data = "{\"questionGrade\":{\"objectiveScore\":5,\"fullScore\":10,\"correct\":1,"
                + "\"rows\":[{\"questionId\":10,\"score\":5,\"correct\":true,"
                + "\"correctAnswer\":\"A\",\"explanation\":\"因为 A\"}]}}";
        SubmissionVO vo = vo(data);
        component.applyForStudent(vo, task(null, LocalDateTime.now().plusDays(1)));

        assertEquals(new java.math.BigDecimal("85"), vo.getScore());
        assertTrue(vo.getSubmissionData().contains("\"correct\":true"));
        assertFalse(vo.getSubmissionData().contains("correctAnswer"));
        assertFalse(vo.getSubmissionData().contains("explanation"));
    }

    @Test
    @DisplayName("历史任务未配置公布时间：保持原样，不误伤存量")
    void keepsLegacyImmediateVisibility() {
        String data = "{\"questionGrade\":{\"rows\":[{\"correctAnswer\":\"A\"}]}}";
        SubmissionVO vo = vo(data);
        component.applyForStudent(vo, task(null, null));

        assertEquals("很好", vo.getFeedback());
        assertTrue(vo.getSubmissionData().contains("correctAnswer"));
    }
}
