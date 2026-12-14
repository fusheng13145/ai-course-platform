package com.aicourse.assessment.application;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.QuestionAccessSupport;
import com.aicourse.assessment.domain.question.QuestionUsageComponent;
import com.aicourse.assessment.domain.question.QuestionVersionComponent;
import com.aicourse.assessment.model.QuestionUsagesVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 题目追溯用例层（L1-07）：删除影响面闸与组件委托。
 */
@ExtendWith(MockitoExtension.class)
class QuestionTraceApplicationServiceTest {

    @Mock
    private QuestionAccessSupport questionAccessSupport;
    @Mock
    private QuestionUsageComponent usageComponent;
    @Mock
    private QuestionVersionComponent versionComponent;

    private QuestionTraceApplicationService service;

    @BeforeEach
    void setUp() {
        service = new QuestionTraceApplicationService(questionAccessSupport, usageComponent, versionComponent);
    }

    @Test
    @DisplayName("assertDeletable - 有引用时 400 并给出作业/测验/试卷分解")
    void assertDeletable_referenced_400() {
        Question question = new Question();
        question.setId(1L);
        when(questionAccessSupport.requireQuestion(1L)).thenReturn(question);
        when(usageComponent.collect(1L)).thenReturn(new QuestionUsagesVO(4, 2, 1, 1, List.of()));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.assertDeletable(1L));

        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertEquals("该题仍被引用（作业 2 / 章节测验 1 / 试卷 1），请先解除引用后再删除", ex.getMessage());
    }

    @Test
    @DisplayName("assertDeletable - 无引用放行")
    void assertDeletable_noUsage_ok() {
        Question question = new Question();
        question.setId(1L);
        when(questionAccessSupport.requireQuestion(1L)).thenReturn(question);
        when(usageComponent.collect(1L)).thenReturn(new QuestionUsagesVO(0, 0, 0, 0, List.of()));

        assertDoesNotThrow(() -> service.assertDeletable(1L));
    }

    @Test
    @DisplayName("usages / versions - 直接委托组件")
    void delegatesToComponents() {
        service.usages(1L, null);
        service.versions(1L, null);
        service.recordAfterWrite(1L, null);
        service.ensureBaseline(1L, null);

        verify(usageComponent).usages(1L, null);
        verify(versionComponent).versions(1L, null);
        verify(versionComponent).recordAfterWrite(1L, null);
        verify(versionComponent).ensureBaseline(1L, null);
    }

    @Test
    @DisplayName("restore - 返回还原后的题目 VO")
    void restore_returnsVo() {
        Question restored = new Question();
        restored.setId(1L);
        restored.setContent("原题干");
        when(versionComponent.restore(1L, 2, null)).thenReturn(restored);

        assertEquals("原题干", service.restore(1L, 2, null).getContent());
        verify(versionComponent).restore(1L, 2, null);
    }
}
