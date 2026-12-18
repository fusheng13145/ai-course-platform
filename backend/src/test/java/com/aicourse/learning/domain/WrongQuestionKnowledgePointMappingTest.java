package com.aicourse.learning.domain;

import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.infrastructure.QuestionKnowledgePointMapper;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionKnowledgePoint;
import com.aicourse.knowledge.infrastructure.KnowledgePointMapper;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.learning.infrastructure.WrongQuestionMapper;
import com.aicourse.learning.model.WrongQuestion;
import com.aicourse.learning.model.WrongQuestionGroupVO;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

/**
 * X-02-1：错题分组必须与掌握度组件使用同一套题目—知识点口径（显式绑定优先）。
 */
@ExtendWith(MockitoExtension.class)
class WrongQuestionKnowledgePointMappingTest {

    @Mock private QuestionService questionService;
    @Mock private WrongQuestionMapper wrongQuestionMapper;
    @Mock private KnowledgePointMapper knowledgePointMapper;
    @Mock private QuestionKnowledgePointMapper questionKnowledgePointMapper;

    private WrongQuestionServiceImpl service;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, KnowledgePoint.class);
        TableInfoHelper.initTableInfo(assistant, QuestionKnowledgePoint.class);
        service = new WrongQuestionServiceImpl(questionService, knowledgePointMapper, questionKnowledgePointMapper);
        ReflectionTestUtils.setField(service, "baseMapper", wrongQuestionMapper);
    }

    private WrongQuestion wrongQuestion(long questionId) {
        WrongQuestion wq = new WrongQuestion();
        wq.setId(1L);
        wq.setStudentId(100L);
        wq.setQuestionId(questionId);
        wq.setCourseId(10L);
        wq.setMastered(false);
        return wq;
    }

    private Question question(long id, String knowledgePoints) {
        Question q = new Question();
        q.setId(id);
        q.setContent("TCP 三次握手");
        q.setKnowledgePoints(knowledgePoints);
        q.setIsActive(true);
        return q;
    }

    private KnowledgePoint point(long id, String name) {
        KnowledgePoint p = new KnowledgePoint();
        p.setId(id);
        p.setName(name);
        p.setCourseId(10L);
        return p;
    }

    @Test
    @DisplayName("显式绑定优先：错题分组不再使用题目 JSON 旧标签")
    void explicitBindingOverridesLegacyJsonLabel() {
        WrongQuestion wq = wrongQuestion(201L);
        Question q = question(201L, "[\"旧标签\"]");
        QuestionKnowledgePoint binding = new QuestionKnowledgePoint();
        binding.setQuestionId(201L);
        binding.setKnowledgePointId(9L);
        KnowledgePoint kp = point(9L, "TCP握手");

        when(wrongQuestionMapper.selectList(any())).thenReturn(List.of(wq));
        when(questionService.listByIds(anyCollection())).thenReturn(List.of(q));
        when(questionKnowledgePointMapper.selectList(any())).thenReturn(List.of(binding));
        when(knowledgePointMapper.selectBatchIds(anyCollection())).thenReturn(List.of(kp));
        when(knowledgePointMapper.selectList(any())).thenReturn(List.of(kp));

        List<WrongQuestionGroupVO> groups = service.getByKnowledgePoints(100L, 10L);

        assertEquals(1, groups.size());
        assertEquals("TCP握手", groups.get(0).getKnowledgePointName());
        assertFalse(groups.stream().anyMatch(g -> "旧标签".equals(g.getKnowledgePointName())));
    }

    @Test
    @DisplayName("无显式绑定时回退题目 JSON 标签，保持历史兼容")
    void fallsBackToLegacyJsonWhenNoBindings() {
        WrongQuestion wq = wrongQuestion(202L);
        Question q = question(202L, "[\"旧标签\"]");
        when(wrongQuestionMapper.selectList(any())).thenReturn(List.of(wq));
        when(questionService.listByIds(anyCollection())).thenReturn(List.of(q));
        when(questionKnowledgePointMapper.selectList(any())).thenReturn(List.of());
        when(knowledgePointMapper.selectList(any())).thenReturn(List.of());

        List<WrongQuestionGroupVO> groups = service.getByKnowledgePoints(100L, 10L);

        assertEquals(1, groups.size());
        assertEquals("旧标签", groups.get(0).getKnowledgePointName());
    }
}