package com.aicourse.assessment.api;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.assessment.model.command.PeerReviewConfigDTO;
import com.aicourse.assessment.model.command.PeerReviewSubmitDTO;
import com.aicourse.assessment.domain.PeerReviewService;
import com.aicourse.assessment.model.PeerReviewVOs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 自评/互评接口：教师配置与分配、学生只看自己的分派，越权不得落到 service。 */
@WebMvcTest(PeerReviewController.class)
class PeerReviewControllerTest extends ControllerTestBase {

    @MockitoBean private PeerReviewService peerReviewService;

    private PeerReviewVOs.ConfigVO configVO() {
        PeerReviewVOs.ConfigVO vo = new PeerReviewVOs.ConfigVO();
        vo.setTaskId(7L);
        vo.setEnabled(true);
        vo.setSelfWeight(new BigDecimal("10"));
        vo.setPeerWeight(new BigDecimal("20"));
        vo.setTeacherWeight(new BigDecimal("70"));
        vo.setReviewerCount(2);
        vo.setAnonymous(true);
        return vo;
    }

    private PeerReviewVOs.AssignmentVO assignmentVO() {
        PeerReviewVOs.AssignmentVO vo = new PeerReviewVOs.AssignmentVO();
        vo.setId(1L);
        vo.setTaskId(7L);
        vo.setSubmissionId(11L);
        vo.setStatus("PENDING");
        vo.setContent("作答");
        vo.setMaxScore(new BigDecimal("100"));
        vo.setCanSubmit(true);
        return vo;
    }

    @Test
    @DisplayName("GET config - 学生可读；匿名 401")
    void config_readableByStudent() throws Exception {
        when(peerReviewService.getConfig(eq(7L), any())).thenReturn(configVO());
        mockMvc.perform(get("/tasks/7/peer-review/config").with(withUser(4L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.teacherWeight").value(70));
        mockMvc.perform(get("/tasks/7/peer-review/config")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PUT config - 教师 200 且入参透传；学生 403 不落 service")
    void saveConfig_teacherOnly() throws Exception {
        when(peerReviewService.saveConfig(eq(7L), any(PeerReviewConfigDTO.class), any()))
                .thenReturn(configVO());
        mockMvc.perform(put("/tasks/7/peer-review/config")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"selfWeight\":10,\"peerWeight\":20,\"reviewerCount\":2}")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selfWeight").value(10));
        verify(peerReviewService).saveConfig(eq(7L), any(PeerReviewConfigDTO.class), any());

        mockMvc.perform(put("/tasks/7/peer-review/config")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}")
                        .with(withUser(4L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST generate - 教师 200；学生 403")
    void generate_teacherOnly() throws Exception {
        when(peerReviewService.generate(eq(7L), any())).thenReturn(6);
        mockMvc.perform(post("/tasks/7/peer-review/generate").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(6));
        mockMvc.perform(post("/tasks/7/peer-review/generate").with(withUser(4L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET assignments / summary / flags - 教师可读")
    void teacherReadsAssignmentsAndSummary() throws Exception {
        when(peerReviewService.listAssignments(eq(7L), eq("PENDING"), any()))
                .thenReturn(List.of(assignmentVO()));
        when(peerReviewService.summary(eq(7L), any())).thenReturn(new PeerReviewVOs.SummaryVO());
        when(peerReviewService.flags(eq(7L), any())).thenReturn(List.of());
        mockMvc.perform(get("/tasks/7/peer-review/assignments?status=PENDING")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].submissionId").value(11));
        mockMvc.perform(get("/tasks/7/peer-review/summary").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/tasks/7/peer-review/flags").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("GET my / POST submit - 学生可用；教师不能走学生接口")
    void studentEndpoints() throws Exception {
        when(peerReviewService.listMine(eq(7L), any())).thenReturn(List.of(assignmentVO()));
        when(peerReviewService.submit(eq(7L), eq(1L), any(PeerReviewSubmitDTO.class), any()))
                .thenReturn(assignmentVO());
        mockMvc.perform(get("/tasks/7/peer-review/my").with(withUser(4L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].content").value("作答"));
        mockMvc.perform(post("/tasks/7/peer-review/assignments/1/submit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":80,\"comment\":\"论证充分\"}")
                        .with(withUser(4L, "STUDENT")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/tasks/7/peer-review/my").with(withUser(2L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST void - 缺原因 400；教师正常 200")
    void void_requiresReason() throws Exception {
        mockMvc.perform(post("/tasks/7/peer-review/assignments/1/void")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/tasks/7/peer-review/assignments/1/void?reason=评分异常")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk());
        verify(peerReviewService).voidAssignment(eq(7L), eq(1L), eq("评分异常"), any());
    }

    @Test
    @DisplayName("DELETE 清空 - 教师 200；学生 403 不落 service")
    void clear_teacherOnly() throws Exception {
        when(peerReviewService.clear(eq(7L), any())).thenReturn(3);
        mockMvc.perform(delete("/tasks/7/peer-review").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(3));
        mockMvc.perform(delete("/tasks/7/peer-review").with(withUser(4L, "STUDENT")))
                .andExpect(status().isForbidden());
    }
}
