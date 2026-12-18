package com.aicourse.learning.application;

import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.course.model.Task;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.learning.infrastructure.LearningRecommendationEventMapper;
import com.aicourse.learning.model.DiagnosisResultVO;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.learning.model.NextBestActionVO;
import com.aicourse.shared.security.CourseAccessControl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NextBestActionServiceTest {

    private DiagnosisApplicationService diagnosisService;
    private TaskMapper taskMapper;
    private SubmissionMapper submissionMapper;
    private NextBestActionService service;

    @BeforeEach
    void setUp() {
        diagnosisService = mock(DiagnosisApplicationService.class);
        taskMapper = mock(TaskMapper.class);
        submissionMapper = mock(SubmissionMapper.class);
        service = new NextBestActionService(diagnosisService, taskMapper, submissionMapper,
                mock(CourseEnrollmentMapper.class), mock(LearningRecommendationEventMapper.class),
                mock(CourseAccessControl.class));
    }

    @Test
    void ordersWeakFirstThenOverdueThenConsolidationWithEvidenceAndCompletionRule() {
        DiagnosisResultVO diagnosis = new DiagnosisResultVO();
        diagnosis.setStudentId(4L);
        diagnosis.setCourseId(4178L);

        DiagnosisResultVO.KnowledgeDiagnosisItem weak = new DiagnosisResultVO.KnowledgeDiagnosisItem();
        weak.setKnowledgePointId(11L);
        weak.setName("TCP 三次握手");
        weak.setStatus("WEAK");
        MasteryVO wm = new MasteryVO();
        wm.setScore(new BigDecimal("40"));
        weak.setMastery(wm);
        DiagnosisResultVO.RecommendedAction review = new DiagnosisResultVO.RecommendedAction();
        review.setAction("REVIEW_RESOURCE"); review.setTargetId(101L);
        review.setReason("先看讲义"); review.setEstimatedMinutes(15);
        weak.setRecommendedActions(List.of(review));
        DiagnosisResultVO.EvidenceRef ev = new DiagnosisResultVO.EvidenceRef();
        ev.setType("EXAM_QUESTION"); ev.setId(9L); ev.setScoreRatio(new BigDecimal("0.4"));
        weak.setEvidenceRefs(List.of(ev));

        DiagnosisResultVO.KnowledgeDiagnosisItem good = new DiagnosisResultVO.KnowledgeDiagnosisItem();
        good.setKnowledgePointId(12L); good.setName("OSI 七层"); good.setStatus("PROFICIENT");
        MasteryVO gm = new MasteryVO(); gm.setScore(new BigDecimal("92")); good.setMastery(gm);

        diagnosis.setKnowledgePoints(List.of(good, weak));
        when(diagnosisService.diagnose(eq(4L), eq(4178L), any())).thenReturn(diagnosis);

        Task task = new Task();
        task.setId(55L); task.setTitle("第一次作业"); task.setStatus("PUBLISHED");
        task.setIsPublished(true); task.setDueDate(LocalDateTime.now().minusDays(1));
        when(taskMapper.selectList(any())).thenReturn(List.of(task));
        when(submissionMapper.selectList(any())).thenReturn(List.of());

        List<NextBestActionVO> actions = service.recommend(4L, 4178L, null);

        assertEquals(3, actions.size());
        assertEquals("REVIEW_RESOURCE", actions.get(0).getActionType());
        assertEquals("WEAK_FIRST", actions.get(0).getPriorityBand());
        assertEquals(11L, actions.get(0).getKnowledgePointId());
        assertFalse(actions.get(0).getEvidenceRefs().isEmpty());
        assertNotNull(actions.get(0).getCompletionRule());
        assertEquals("OVERDUE_TASK", actions.get(1).getActionType());
        assertEquals(55L, actions.get(1).getTargetId());
        assertEquals("CONSOLIDATION", actions.get(2).getActionType());
        assertEquals(3, actions.get(2).getRank());
    }
}