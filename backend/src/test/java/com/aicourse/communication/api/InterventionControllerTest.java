package com.aicourse.communication.api;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.communication.model.command.InterventionCreateDTO;
import com.aicourse.communication.domain.InterventionService;
import com.aicourse.communication.model.InterventionPracticeQuestionVO;
import com.aicourse.communication.model.InterventionVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 学情干预控制器切片测试（L1-11）。 */
@WebMvcTest(InterventionController.class)
class InterventionControllerTest extends ControllerTestBase {

    @MockitoBean
    private InterventionService interventionService;

    @Test
    @DisplayName("GET /interventions - 教师 200，课程/状态/待复核参数透传")
    void list_teacher_passesFilters() throws Exception {
        InterventionVO vo = record(99L, 4L, "OPEN");
        when(interventionService.listForCourse(2L, 10L, "OPEN", true)).thenReturn(List.of(vo));

        mockMvc.perform(get("/interventions")
                        .param("courseId", "10")
                        .param("status", "OPEN")
                        .param("dueOnly", "true")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(99))
                .andExpect(jsonPath("$.data[0].studentName").value("王志远"))
                .andExpect(jsonPath("$.data[0].riskLevel").value("HIGH"));
        verify(interventionService).listForCourse(2L, 10L, "OPEN", true);
    }

    @Test
    @DisplayName("POST /interventions - 学生 403，教师 200 且请求体落到 service")
    void create_onlyTeacher() throws Exception {
        InterventionCreateDTO dto = new InterventionCreateDTO();
        dto.setCourseId(10L);
        dto.setStudentId(4L);
        dto.setActionType("NOTICE");
        String body = objectMapper.writeValueAsString(dto);
        when(interventionService.create(eq(2L), any())).thenReturn(record(99L, 4L, "OPEN"));

        mockMvc.perform(post("/interventions").contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(withUser(4L, "STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/interventions").contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(99));
        verify(interventionService).create(eq(2L), any(InterventionCreateDTO.class));
    }

    @Test
    @DisplayName("PATCH /interventions/{id}/close - 空结论 400，正常结论 200")
    void close_validatesConclusion() throws Exception {
        when(interventionService.close(2L, 99L, "已复核")).thenReturn(record(99L, 4L, "CLOSED"));

        mockMvc.perform(patch("/interventions/99/close")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"conclusion\":\"   \"}")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/interventions/99/close")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"conclusion\":\"已复核\"}")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));
        verify(interventionService).close(2L, 99L, "已复核");
    }

    @Test
    @DisplayName("GET /interventions/my - 学生按课程读取本人记录")
    void my_studentOnly() throws Exception {
        when(interventionService.listForStudent(4L, 10L)).thenReturn(List.of(record(99L, 4L, "OPEN")));

        mockMvc.perform(get("/interventions/my").param("courseId", "10")
                        .with(withUser(4L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].studentId").value(4));
        mockMvc.perform(get("/interventions/my").param("courseId", "10")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /interventions/{id}/practice - 加练题只返回题面字段")
    void practice_returnsMaskedQuestions() throws Exception {
        InterventionPracticeQuestionVO question = new InterventionPracticeQuestionVO();
        question.setId(101L);
        question.setType("SINGLE");
        question.setContent("TCP 三次握手");
        when(interventionService.practiceQuestions(4L, 99L)).thenReturn(List.of(question));

        mockMvc.perform(get("/interventions/99/practice").with(withUser(4L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(101))
                .andExpect(jsonPath("$.data[0].correctAnswers").doesNotExist())
                .andExpect(jsonPath("$.data[0].explanation").doesNotExist());
    }

    private InterventionVO record(Long id, Long studentId, String status) {
        InterventionVO vo = new InterventionVO();
        vo.setId(id);
        vo.setCourseId(10L);
        vo.setStudentId(studentId);
        vo.setStudentName("王志远");
        vo.setStudentNo("242210709228");
        vo.setRiskLevel("HIGH");
        vo.setRiskScore(82);
        vo.setActionType("NOTICE");
        vo.setStatus(status);
        vo.setFollowUpAt(LocalDateTime.now().plusDays(7));
        vo.setCreatedAt(LocalDateTime.now());
        return vo;
    }
}
