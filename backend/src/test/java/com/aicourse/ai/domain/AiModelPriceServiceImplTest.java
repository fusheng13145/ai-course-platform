package com.aicourse.ai.domain;

import com.aicourse.ai.infrastructure.AiModelPriceMapper;
import com.aicourse.ai.model.AiModelPrice;
import com.aicourse.shared.web.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 模型单价维护：upsert 语义与入参边界。
 *
 * <p>价格是成本看板的唯一金额来源，因此这里钉住：① 按 model 唯一（存在则更新、不存在则插入）；
 * ② 负价/空模型/非 CNY 一律 400，不静默落库；③ 删除返回真实影响行数。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AiModelPriceServiceImplTest {

    @Mock
    private AiModelPriceMapper mapper;

    @InjectMocks
    private AiModelPriceServiceImpl service;

    @Test
    @DisplayName("新模型：插入并规范化字段")
    void upsert_inserts() {
        when(mapper.selectOne(any())).thenReturn(null);

        AiModelPrice saved = service.upsert(" deepseek-chat ", " deepseek ",
                new BigDecimal("0.5"), new BigDecimal("1"), "cny", 1L);

        assertEquals("deepseek-chat", saved.getModel());
        assertEquals("deepseek", saved.getProvider());
        assertEquals("CNY", saved.getCurrency());
        assertEquals(1L, saved.getUpdatedBy());
        verify(mapper).insert(saved);
    }

    @Test
    @DisplayName("已存在模型：走更新，不新增行")
    void upsert_updatesExisting() {
        AiModelPrice existing = new AiModelPrice();
        existing.setId(3L);
        existing.setModel("deepseek-chat");
        when(mapper.selectOne(any())).thenReturn(existing);

        AiModelPrice saved = service.upsert("deepseek-chat", null,
                new BigDecimal("0.2"), new BigDecimal("0.4"), null, 2L);

        assertEquals(3L, saved.getId());
        assertNull(saved.getProvider());
        assertEquals("CNY", saved.getCurrency());
        verify(mapper).updateById(existing);
    }

    @Test
    @DisplayName("入参边界：空模型 / 负单价 / 非 CNY 均 400")
    void upsert_rejectsInvalid() {
        assertThrows(BusinessException.class,
                () -> service.upsert("  ", null, BigDecimal.ONE, BigDecimal.ONE, "CNY", 1L));
        assertThrows(BusinessException.class,
                () -> service.upsert("m", null, new BigDecimal("-1"), BigDecimal.ONE, "CNY", 1L));
        assertThrows(BusinessException.class,
                () -> service.upsert("m", null, BigDecimal.ONE, new BigDecimal("-0.1"), "CNY", 1L));
        assertThrows(BusinessException.class,
                () -> service.upsert("m", null, BigDecimal.ONE, BigDecimal.ONE, "USD", 1L));
    }

    @Test
    @DisplayName("价格索引：model → 单价")
    void priceIndex_mapsByModel() {
        AiModelPrice row = new AiModelPrice();
        row.setModel("a");
        when(mapper.selectList(any())).thenReturn(List.of(row));

        assertEquals(row, service.priceIndex().get("a"));
        assertTrue(service.priceIndex().containsKey("a"));
    }

    @Test
    @DisplayName("删除：按影响行数返回 true/false")
    void remove_reportsAffectedRows() {
        when(mapper.delete(any())).thenReturn(1).thenReturn(0);

        assertTrue(service.removeByModel("a"));
        assertFalse(service.removeByModel("b"));
    }
}