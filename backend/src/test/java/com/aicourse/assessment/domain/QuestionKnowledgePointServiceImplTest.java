package com.aicourse.assessment.domain;

import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionKnowledgePoint;
import com.aicourse.knowledge.infrastructure.KnowledgePointMapper;
import com.aicourse.assessment.infrastructure.QuestionKnowledgePointMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("QuestionKnowledgePointServiceImpl：精确名称自动绑定")
class QuestionKnowledgePointServiceImplTest {

    @Mock private QuestionKnowledgePointMapper mappingMapper;
    @Mock private KnowledgePointMapper knowledgePointMapper;

    private QuestionKnowledgePointServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new QuestionKnowledgePointServiceImpl(knowledgePointMapper);
        ReflectionTestUtils.setField(service, "baseMapper", mappingMapper);
    }

    @Test
    @DisplayName("同课程唯一同名才自动绑定，重名与未命中不猜")
    void syncByExactNames_bindsOnlyUniqueExactNames() {
        when(knowledgePointMapper.selectList(any())).thenReturn(List.of(
                point(1L, "ARP 协议"), point(2L, "IP 地址"), point(3L, "重名点"), point(4L, "重名点")));
        when(mappingMapper.selectList(any())).thenReturn(List.of());
        Question question = new Question();
        question.setId(501L);
        question.setCourseId(4178L);
        question.setKnowledgePoints("[\" arp 协议 \",\"重名点\",\"不存在的点\"]");

        int bound = service.syncByExactNames(question, 9L);

        assertEquals(1, bound);
        verify(mappingMapper).insert(any(QuestionKnowledgePoint.class));
    }

    @Test
    @DisplayName("已存在的绑定不重复插入")
    void syncByExactNames_skipsExisting() {
        when(knowledgePointMapper.selectList(any())).thenReturn(List.of(point(1L, "ARP 协议")));
        QuestionKnowledgePoint existing = new QuestionKnowledgePoint();
        existing.setQuestionId(501L);
        existing.setKnowledgePointId(1L);
        when(mappingMapper.selectList(any())).thenReturn(List.of(existing));
        Question question = new Question();
        question.setId(501L);
        question.setCourseId(4178L);
        question.setKnowledgePoints("[\"ARP 协议\"]");

        assertEquals(0, service.syncByExactNames(question, 9L));
        verify(mappingMapper, never()).insert(any(QuestionKnowledgePoint.class));
    }

    private static KnowledgePoint point(Long id, String name) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setCourseId(4178L);
        point.setName(name);
        return point;
    }
}
