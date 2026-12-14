package com.aicourse.knowledge.api;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.knowledge.domain.SearchScope;
import com.aicourse.knowledge.domain.SearchService;
import com.aicourse.shared.security.CourseAccessControl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 全站搜索控制器（/search，D6）接口测试。
 *
 * <p>类上标注 {@code @PreAuthorize("isAuthenticated()")}：未登录 → 401；已登录任意角色可调。
 * 行级可见性不在角色校验里解决，而是由控制器算出 {@link SearchScope} 传给 Service：
 * 学生=已审批在籍课程且关闭题库，教师=自己负责/主讲课程，管理员=本院范围（全范围管理员为 null）。</p>
 *
 * <p>limit 归一化：控制器写死 {@code Math.min(Math.max(limit,1),20)}，
 * 故无论请求传何值，最终传给 Service 的 capped 恒在 [1,20]。断言按**现状**而非理想行为。</p>
 */
@WebMvcTest(SearchController.class)
class SearchControllerTest extends ControllerTestBase {

    @MockitoBean
    private SearchService searchService;

    @MockitoBean
    private CourseAccessControl courseAccessControl;

    private static List<Map<String, Object>> sampleResult() {
        return List.of(Map.of("type", "knowledge", "id", 1L, "title", "导数", "score", 0.9));
    }

    @Test
    @DisplayName("GET /search - 未登录返回401，且绝不调用搜索服务")
    void search_unauthenticated_returns401() throws Exception {
        mockMvc.perform(get("/search").param("keyword", "导数"))
                .andExpect(status().isUnauthorized());
        verify(searchService, never()).search(anyString(), anyList(), any(), anyInt(), any());
    }

    @Test
    @DisplayName("GET /search - 学生登录可搜索，userId 作为归属主体透传（note 仅检索本人）")
    void search_student_returns200_passesUserId() throws Exception {
        when(searchService.search(eq("导数"), anyList(), eq(10L), anyInt(), any()))
                .thenReturn(sampleResult());
        mockMvc.perform(get("/search").param("keyword", "导数").with(withUser(10L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].type").value("knowledge"))
                .andExpect(jsonPath("$.data[0].title").value("导数"));
        // 关键：控制器必须把当前登录用户 ID 传给 Service，否则「仅检索本人笔记」无从隔离。
        verify(searchService).search(eq("导数"), anyList(), eq(10L), anyInt(), any());
    }

    @Test
    @DisplayName("学生面：范围取已审批课程，题库开关为 false")
    void search_student_scopeIsEnrolledCoursesWithoutQuestionBank() throws Exception {
        when(courseAccessControl.readableCourseIds(any())).thenReturn(List.of(4178L));
        when(courseAccessControl.isStudent(any())).thenReturn(true);
        when(searchService.search(anyString(), anyList(), any(), anyInt(), any())).thenReturn(List.of());

        mockMvc.perform(get("/search").param("keyword", "tcp").with(withUser(10L, "STUDENT")))
                .andExpect(status().isOk());

        ArgumentCaptor<SearchScope> captor = ArgumentCaptor.forClass(SearchScope.class);
        verify(searchService).search(eq("tcp"), anyList(), eq(10L), anyInt(), captor.capture());
        assertEquals(List.of(4178L), captor.getValue().courseIds());
        assertFalse(captor.getValue().allowQuestionBank(), "学生面不得检索题库");
    }

    @Test
    @DisplayName("教师面：题库保留，课程范围取自己负责/主讲课程")
    void search_teacher_keepsQuestionBank() throws Exception {
        when(courseAccessControl.readableCourseIds(any())).thenReturn(List.of(4178L));
        when(courseAccessControl.isStudent(any())).thenReturn(false);
        when(searchService.search(anyString(), anyList(), any(), anyInt(), any())).thenReturn(List.of());

        mockMvc.perform(get("/search").param("keyword", "tcp").with(withUser(7L, "TEACHER")))
                .andExpect(status().isOk());

        ArgumentCaptor<SearchScope> captor = ArgumentCaptor.forClass(SearchScope.class);
        verify(searchService).search(eq("tcp"), anyList(), eq(7L), anyInt(), captor.capture());
        assertTrue(captor.getValue().allowQuestionBank());
        assertEquals(List.of(4178L), captor.getValue().courseIds());
    }

    @Test
    @DisplayName("GET /search - 默认 types 拆分为 knowledge/question/course/note 四类")
    void search_defaultTypes_splitsIntoFour() throws Exception {
        when(searchService.search(anyString(), anyList(), any(), anyInt(), any())).thenReturn(List.of());
        mockMvc.perform(get("/search").param("keyword", "k").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> captor = ArgumentCaptor.forClass(List.class);
        verify(searchService).search(eq("k"), captor.capture(), eq(1L), anyInt(), any());
        assertEquals(List.of("knowledge", "question", "course", "note"), captor.getValue());
    }

    @Test
    @DisplayName("GET /search - types 含空白/空项时被清洗（trim + 去空）")
    void search_typesWithBlanks_trimmedAndFiltered() throws Exception {
        when(searchService.search(anyString(), anyList(), any(), anyInt(), any())).thenReturn(List.of());
        mockMvc.perform(get("/search")
                        .param("keyword", "k")
                        .param("types", " course , , note ,")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> captor = ArgumentCaptor.forClass(List.class);
        verify(searchService).search(eq("k"), captor.capture(), eq(1L), anyInt(), any());
        assertEquals(List.of("course", "note"), captor.getValue());
    }

    @Test
    @DisplayName("GET /search - limit 归一化到 [1,20]：0→1、超20→20、正常区间不变")
    void search_limitCappedToRange() throws Exception {
        when(searchService.search(anyString(), anyList(), any(), anyInt(), any())).thenReturn(List.of());

        // 下界钳制：limit=0（及负数）归一化为 1
        mockMvc.perform(get("/search").param("keyword", "k").param("limit", "0")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk());
        // 上界钳制：limit=100000 归一化为 20
        mockMvc.perform(get("/search").param("keyword", "k").param("limit", "100000")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk());
        // 区间内：limit=5 原样透传
        mockMvc.perform(get("/search").param("keyword", "k").param("limit", "5")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk());

        ArgumentCaptor<Integer> cap = ArgumentCaptor.forClass(Integer.class);
        verify(searchService, org.mockito.Mockito.times(3))
                .search(eq("k"), anyList(), eq(1L), cap.capture(), any());
        List<Integer> limits = cap.getAllValues();
        assertEquals(3, limits.size());
        assertTrue(limits.get(0) == 1, "limit=0 应被钳制为下界 1，实际=" + limits.get(0));
        assertTrue(limits.get(1) == 20, "limit=100000 应被钳制为上界 20，实际=" + limits.get(1));
        assertTrue(limits.get(2) == 5, "limit=5 在合法区间应原样透传，实际=" + limits.get(2));
    }

    @Test
    @DisplayName("GET /search - 缺少必填 keyword 应被拦截返回400")
    void search_missingKeyword_returns400() throws Exception {
        mockMvc.perform(get("/search").with(withUser(1L, "STUDENT")))
                .andExpect(status().isBadRequest());
        verify(searchService, never()).search(anyString(), anyList(), any(), anyInt(), any());
    }
}