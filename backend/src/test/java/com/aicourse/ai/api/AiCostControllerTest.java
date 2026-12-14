package com.aicourse.ai.api;

import com.aicourse.ai.application.AiCostApplicationService;
import com.aicourse.ai.domain.AiModelPriceService;
import com.aicourse.ai.model.AiCostSummaryVO;
import com.aicourse.ai.model.AiModelPrice;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.testsupport.ControllerTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SC-07 成本与容量看板接口测试。
 *
 * <p>钉三件事：① 管理员可读、教师 403；② 单价写入按模型 upsert 且负值 400；
 * ③ 删除不存在的单价返回 404（不静默成功）。</p>
 */
@WebMvcTest(AiCostController.class)
class AiCostControllerTest extends ControllerTestBase {

    @MockitoBean
    private AiCostApplicationService costApplicationService;
    @MockitoBean
    private AiModelPriceService priceService;
    @MockitoBean
    private AdminScopeGuard adminScopeGuard;

    private AiCostSummaryVO summary() {
        return new AiCostSummaryVO(30, "note", 0, 0, 0, null, 0, List.of(), List.of(), List.of(), null);
    }

    @Test
    @DisplayName("成本看板：管理员 200，默认 30 天")
    void cost_admin_ok() throws Exception {
        when(costApplicationService.summary(30)).thenReturn(summary());

        mockMvc.perform(get("/admin/statistics/ai-cost").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rangeDays").value(30));
        verify(costApplicationService).summary(30);
    }

    @Test
    @DisplayName("成本看板：教师 403")
    void cost_teacher_forbidden() throws Exception {
        mockMvc.perform(get("/admin/statistics/ai-cost").with(withUser(2L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("单价写入：校级管理员保存，服务层收到规范化前的原值")
    void upsert_admin_ok() throws Exception {
        AiModelPrice row = new AiModelPrice();
        row.setModel("deepseek-chat");
        row.setInputPer1k(new BigDecimal("0.5"));
        row.setOutputPer1k(new BigDecimal("1.0"));
        when(priceService.upsert(eq("deepseek-chat"), eq("deepseek"),
                eq(new BigDecimal("0.5")), eq(new BigDecimal("1.0")), eq("CNY"), eq(1L)))
                .thenReturn(row);

        mockMvc.perform(post("/admin/ai-model-prices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"model":"deepseek-chat","provider":"deepseek",
                                 "inputPer1k":0.5,"outputPer1k":1.0,"currency":"CNY"}
                                """)
                        .with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.model").value("deepseek-chat"));
        verify(adminScopeGuard).assertSchoolOnly();
    }

    @Test
    @DisplayName("单价写入：负值 400（校验在控制器入口拦截）")
    void upsert_negative_badRequest() throws Exception {
        mockMvc.perform(post("/admin/ai-model-prices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"model":"m","inputPer1k":-1,"outputPer1k":1}
                                """)
                        .with(withUser(1L, "ADMIN")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("删除单价：不存在返回 404")
    void remove_missing_notFound() throws Exception {
        when(priceService.removeByModel("ghost")).thenReturn(false);

        mockMvc.perform(delete("/admin/ai-model-prices").param("model", "ghost")
                        .with(withUser(1L, "ADMIN")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("单价列表：管理员 200")
    void list_admin_ok() throws Exception {
        when(priceService.listAll()).thenReturn(List.of());

        mockMvc.perform(get("/admin/ai-model-prices").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk());
    }
}