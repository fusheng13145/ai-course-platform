package com.aicourse.learning.application;

import com.aicourse.assessment.infrastructure.ExamPaperMapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.aicourse.assessment.infrastructure.ExamQuestionMapper;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.learning.domain.KnowledgeMasteryComponent;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.learning.model.DiagnosisResultVO;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.learning.model.WeakPrerequisiteVO;
import com.aicourse.learning.model.WrongQuestion;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DiagnosisApplicationServiceTest {

    @Mock private KnowledgePointService knowledgePointService;
    @Mock private KnowledgeMasteryComponent masteryComponent;
    @Mock private WrongQuestionService wrongQuestionService;
    @Mock private LearningRecordService learningRecordService;
    @Mock private ExamPaperMapper examPaperMapper;
    @Mock private ExamQuestionMapper examQuestionMapper;
    @Mock private ExamSessionMapper examSessionMapper;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private CourseEnrollmentService courseEnrollmentService;
    @Mock private Authentication auth;

    private DiagnosisApplicationService service;

    @BeforeEach
    void setUp() {
        service = new DiagnosisApplicationService(
                knowledgePointService, masteryComponent, wrongQuestionService,
                learningRecordService, examPaperMapper, examQuestionMapper,
                examSessionMapper, courseAccessControl, courseEnrollmentService);
    }

    private KnowledgePoint point(long id, String name, int importance) {
        KnowledgePoint p = new KnowledgePoint();
        p.setId(id);
        p.setName(name);
        p.setImportance(importance);
        p.setPointType("PRINCIPLE");
        p.setCourseId(4178L);
        return p;
    }

    @Test
    void returnsWeakFirstWithEvidenceAndUnassessedWithoutFakeScore() {
        KnowledgePoint weakPoint = point(1L, "TCP 握手", 8);
        KnowledgePoint unknownPoint = point(2L, "UDP", 9);
        when(courseEnrollmentService.hasApprovedEnrollment(100L, 4178L)).thenReturn(true);
        when(knowledgePointService.listByCourse(4178L)).thenReturn(List.of(unknownPoint, weakPoint));

        MasteryVO weak = new MasteryVO();
        weak.setAnswered(true);
        weak.setScore(new BigDecimal("40"));
        weak.setLevel("待巩固");
        weak.setAnsweredQuestions(1);
        weak.setCorrectQuestions(0);
        weak.setWrongQuestions(1);
        weak.setTotalQuestions(2);
        WeakPrerequisiteVO prerequisite = new WeakPrerequisiteVO();
        prerequisite.setId(9L);
        prerequisite.setName("IP 编址");
        prerequisite.setScore(new BigDecimal("50"));
        prerequisite.setLevel("待巩固");
        weak.setWeakPrerequisites(List.of(prerequisite));
        MasteryVO unknown = MasteryVO.unknown(2, "暂无作答证据");
        when(masteryComponent.evaluate(anyList(), eq(100L))).thenReturn(Map.of(1L, weak, 2L, unknown));
        when(masteryComponent.linkedQuestionIds(anyList())).thenReturn(Map.of(1L, List.of(201L), 2L, List.of(202L)));

        WrongQuestion wrong = new WrongQuestion();
        wrong.setId(5L);
        wrong.setQuestionId(201L);
        wrong.setWrongAnswer("A");
        wrong.setCreatedAt(LocalDateTime.now());
        when(wrongQuestionService.list(any(Wrapper.class))).thenReturn(List.of(wrong));
        when(learningRecordService.list(any(Wrapper.class))).thenReturn(List.of());
        when(examPaperMapper.selectList(any())).thenReturn(List.of());

        DiagnosisResultVO result = service.diagnose(100L, 4178L, auth);

        assertEquals("PARTIAL", result.getOverallStatus());
        assertEquals(2, result.getKnowledgePoints().size());
        DiagnosisResultVO.KnowledgeDiagnosisItem first = result.getKnowledgePoints().get(0);
        assertEquals(1L, first.getKnowledgePointId());
        assertEquals("WEAK", first.getStatus());
        assertEquals("MEDIUM", first.getConfidence());
        assertNotNull(first.getMastery().getScore());
        assertTrue(first.getEvidenceRefs().stream().anyMatch(r -> "WRONG_QUESTION".equals(r.getType())
                && Long.valueOf(201L).equals(r.getQuestionId())));
        assertTrue(first.getErrorCauses().stream().anyMatch(c -> "PARTIAL_SCORE".equals(c.getCode())));
        assertTrue(first.getErrorCauses().stream().anyMatch(c -> "PREREQUISITE_WEAK".equals(c.getCode())));
        assertEquals(1, first.getPrerequisitePath().size());
        assertEquals(1, first.getPrerequisitePath().get(0).getDepth());
        assertTrue(first.getRecommendedActions().stream().anyMatch(a -> "REVIEW_RESOURCE".equals(a.getAction())
                && Long.valueOf(9L).equals(a.getTargetId())));
        assertTrue(first.getRecommendedActions().stream().anyMatch(a -> "PRACTICE".equals(a.getAction())));

        DiagnosisResultVO.KnowledgeDiagnosisItem second = result.getKnowledgePoints().get(1);
        assertEquals(2L, second.getKnowledgePointId());
        assertEquals("UNASSESSED", second.getStatus());
        assertEquals("UNKNOWN", second.getConfidence());
        assertNull(second.getMastery().getScore());
        assertTrue(second.getEvidenceRefs().isEmpty());
        assertTrue(second.getRecommendedActions().stream().anyMatch(a -> "RETEST".equals(a.getAction())));
    }

    @Test
    void allPointsUnassessedReturnsInsufficientEvidence() {
        KnowledgePoint p = point(1L, "TCP 握手", 8);
        when(courseEnrollmentService.hasApprovedEnrollment(100L, 4178L)).thenReturn(true);
        when(knowledgePointService.listByCourse(4178L)).thenReturn(List.of(p));
        when(masteryComponent.evaluate(anyList(), eq(100L)))
                .thenReturn(Map.of(1L, MasteryVO.unknown(1, "暂无作答证据")));
        when(masteryComponent.linkedQuestionIds(anyList())).thenReturn(Map.of());
        when(wrongQuestionService.list(any(Wrapper.class))).thenReturn(List.of());
        when(learningRecordService.list(any(Wrapper.class))).thenReturn(List.of());
        when(examPaperMapper.selectList(any())).thenReturn(List.of());

        DiagnosisResultVO result = service.diagnose(100L, 4178L, auth);

        assertEquals("INSUFFICIENT_EVIDENCE", result.getOverallStatus());
        assertEquals("UNASSESSED", result.getKnowledgePoints().get(0).getStatus());
        assertNull(result.getKnowledgePoints().get(0).getMastery().getScore());
    }

    @Test
    void noEvidenceDoesNotFabricateErrorCause() {
        KnowledgePoint p = point(1L, "TCP 握手", 8);
        MasteryVO weak = new MasteryVO();
        weak.setAnswered(true);
        weak.setScore(new BigDecimal("30"));
        weak.setLevel("待巩固");
        weak.setAnsweredQuestions(2);
        weak.setCorrectQuestions(0);
        weak.setWrongQuestions(2);
        when(courseEnrollmentService.hasApprovedEnrollment(100L, 4178L)).thenReturn(true);
        when(knowledgePointService.listByCourse(4178L)).thenReturn(List.of(p));
        when(masteryComponent.evaluate(anyList(), eq(100L))).thenReturn(Map.of(1L, weak));
        when(masteryComponent.linkedQuestionIds(anyList())).thenReturn(Map.of());
        when(wrongQuestionService.list(any(Wrapper.class))).thenReturn(List.of());
        when(learningRecordService.list(any(Wrapper.class))).thenReturn(List.of());
        when(examPaperMapper.selectList(any())).thenReturn(List.of());

        DiagnosisResultVO result = service.diagnose(100L, 4178L, auth);

        DiagnosisResultVO.KnowledgeDiagnosisItem item = result.getKnowledgePoints().get(0);
        assertEquals("WEAK", item.getStatus());
        assertTrue(item.getEvidenceRefs().isEmpty());
        assertTrue(item.getErrorCauses().isEmpty());
    }

    @Test
    void rejectsStudentNotEnrolledInCourse() {
        when(courseEnrollmentService.hasApprovedEnrollment(100L, 4178L)).thenReturn(false);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.diagnose(100L, 4178L, auth));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
    }
}