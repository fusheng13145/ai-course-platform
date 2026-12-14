package com.aicourse.assessment.domain.question;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionVersion;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.QuestionVersionMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.model.QuestionVersionVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 题目版本快照（L1-07）：基线补齐、追加、列表与还原。
 */
@ExtendWith(MockitoExtension.class)
class QuestionVersionComponentTest {

    @Mock
    private QuestionVersionMapper versionMapper;
    @Mock
    private QuestionService questionService;
    @Mock
    private CourseAccessControl courseAccessControl;

    private QuestionVersionComponent component;

    @BeforeEach
    void setUp() {
        component = new QuestionVersionComponent(versionMapper, questionService, courseAccessControl,
                new ObjectMapper());
    }

    private Question question() {
        Question q = new Question();
        q.setId(1L);
        q.setCourseId(4178L);
        q.setType("SINGLE_CHOICE");
        q.setContent("原题干");
        q.setOptions("[\"A\",\"B\"]");
        q.setCorrectAnswers("\"A\"");
        q.setDifficulty("MEDIUM");
        q.setScore(new BigDecimal("2.00"));
        q.setKnowledgePoints("[\"TCP\"]");
        q.setExplanation("原解析");
        q.setIsActive(true);
        q.setUsageCount(9);
        return q;
    }

    private QuestionVersion version(int no, String content) {
        QuestionVersion v = new QuestionVersion();
        v.setId((long) no);
        v.setQuestionId(1L);
        v.setVersionNo(no);
        v.setSnapshot("{\"type\":\"SINGLE_CHOICE\",\"content\":\"" + content
                + "\",\"options\":\"[\\\"A\\\",\\\"B\\\"]\",\"correctAnswers\":\"\\\"A\\\"\","
                + "\"difficulty\":\"MEDIUM\",\"score\":2.00,\"knowledgePoints\":\"[\\\"TCP\\\"]\","
                + "\"explanation\":\"原解析\",\"isActive\":true}");
        v.setCreatedBy(9L);
        v.setCreatedAt(LocalDateTime.of(2026, 12, 11, 10, 0));
        return v;
    }

    @Test
    @DisplayName("ensureBaseline - 无历史时把改前状态补成 v1，快照不含统计读数")
    void ensureBaseline_writesWhenEmpty() {
        when(versionMapper.selectCount(any())).thenReturn(0L);
        when(questionService.getById(1L)).thenReturn(question());
        when(versionMapper.selectOne(any())).thenReturn(null);

        component.ensureBaseline(1L, null);

        ArgumentCaptor<QuestionVersion> captor = ArgumentCaptor.forClass(QuestionVersion.class);
        verify(versionMapper).insert(captor.capture());
        QuestionVersion saved = captor.getValue();
        assertEquals(1, saved.getVersionNo());
        assertEquals(1L, saved.getQuestionId());
        assertTrue(saved.getSnapshot().contains("原题干"));
        assertFalse(saved.getSnapshot().contains("usageCount"), "统计读数不进历史");
        assertFalse(saved.getSnapshot().contains("correctRate"), "统计读数不进历史");
        assertNull(saved.getCreatedBy(), "无认证时写入人为空");
    }

    @Test
    @DisplayName("ensureBaseline - 已有历史不重复补")
    void ensureBaseline_skipsWhenPresent() {
        when(versionMapper.selectCount(any())).thenReturn(2L);

        component.ensureBaseline(1L, null);

        verify(versionMapper, never()).insert(any(QuestionVersion.class));
    }

    @Test
    @DisplayName("recordAfterWrite - 在最新版本号上 +1")
    void recordAfterWrite_appendsNextVersion() {
        when(questionService.getById(1L)).thenReturn(question());
        when(versionMapper.selectOne(any())).thenReturn(version(3, "第三版"));

        component.recordAfterWrite(1L, null);

        ArgumentCaptor<QuestionVersion> captor = ArgumentCaptor.forClass(QuestionVersion.class);
        verify(versionMapper).insert(captor.capture());
        assertEquals(4, captor.getValue().getVersionNo());
    }

    @Test
    @DisplayName("versions - 新到旧，latest 只标最新一版")
    void versions_flagsLatest() {
        when(questionService.getById(1L)).thenReturn(question());
        when(versionMapper.selectList(any())).thenReturn(List.of(version(2, "改后题干"), version(1, "原题干")));

        List<QuestionVersionVO> rows = component.versions(1L, null);

        assertEquals(2, rows.size());
        assertEquals(2, rows.get(0).versionNo());
        assertTrue(rows.get(0).latest());
        assertEquals("改后题干", rows.get(0).content());
        assertEquals(0, rows.get(0).score().compareTo(new BigDecimal("2.00")));
        assertFalse(rows.get(1).latest());
    }

    @Test
    @DisplayName("restore - 先固化改前状态，再写回快照，最后追加还原后版本")
    void restore_writesBeforeAndAfter() {
        Question current = question();
        Question restored = question();
        restored.setContent("原题干");
        when(questionService.getById(1L)).thenReturn(current, restored);
        when(versionMapper.selectOne(any()))
                .thenReturn(version(1, "原题干"), version(2, "改后题干"), version(3, "原题干"));

        Question result = component.restore(1L, 1, null);

        ArgumentCaptor<Question> patch = ArgumentCaptor.forClass(Question.class);
        verify(questionService).updateQuestion(patch.capture());
        assertEquals("原题干", patch.getValue().getContent());
        assertEquals(4178L, patch.getValue().getCourseId(), "课程归属沿用库内值");
        assertEquals(1L, result.getId());

        ArgumentCaptor<QuestionVersion> snapshots = ArgumentCaptor.forClass(QuestionVersion.class);
        verify(versionMapper, times(2)).insert(snapshots.capture());
        assertEquals(3, snapshots.getAllValues().get(0).getVersionNo(), "还原前固化当前状态");
        assertEquals(4, snapshots.getAllValues().get(1).getVersionNo(), "还原后追加新版本");
    }

    @Test
    @DisplayName("restore - 版本不存在 404，不写库")
    void restore_missingVersion_404() {
        when(questionService.getById(1L)).thenReturn(question());
        when(versionMapper.selectOne(any())).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class, () -> component.restore(1L, 9, null));

        assertEquals(ApiCode.NOT_FOUND, ex.getCode());
        verify(questionService, never()).updateQuestion(any());
        verify(versionMapper, never()).insert(any(QuestionVersion.class));
    }
}
