package com.aicourse.learning.api;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.learning.domain.LearningTimelineService;
import com.aicourse.learning.model.LearningTimelineVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 学习轨迹控制器切片测试（L1-10）：学生读数、CSV BOM 与角色门。 */
@WebMvcTest(LearningTimelineController.class)
class LearningTimelineControllerTest extends ControllerTestBase {

    @MockitoBean
    private LearningTimelineService timelineService;

    private LearningTimelineVO sample() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("RESOURCE_VIEW", 1);
        return new LearningTimelineVO(4178L, LocalDate.of(2026, 12, 11), 1, counts,
                List.of(new LearningTimelineVO.Event("RESOURCE_VIEW", "课件, \"第一讲\"",
                        "浏览资料", "RESOURCE", 21L, null, null,
                        LocalDateTime.of(2026, 12, 11, 9, 0))));
    }

    @Test
    @DisplayName("GET /learning/events/timeline - 学生 200，事件与计数透传")
    void timeline_student_200() throws Exception {
        when(timelineService.timeline(eq(2L), eq(4178L), eq(LocalDate.of(2026, 12, 11))))
                .thenReturn(sample());

        mockMvc.perform(get("/learning/events/timeline")
                        .param("courseId", "4178").param("date", "2026-12-11")
                        .with(withUser(2L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.events[0].eventType").value("RESOURCE_VIEW"));
    }

    @Test
    @DisplayName("GET /learning/events/timeline/export - CSV 带 BOM，逗号与引号被转义")
    void export_csv_hasBomAndEscapes() throws Exception {
        when(timelineService.timeline(eq(2L), eq(4178L), eq(LocalDate.of(2026, 12, 11))))
                .thenReturn(sample());

        byte[] body = mockMvc.perform(get("/learning/events/timeline/export")
                        .param("courseId", "4178").param("date", "2026-12-11")
                        .with(withUser(2L, "STUDENT")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(body).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        String csv = new String(body, StandardCharsets.UTF_8);
        assertThat(csv).contains("时间,事件类型,标题,说明,时长(秒),目标类型,目标ID");
        assertThat(csv).contains("\"课件, \"\"第一讲\"\"\"");
    }

    @Test
    @DisplayName("GET /learning/events/timeline - 教师 403（只读自己的学生轨迹）")
    void timeline_teacher_403() throws Exception {
        mockMvc.perform(get("/learning/events/timeline").param("courseId", "4178")
                        .with(withUser(9L, "TEACHER")))
                .andExpect(status().isForbidden());
    }
}
