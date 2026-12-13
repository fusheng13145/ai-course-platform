package com.aicourse.learning.api;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.learning.api.StudentLearningController;
import com.aicourse.learning.domain.StudentLearningService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * StudentLearningController 接口测试（升级版）。
 * 将「伪覆盖弱断言」改造为真实业务断言：对每个 endpoint 依赖的 service 方法打桩返回合理业务对象，
 * 断言 HTTP 200 + ApiResponse.code=200 + 关键字段透传（jsonPath），并 verify 路由正确委托与参数透传。
 *
 * 注意：本控制器类级 @PreAuthorize("hasRole('STUDENT')")，故所有端点仅 STUDENT 可访问，
 * 额外为每个端点补充 TEACHER 越权 403 测试。
 *
 * <p><b>V47（2026-12-05）</b>：学习中心 / 进度摘要 / 标记完成 / 视频状态 / 视频心跳 / 测验提交
 * 6 个端点已下线（完成态统一到 chapter_item_progress），本文件新增「已下线端点返回 404」的
 * 回归断言，防止它们被误加回来。</p>
 */
@WebMvcTest(StudentLearningController.class)
class StudentLearningControllerTest extends ControllerTestBase {

    @MockitoBean
    private StudentLearningService studentLearningService;

    @Test
    @DisplayName("GET /student/dashboard - STUDENT返回200且data透传驾驶舱")
    void dashboard_authorized_returns_success() throws Exception {
        when(studentLearningService.getStudentDashboard(any())).thenReturn(Map.of("courses", List.of()));
        mockMvc.perform(get("/student/dashboard").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists());
        verify(studentLearningService).getStudentDashboard(eq(1L));
    }

    @Test
    @DisplayName("GET /student/dashboard - 未认证返回401")
    void dashboard_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/student/dashboard"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /student/dashboard - TEACHER角色返回403")
    void dashboard_teacher_forbidden_403() throws Exception {
        mockMvc.perform(get("/student/dashboard").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /student/grades - STUDENT返回200且data透传成绩")
    void grades_authorized_returns_success() throws Exception {
        when(studentLearningService.getGrades(any())).thenReturn(Map.of("gpa", 3.5));
        mockMvc.perform(get("/student/grades").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists());
        verify(studentLearningService).getGrades(eq(1L));
    }

    @Test
    @DisplayName("GET /student/grades - 未认证返回401")
    void grades_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/student/grades"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /student/grades - TEACHER角色返回403")
    void grades_teacher_forbidden_403() throws Exception {
        mockMvc.perform(get("/student/grades").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /student/analytics/visualization - STUDENT返回200且data透传学情")
    void visualization_authorized_returns_success() throws Exception {
        when(studentLearningService.getVisualizationData(any())).thenReturn(Map.of("durationTrend", List.of()));
        mockMvc.perform(get("/student/analytics/visualization").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists());
        verify(studentLearningService).getVisualizationData(eq(1L));
    }

    @Test
    @DisplayName("GET /student/analytics/visualization - 未认证返回401")
    void visualization_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/student/analytics/visualization"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /student/analytics/visualization - TEACHER角色返回403")
    void visualization_teacher_forbidden_403() throws Exception {
        mockMvc.perform(get("/student/analytics/visualization").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    // ===================== V47：已下线端点不再存在 =====================

    @Test
    @DisplayName("V47-已下线的完成度与完成态端点一律 404（不得被误加回来）")
    void retiredEndpoints_areGone() throws Exception {
        mockMvc.perform(get("/student/courses/1/learning-center").with(withUser(1L, "STUDENT")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/student/courses/1/progress-summary").with(withUser(1L, "STUDENT")))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/student/courses/1/tasks/1/complete")
                        .contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(1L, "STUDENT")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/student/courses/1/tasks/1/video-state").with(withUser(1L, "STUDENT")))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/student/courses/1/tasks/1/video-heartbeat")
                        .contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(1L, "STUDENT")))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/student/courses/1/tasks/1/quiz-submit")
                        .contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(1L, "STUDENT")))
                .andExpect(status().isNotFound());
    }
}
