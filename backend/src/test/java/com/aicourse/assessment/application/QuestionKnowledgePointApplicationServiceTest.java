package com.aicourse.assessment.application;

import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionKnowledgePoint;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.assessment.domain.QuestionKnowledgePointService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.knowledge.api.vo.KnowledgeVOs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("QuestionKnowledgePointApplicationService：题目知识点显式绑定")
class QuestionKnowledgePointApplicationServiceTest {

    @Mock private QuestionService questionService;
    @Mock private KnowledgePointService knowledgePointService;
    @Mock private QuestionKnowledgePointService mappingService;
    @Mock private CourseAccessControl courseAccessControl;

    private QuestionKnowledgePointApplicationService service;
    private Authentication auth;

    @BeforeEach
    void setUp() {
        service = new QuestionKnowledgePointApplicationService(
                questionService, knowledgePointService, mappingService, courseAccessControl);
        auth = new UsernamePasswordAuthenticationToken(9L, "n/a", List.of());
        Question question = new Question();
        question.setId(501L);
        question.setCourseId(4178L);
        when(questionService.getById(501L)).thenReturn(question);
    }

    @Test
    @DisplayName("查询按绑定顺序返回同课程知识点")
    void list_keepsBindingOrderAndCourseScope() {
        when(mappingService.knowledgePointIdsOf(501L)).thenReturn(List.of(2L, 1L));
        when(knowledgePointService.listByIds(any())).thenReturn(List.of(
                point(1L, 4178L, "ARP"), point(2L, 4178L, "IP")));

        List<KnowledgeVOs.PointVO> result = service.list(501L, auth);

        assertEquals(List.of(2L, 1L), result.stream().map(KnowledgeVOs.PointVO::getId).toList());
        verify(courseAccessControl).assertCanReadCourse(4178L, auth);
    }

    @Test
    @DisplayName("跨课程知识点整组替换被拒绝，且不清理旧绑定")
    void replace_rejectsCrossCoursePoint() {
        when(knowledgePointService.listByIds(any())).thenReturn(List.of(
                point(1L, 999L, "别的课")));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.replace(501L, List.of(1L), auth));

        assertEquals(400, error.getCode());
        verify(mappingService, never()).remove(any());
    }

    @Test
    @DisplayName("整组替换先清旧绑定再落新绑定，空数组只解绑")
    void replace_replacesAllAndAllowsEmpty() {
        when(knowledgePointService.listByIds(any())).thenReturn(List.of(
                point(1L, 4178L, "ARP"), point(2L, 4178L, "IP")));

        service.replace(501L, List.of(2L, 1L, 2L), auth);

        verify(mappingService).remove(any());
        verify(mappingService, org.mockito.Mockito.times(2))
                .save(any(QuestionKnowledgePoint.class));

        service.replace(501L, List.of(), auth);
        verify(mappingService, org.mockito.Mockito.times(2)).remove(any());
    }

    private static KnowledgePoint point(Long id, Long courseId, String name) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setCourseId(courseId);
        point.setName(name);
        return point;
    }
}
