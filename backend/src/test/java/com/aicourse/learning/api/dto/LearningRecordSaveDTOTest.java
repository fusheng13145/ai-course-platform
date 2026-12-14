package com.aicourse.learning.api.dto;

import com.aicourse.learning.api.dto.LearningRecordSaveDTO;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.shared.web.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 学习记录入参的行为类型白名单单测（V47）。
 * 完成语义已统一到 chapter_item_progress，学习记录不再受理 complete。
 */
@DisplayName("学习记录上报入参（V47 退役 complete）")
class LearningRecordSaveDTOTest {

    private LearningRecordSaveDTO dto(String actionType) {
        LearningRecordSaveDTO dto = new LearningRecordSaveDTO();
        dto.setResourceId(1L);
        dto.setChapterId(2L);
        dto.setCourseId(3L);
        dto.setActionType(actionType);
        dto.setDuration(60);
        return dto;
    }

    @Test
    @DisplayName("view / download 正常受理（大小写不敏感）")
    void allowedTypes() {
        assertDoesNotThrow(() -> dto("view").toEntity());
        assertDoesNotThrow(() -> dto("download").toEntity());
        assertDoesNotThrow(() -> dto("VIEW").toEntity());
    }

    @Test
    @DisplayName("complete 被明确拒绝，并说明完成态的去向")
    void completeIsRejectedWithClearMessage() {
        BusinessException ex = assertThrows(BusinessException.class, () -> dto("complete").toEntity());
        assertEquals(com.aicourse.shared.web.ApiCode.BAD_REQUEST, ex.getCode());
        assertEquals(true, ex.getMessage().contains("complete"), "错误信息须点名被拒的行为类型");
        assertEquals(true, ex.getMessage().contains("chapter_item_progress"), "错误信息须说明完成态的新去向");
    }

    @Test
    @DisplayName("空值与其它取值一律拒绝")
    void otherTypesRejected() {
        assertThrows(BusinessException.class, () -> dto(null).toEntity());
        assertThrows(BusinessException.class, () -> dto("  ").toEntity());
        assertThrows(BusinessException.class, () -> dto("finish").toEntity());
    }

    @Test
    @DisplayName("时长边界：负数与超过单次上限（12 小时）拒绝，null 与上限内照收")
    void durationBounds() {
        LearningRecordSaveDTO negative = dto("view");
        negative.setDuration(-1);
        assertThrows(BusinessException.class, negative::toEntity);

        LearningRecordSaveDTO tooLong = dto("view");
        tooLong.setDuration(LearningRecordSaveDTO.MAX_REPORT_DURATION_SECONDS + 1);
        assertThrows(BusinessException.class, tooLong::toEntity);

        LearningRecordSaveDTO edge = dto("view");
        edge.setDuration(LearningRecordSaveDTO.MAX_REPORT_DURATION_SECONDS);
        assertDoesNotThrow(edge::toEntity);

        LearningRecordSaveDTO absent = dto("view");
        absent.setDuration(null);
        assertDoesNotThrow(absent::toEntity);
    }

    @Test
    @DisplayName("通过校验后字段原样落库")
    void entityCarriesFields() {
        LearningRecord record = dto("view").toEntity();
        assertEquals(1L, record.getResourceId());
        assertEquals(2L, record.getChapterId());
        assertEquals(3L, record.getCourseId());
        assertEquals("view", record.getActionType());
        assertEquals(60, record.getDuration());
    }
}
