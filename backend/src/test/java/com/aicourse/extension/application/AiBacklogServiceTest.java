package com.aicourse.extension.application;

import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.model.Question;
import com.aicourse.extension.support.FakeJdbc;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiBacklogServiceTest {
    private final FakeJdbc jdbc = new FakeJdbc();
    private final CourseAccessControl access = mock(CourseAccessControl.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final QuestionService questionService = mock(QuestionService.class);
    private final LearningBacklogService learning = mock(LearningBacklogService.class);
    private final AiBacklogService service = new AiBacklogService(jdbc, access, mapper, questionService, learning);
    private final Authentication auth = new UsernamePasswordAuthenticationToken(2L, null,
            List.of(new SimpleGrantedAuthority("ROLE_TEACHER")));

    private Question question(Long id, String content) {
        Question q = new Question();
        q.setId(id);
        q.setCourseId(4178L);
        q.setType("SINGLE_CHOICE");
        q.setContent(content);
        q.setOptions("[\"A\",\"B\"]");
        q.setCorrectAnswers("A");
        q.setDifficulty("MEDIUM");
        q.setKnowledgePoints("[]");
        return q;
    }

    @Test
    void graphConstrainedQaRefusesAndAnswersWithRelationsAndChunks() {
        assertThrows(BusinessException.class, () -> service.graphConstrainedQa(4178L, Map.of(), auth));
        jdbc.onList("FROM knowledge_points WHERE course_id=? AND name IS NOT NULL", List.of());
        Map<String, Object> refused = service.graphConstrainedQa(4178L, Map.of("question", "不会的问题"), auth);
        assertEquals(true, refused.get("refused"));

        jdbc.onList("FROM knowledge_points WHERE course_id=? AND name IS NOT NULL",
                List.of(Map.of("id", 1L, "name", "TCP", "description", "传输控制协议")));
        jdbc.onList("FROM knowledge_point_relations kr", List.of(
                Map.of("source_id", 1L, "target_id", 2L, "relation_type", "PREREQUISITE", "source_name", "TCP", "target_name", "IP"),
                Map.of("source_id", 1L, "target_id", 2L, "relation_type", "PREREQUISITE", "source_name", "TCP", "target_name", "IP")));
        jdbc.onList("FROM course_chapters", List.of(Map.of("title", "第1章", "snippet", "原文片段")));
        Map<String, Object> ok = service.graphConstrainedQa(4178L, Map.of("question", "请说明 TCP"), auth);
        assertEquals(false, ok.get("refused"));
        assertEquals(true, ok.get("hasChunk"));
        assertEquals(1, ((List<?>) ok.get("relations")).size());
        assertTrue(String.valueOf(ok.get("answer")).contains("原文"));

        jdbc.onList("FROM course_chapters", List.of());
        Map<String, Object> noChunk = service.graphConstrainedQa(4178L, Map.of("question", "请说明 TCP"), auth);
        assertEquals(false, noChunk.get("hasChunk"));
    }

    @Test
    void constrainedGenerateValidatesAndCoversSkipDuplicateSaved() {
        assertThrows(BusinessException.class, () -> service.constrainedGenerate(1L, Map.of(), auth));
        assertThrows(BusinessException.class, () -> service.constrainedGenerate(1L,
                Map.of("knowledgePoints", List.of("TCP"), "countPerPoint", 6), auth));
        Question dup = question(10L, "Dup question!");
        Question fresh = question(11L, "全新题目");
        when(questionService.generateByAI(eq(4178L), anyString(), anyString(), anyString()))
                .thenReturn(null, dup, null, fresh);
        jdbc.onList("SELECT content FROM questions WHERE course_id=?", List.of(Map.of("content", "dup question")));
        Map<String, Object> out = service.constrainedGenerate(4178L, Map.of(
                "knowledgePoints", List.of("TCP", "IP"), "countPerPoint", 2, "type", "SINGLE_CHOICE",
                "difficulty", "hard"), auth);
        assertEquals(2, out.get("requestedPoints"));
        assertEquals(1, out.get("coveredPoints"));
        assertEquals(1, out.get("saved"));
        assertEquals(1, out.get("duplicatesSkipped"));
        assertEquals("HARD", out.get("difficulty"));
    }

    @Test
    void gradingSuggestionsCoverShortAndLongAndAdoptBranches() {
        assertThrows(BusinessException.class, () -> service.buildGradingSuggestions(1L, auth));
        Map<String, Object> shortSub = new LinkedHashMap<>();
        shortSub.put("id", 1L); shortSub.put("task_id", 9L); shortSub.put("student_id", 4L);
        shortSub.put("content", "太短"); shortSub.put("course_id", 1L); shortSub.put("max_score", null);
        jdbc.onList("FROM submissions s JOIN tasks t ON t.id=s.task_id", List.of(shortSub));
        Map<String, Object> shortOut = service.buildGradingSuggestions(1L, auth);
        assertEquals(true, shortOut.get("insufficient"));

        String longText = "TCP 建立连接需要三次握手。每次握手都确认双方收发能力并同步序号。";
        Map<String, Object> sub = new LinkedHashMap<>();
        sub.put("id", 2L); sub.put("task_id", 9L); sub.put("student_id", 4L); sub.put("content", longText);
        sub.put("course_id", 1L); sub.put("max_score", 100); sub.put("requirements", "说明三次握手与序号");
        sub.put("description", "要求覆盖建立连接过程");
        jdbc.onList("FROM submissions s JOIN tasks t ON t.id=s.task_id", List.of(sub));
        Map<String, Object> longOut = service.buildGradingSuggestions(1L, auth);
        assertEquals(false, longOut.get("insufficient"));
        assertTrue(((Number) longOut.get("suggestions")).intValue() >= 1);

        jdbc.onList("FROM submissions s JOIN tasks t ON t.id=s.task_id", List.of());
        assertThrows(BusinessException.class, () -> service.listGradingSuggestions(1L, auth));
        jdbc.onList("FROM submissions s JOIN tasks t ON t.id=s.task_id", List.of(Map.of("task_id", 9L, "course_id", 1L)));
        jdbc.onList("FROM question_grading_suggestions WHERE submission_id=? ORDER BY id", List.of(Map.of("id", 1L)));
        assertEquals(1, service.listGradingSuggestions(1L, auth).size());

        assertThrows(BusinessException.class, () -> service.batchAdoptSuggestions(1L, Map.of(), auth));
        jdbc.onList("FROM submissions s JOIN tasks t ON t.id=s.task_id", List.of(Map.of("task_id", 9L, "student_id", 4L, "course_id", 1L)));
        jdbc.onList("FROM question_grading_suggestions WHERE id=? AND submission_id=?", List.of());
        assertThrows(BusinessException.class, () -> service.batchAdoptSuggestions(1L, Map.of("suggestionIds", List.of(1L)), auth));
        Map<String, Object> sug2 = new LinkedHashMap<>();
        sug2.put("id", 2L); sug2.put("suggested_score", null); sug2.put("reason", "理由二");
        List<Map<String, Object>> sugs = List.of(
                Map.of("id", 1L, "suggested_score", 80, "reason", "理由一"), sug2);
        AtomicInteger idx = new AtomicInteger();
        jdbc.onList("FROM question_grading_suggestions WHERE id=? AND submission_id=?", () -> switch (idx.getAndIncrement()) {
            case 0 -> List.of(sugs.get(0));
            case 1 -> List.of(sugs.get(1));
            default -> List.of();
        });
        Map<String, Object> adopted = service.batchAdoptSuggestions(1L, Map.of("suggestionIds", List.of(1L, 2L, 3L)), auth);
        assertEquals(2, adopted.get("adopted"));
        assertEquals(40.0, adopted.get("score"));
    }

    @Test
    void variantGenerationCoversScenarioRotationAndDuplicateSuffix() {
        assertThrows(BusinessException.class, () -> service.generateVariant(1L, auth));
        jdbc.onMap("SELECT * FROM questions WHERE id=?", Map.of("id", 1000L));
        jdbc.onObject("SELECT COUNT(*) FROM questions WHERE course_id=? AND content=?", 0);
        jdbc.onList("SELECT * FROM questions WHERE id=?", List.of(Map.of(
                "id", 1001L, "content", "TCP 连接如何可靠传输", "course_id", 1L, "type", "SINGLE_CHOICE")));
        service.generateVariant(1001L, auth);
        jdbc.onList("SELECT * FROM questions WHERE id=?", List.of(Map.of(
                "id", 1002L, "content", "路由器如何转发", "course_id", 1L, "type", "SINGLE_CHOICE")));
        service.generateVariant(1002L, auth);
        jdbc.onList("SELECT * FROM questions WHERE id=?", List.of(Map.of(
                "id", 1003L, "content", "这是不正确的说法", "course_id", 1L, "type", "SINGLE_CHOICE")));
        jdbc.onObject("SELECT COUNT(*) FROM questions WHERE course_id=? AND content=?", 1);
        service.generateVariant(1003L, auth);
        assertTrue(jdbc.updateCalls().stream().anyMatch(c -> String.valueOf(c[0]).contains("question_variants")));
    }

    @Test
    void submitVariantAttemptCoversKnowledgePointResolutionAndMastery() {
        assertThrows(BusinessException.class, () -> service.submitVariantAttempt(1L, Map.of(), auth));
        Map<String, Object> q = new LinkedHashMap<>();
        q.put("id", 1L); q.put("course_id", 4178L); q.put("correct_answers", "[\"A\"]");
        jdbc.onList("SELECT * FROM questions WHERE id=?", List.of(q));
        when(learning.recordMastery(anyLong(), anyLong(), anyLong(), anyBoolean(), anyInt()))
                .thenReturn(Map.of("status", "MASTERED"));

        Map<String, Object> withId = service.submitVariantAttempt(1L,
                Map.of("answer", "a", "knowledgePointId", 7L, "threshold", 5), auth);
        assertEquals(true, withId.get("correct"));
        verify(learning).recordMastery(4178L, 7L, 2L, true, 5);

        jdbc.onList("AND name=? LIMIT 1", List.of(Map.of("id", 8L)));
        Map<String, Object> withName = service.submitVariantAttempt(1L,
                Map.of("answer", "B", "knowledgePointName", "TCP"), auth);
        assertEquals(false, withName.get("correct"));

        jdbc.onList("AND name=? LIMIT 1", List.of());
        jdbc.onList("ORDER BY id LIMIT 1", List.of());
        Map<String, Object> noKp = service.submitVariantAttempt(1L, Map.of("answer", "A"), auth);
        assertEquals("NO_KNOWLEDGE_POINT", ((Map<?, ?>) noKp.get("mastery")).get("status"));

        jdbc.onList("ORDER BY id LIMIT 1", List.of(Map.of("id", 9L)));
        Map<String, Object> fallback = service.submitVariantAttempt(1L,
                Map.of("answer", "A", "knowledgePointName", "未知点"), auth);
        assertEquals("MASTERED", ((Map<?, ?>) fallback.get("mastery")).get("status"));
    }
}