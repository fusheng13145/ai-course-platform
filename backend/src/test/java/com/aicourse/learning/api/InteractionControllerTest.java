package com.aicourse.learning.api;
import com.aicourse.learning.model.InteractionVOs;
import com.aicourse.identity.model.User;
import com.aicourse.learning.domain.ClassroomActivityService;
import com.aicourse.learning.domain.ClassroomQuizService;
import com.aicourse.learning.model.ClassroomActivityVOs;
import com.aicourse.learning.model.ClassroomQuizVOs;
import com.aicourse.learning.model.VoteResultVO;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.learning.api.InteractionController;
import com.aicourse.learning.model.SignIn;
import com.aicourse.learning.model.SignInRecord;
import com.aicourse.learning.model.Vote;
import com.aicourse.learning.model.VoteRecord;
import com.aicourse.learning.domain.SignInService;
import com.aicourse.learning.domain.VoteService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * InteractionController 接口测试（升级版：真实业务断言）。
 * 对每个 endpoint 打桩对应的 service 方法并断言业务字段透传，verify 确认路由正确委托。
 * 所有 @PreAuthorize 限定的 endpoint 均新增了越权 403 测试。
 */
@WebMvcTest(InteractionController.class)
class InteractionControllerTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.learning.domain.SignInService signInService;
    @MockitoBean
    private com.aicourse.learning.domain.VoteService voteService;
    @MockitoBean
    private com.aicourse.learning.domain.ClassroomActivityService classroomActivityService;
    @MockitoBean
    private com.aicourse.learning.domain.ClassroomQuizService classroomQuizService;

    // ===================== 签到（教师/管理员） =====================

    @Test
    @DisplayName("POST /interaction/sign-in - 教师发起签到返回200，ID透传")
    void createSignIn_authorized_passes_security() throws Exception {
        SignIn signIn = new SignIn();
        signIn.setId(1L);
        when(signInService.createSignIn(any(), eq(1L), any())).thenReturn(signIn);
        mockMvc.perform(post("/interaction/sign-in").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"签到\"}").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(signInService).createSignIn(any(), eq(1L), any());
    }

    @Test
    @DisplayName("POST /interaction/sign-in - 未认证返回401")
    void createSignIn_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/interaction/sign-in").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/sign-in - 学生越权返回403")
    void createSignIn_forbidden_for_student() throws Exception {
        mockMvc.perform(post("/interaction/sign-in").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"签到\"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/publish - 教师发布签到返回200，ID透传")
    void publishSignIn_authorized_passes_security() throws Exception {
        SignIn signIn = new SignIn();
        signIn.setId(1L);
        when(signInService.publish(eq(1L), eq(1L), any())).thenReturn(signIn);
        mockMvc.perform(post("/interaction/sign-in/1/publish").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(signInService).publish(eq(1L), eq(1L), any());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/publish - 未认证返回401")
    void publishSignIn_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/interaction/sign-in/1/publish"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/publish - 学生越权返回403")
    void publishSignIn_forbidden_for_student() throws Exception {
        mockMvc.perform(post("/interaction/sign-in/1/publish").with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/close - 教师结束签到返回200，ID透传")
    void closeSignIn_authorized_passes_security() throws Exception {
        SignIn signIn = new SignIn();
        signIn.setId(1L);
        when(signInService.close(eq(1L), eq(1L), any())).thenReturn(signIn);
        mockMvc.perform(post("/interaction/sign-in/1/close").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(signInService).close(eq(1L), eq(1L), any());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/close - 未认证返回401")
    void closeSignIn_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/interaction/sign-in/1/close"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/close - 学生越权返回403")
    void closeSignIn_forbidden_for_student() throws Exception {
        mockMvc.perform(post("/interaction/sign-in/1/close").with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /interaction/sign-in/course/1 - 教师查询签到列表返回200，数组透传")
    void listSignIns_authorized_passes_security() throws Exception {
        SignIn signIn = new SignIn();
        signIn.setId(1L);
        when(signInService.listByCourse(eq(1L), eq(1L), any())).thenReturn(List.of(signIn));
        mockMvc.perform(get("/interaction/sign-in/course/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].id").value(1));
        verify(signInService).listByCourse(eq(1L), eq(1L), any());
    }

    @Test
    @DisplayName("GET /interaction/sign-in/course/1 - 未认证返回401")
    void listSignIns_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/interaction/sign-in/course/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /interaction/sign-in/course/1 - 学生越权返回403")
    void listSignIns_forbidden_for_student() throws Exception {
        mockMvc.perform(get("/interaction/sign-in/course/1").with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /interaction/sign-in/1/records - 教师查询签到记录返回200，数组透传")
    void listSignInRecords_authorized_passes_security() throws Exception {
        SignInRecord rec = new SignInRecord();
        rec.setId(1L);
        when(signInService.listRecords(eq(1L), eq(1L), any())).thenReturn(List.of(rec));
        mockMvc.perform(get("/interaction/sign-in/1/records").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].id").value(1));
        verify(signInService).listRecords(eq(1L), eq(1L), any());
    }

    @Test
    @DisplayName("GET /interaction/sign-in/1/records - 未认证返回401")
    void listSignInRecords_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/interaction/sign-in/1/records"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /interaction/sign-in/1/records - 学生越权返回403")
    void listSignInRecords_forbidden_for_student() throws Exception {
        mockMvc.perform(get("/interaction/sign-in/1/records").with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/manual - 教师手动标记返回200，ID透传")
    void manualMark_authorized_passes_security() throws Exception {
        SignInRecord rec = new SignInRecord();
        rec.setId(1L);
        when(signInService.manualMark(eq(1L), eq(2L), eq("PRESENT"), eq(1L), any())).thenReturn(rec);
        mockMvc.perform(post("/interaction/sign-in/1/manual").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"2\",\"status\":\"PRESENT\"}").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(signInService).manualMark(eq(1L), eq(2L), eq("PRESENT"), eq(1L), any());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/manual - 未认证返回401")
    void manualMark_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/interaction/sign-in/1/manual").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/manual - 学生越权返回403")
    void manualMark_forbidden_for_student() throws Exception {
        mockMvc.perform(post("/interaction/sign-in/1/manual").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    // ===================== 签到（学生） =====================

    @Test
    @DisplayName("POST /interaction/sign-in/1/sign - 学生签到返回200，ID透传")
    void sign_authorized_passes_security() throws Exception {
        SignInRecord rec = new SignInRecord();
        rec.setId(1L);
        when(signInService.sign(eq(1L), any(), eq(1L), anyString(), anyString())).thenReturn(rec);
        mockMvc.perform(post("/interaction/sign-in/1/sign").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("User-Agent", "JUnit")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(signInService).sign(eq(1L), any(), eq(1L), anyString(), anyString());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/sign - 未认证返回401")
    void sign_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/interaction/sign-in/1/sign").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/sign-in/1/sign - 教师越权返回403")
    void sign_forbidden_for_teacher() throws Exception {
        mockMvc.perform(post("/interaction/sign-in/1/sign").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /interaction/sign-in/1/my - 学生查询我的签到返回200，ID透传")
    void mySignIn_authorized_passes_security() throws Exception {
        SignInRecord rec = new SignInRecord();
        rec.setId(1L);
        when(signInService.myRecord(eq(1L), eq(1L))).thenReturn(rec);
        mockMvc.perform(get("/interaction/sign-in/1/my").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(signInService).myRecord(eq(1L), eq(1L));
    }

    @Test
    @DisplayName("GET /interaction/sign-in/1/my - 未认证返回401")
    void mySignIn_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/interaction/sign-in/1/my"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /interaction/sign-in/1/my - 教师越权返回403")
    void mySignIn_forbidden_for_teacher() throws Exception {
        mockMvc.perform(get("/interaction/sign-in/1/my").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isForbidden());
    }

    // ===================== 投票（教师/管理员） =====================

    @Test
    @DisplayName("POST /interaction/vote - 教师发起投票返回200，ID透传")
    void createVote_authorized_passes_security() throws Exception {
        Vote vote = new Vote();
        vote.setId(1L);
        when(voteService.createVote(any(), eq(1L), any())).thenReturn(vote);
        mockMvc.perform(post("/interaction/vote").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"投票\"}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(voteService).createVote(any(), eq(1L), any());
    }

    @Test
    @DisplayName("POST /interaction/vote - 未认证返回401")
    void createVote_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/interaction/vote").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/vote - 学生越权返回403")
    void createVote_forbidden_for_student() throws Exception {
        mockMvc.perform(post("/interaction/vote").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"投票\"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /interaction/vote/1/close - 教师结束投票返回200，ID透传")
    void closeVote_authorized_passes_security() throws Exception {
        Vote vote = new Vote();
        vote.setId(1L);
        when(voteService.close(eq(1L), eq(1L), any())).thenReturn(vote);
        mockMvc.perform(post("/interaction/vote/1/close").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(voteService).close(eq(1L), eq(1L), any());
    }

    @Test
    @DisplayName("POST /interaction/vote/1/close - 未认证返回401")
    void closeVote_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/interaction/vote/1/close"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/vote/1/close - 学生越权返回403")
    void closeVote_forbidden_for_student() throws Exception {
        mockMvc.perform(post("/interaction/vote/1/close").with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /interaction/vote/course/1 - 教师查询投票列表返回200，数组透传")
    void listVotes_authorized_passes_security() throws Exception {
        Vote vote = new Vote();
        vote.setId(1L);
        when(voteService.listByCourse(eq(1L), eq(1L), any())).thenReturn(List.of(vote));
        mockMvc.perform(get("/interaction/vote/course/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].id").value(1));
        verify(voteService).listByCourse(eq(1L), eq(1L), any());
    }

    @Test
    @DisplayName("GET /interaction/vote/course/1 - 未认证返回401")
    void listVotes_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/interaction/vote/course/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /interaction/vote/course/1 - 学生越权返回403")
    void listVotes_forbidden_for_student() throws Exception {
        mockMvc.perform(get("/interaction/vote/course/1").with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    // ===================== 投票（公开/学生） =====================

    @Test
    @DisplayName("GET /interaction/vote/1 - 查询投票详情返回200，ID透传")
    void getVote_authorized_passes_security() throws Exception {
        Vote vote = new Vote();
        vote.setId(1L);
        when(voteService.getDetail(eq(1L))).thenReturn(vote);
        mockMvc.perform(get("/interaction/vote/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(voteService).getDetail(eq(1L));
    }

    @Test
    @DisplayName("GET /interaction/vote/1 - 未认证返回401")
    void getVote_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/interaction/vote/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/vote/1/vote - 学生投票返回200，ID透传")
    void vote_authorized_passes_security() throws Exception {
        VoteRecord rec = new VoteRecord();
        rec.setId(1L);
        when(voteService.vote(eq(1L), any(), eq(1L), anyString(), anyString())).thenReturn(rec);
        mockMvc.perform(post("/interaction/vote/1/vote").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("User-Agent", "JUnit")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(voteService).vote(eq(1L), any(), eq(1L), anyString(), anyString());
    }

    @Test
    @DisplayName("POST /interaction/vote/1/vote - 未认证返回401")
    void vote_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/interaction/vote/1/vote").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /interaction/vote/1/vote - 教师越权返回403")
    void vote_forbidden_for_teacher() throws Exception {
        mockMvc.perform(post("/interaction/vote/1/vote").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /interaction/vote/1/result - 查询投票结果返回200，计数字段透传")
    void voteResult_authorized_passes_security() throws Exception {
        when(voteService.result(eq(1L)))
                .thenReturn(new com.aicourse.learning.model.VoteResultVO(5L, java.util.Collections.emptyMap(), java.util.Collections.emptyList(), "SINGLE"));
        mockMvc.perform(get("/interaction/vote/1/result").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.total").value(5));
        verify(voteService).result(eq(1L));
    }

    @Test
    @DisplayName("GET /interaction/vote/1/result - 未认证返回401")
    void voteResult_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/interaction/vote/1/result"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /interaction/vote/1/my - 学生查询我的投票返回200，ID透传")
    void myVote_authorized_passes_security() throws Exception {
        VoteRecord rec = new VoteRecord();
        rec.setId(1L);
        when(voteService.myVote(eq(1L), eq(1L))).thenReturn(rec);
        mockMvc.perform(get("/interaction/vote/1/my").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(voteService).myVote(eq(1L), eq(1L));
    }

    @Test
    @DisplayName("GET /interaction/vote/1/my - 未认证返回401")
    void myVote_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/interaction/vote/1/my"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /interaction/vote/1/my - 教师越权返回403")
    void myVote_forbidden_for_teacher() throws Exception {
        mockMvc.perform(get("/interaction/vote/1/my").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isForbidden());
    }

    // ==================== 入参收实体加固（批次 3B-3） ====================

    @Test
    @DisplayName("POST /interaction/sign-in/1/sign - 注入 studentId/status/ip/时间一律忽略（防替他人补签）")
    void sign_ignoresInjectedServerFields() throws Exception {
        SignInRecord rec = new SignInRecord();
        rec.setId(1L);
        when(signInService.sign(eq(1L), any(), eq(1L), anyString(), anyString())).thenReturn(rec);

        mockMvc.perform(post("/interaction/sign-in/1/sign").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":777,\"studentId\":999,\"status\":\"SIGNED\","
                                + "\"signTime\":\"2026-01-01T00:00:00\",\"ip\":\"1.1.1.1\",\"userAgent\":\"fake\","
                                + "\"photoUrl\":\"http://x/p.jpg\"}")
                        .header("User-Agent", "JUnit")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        ArgumentCaptor<SignInRecord> captor = ArgumentCaptor.forClass(SignInRecord.class);
        verify(signInService).sign(eq(1L), captor.capture(), eq(1L), anyString(), anyString());
        SignInRecord sent = captor.getValue();
        assertNull(sent.getId());
        assertNull(sent.getStudentId(), "学生身份只认登录态");
        assertNull(sent.getStatus(), "签到结果由服务端判定");
        assertNull(sent.getSignTime());
        assertNull(sent.getIp(), "IP 取请求来源");
        assertNull(sent.getUserAgent());
        assertEquals("http://x/p.jpg", sent.getPhotoUrl());
    }

    // ==================== 学生课程活动列表 ====================

    @Test
    @DisplayName("GET /interaction/sign-in/course/3/student - 学生返回本人签到状态")
    void listStudentSignIns_ok() throws Exception {
        com.aicourse.learning.model.InteractionVOs.StudentSignInVO row = new com.aicourse.learning.model.InteractionVOs.StudentSignInVO();
        row.setId(9L);
        row.setSigned(true);
        when(signInService.listStudentByCourse(eq(3L), eq(1L))).thenReturn(List.of(row));

        mockMvc.perform(get("/interaction/sign-in/course/3/student").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value(9))
                .andExpect(jsonPath("$.data[0].signed").value(true));
    }

    @Test
    @DisplayName("GET /interaction/vote/course/3/student - 教师越权返回403")
    void listStudentVotes_forbidden_for_teacher() throws Exception {
        mockMvc.perform(get("/interaction/vote/course/3/student").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isForbidden());
    }

    // ==================== 抢答与随机选人 ====================

    @Test
    @DisplayName("POST /interaction/rush - 教师发起抢答返回200")
    void createRush_ok() throws Exception {
        com.aicourse.learning.model.ClassroomActivityVOs.RushVO vo = new com.aicourse.learning.model.ClassroomActivityVOs.RushVO();
        vo.setId(8L);
        vo.setQuestion("题目");
        vo.setStatus("OPEN");
        when(classroomActivityService.createRush(eq(3L), eq("题目"), eq(1L), any())).thenReturn(vo);

        mockMvc.perform(post("/interaction/rush").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":3,\"question\":\"题目\"}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(8))
                .andExpect(jsonPath("$.data.status").value("OPEN"));
    }

    @Test
    @DisplayName("POST /interaction/rush - 学生越权返回403")
    void createRush_forbidden_for_student() throws Exception {
        mockMvc.perform(post("/interaction/rush").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":3,\"question\":\"题目\"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /interaction/rush/1/buzz - 学生抢答返回胜者")
    void buzz_ok() throws Exception {
        com.aicourse.learning.model.ClassroomActivityVOs.RushVO vo = new com.aicourse.learning.model.ClassroomActivityVOs.RushVO();
        vo.setId(1L);
        vo.setWinnerId(1L);
        vo.setWinnerName("张三");
        when(classroomActivityService.buzz(1L, 1L)).thenReturn(vo);

        mockMvc.perform(post("/interaction/rush/1/buzz").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.winnerId").value(1))
                .andExpect(jsonPath("$.data.winnerName").value("张三"));
    }

    @Test
    @DisplayName("GET /interaction/random-student - 教师随机选人返回学生")
    void randomStudent_ok() throws Exception {
        com.aicourse.learning.model.ClassroomActivityVOs.RandomStudentVO vo =
                new com.aicourse.learning.model.ClassroomActivityVOs.RandomStudentVO();
        vo.setStudentId(5L);
        vo.setName("李四");
        when(classroomActivityService.pickRandomStudent(eq(3L), eq(1L), any())).thenReturn(vo);

        mockMvc.perform(get("/interaction/random-student").param("courseId", "3")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.studentId").value(5))
                .andExpect(jsonPath("$.data.name").value("李四"));
    }

    // ==================== 随堂练习（L1-05） ====================

    @Test
    @DisplayName("POST /interaction/quiz - 教师发起随堂练习返回200")
    void createQuiz_ok() throws Exception {
        com.aicourse.learning.model.ClassroomQuizVOs.ActivityVO vo = new com.aicourse.learning.model.ClassroomQuizVOs.ActivityVO();
        vo.setId(21L);
        vo.setTitle("第4章 随堂练习");
        vo.setStatus("OPEN");
        when(classroomQuizService.create(eq(3L), eq("第4章 随堂练习"), eq(List.of(101L, 102L)),
                eq(120), eq(1L), any())).thenReturn(vo);

        mockMvc.perform(post("/interaction/quiz").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":3,\"title\":\"第4章 随堂练习\","
                                + "\"questionIds\":[101,102],\"timeLimitSeconds\":120}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(21))
                .andExpect(jsonPath("$.data.status").value("OPEN"));
        verify(classroomQuizService).create(eq(3L), eq("第4章 随堂练习"), eq(List.of(101L, 102L)),
                eq(120), eq(1L), any());
    }

    @Test
    @DisplayName("POST /interaction/quiz - 学生越权返回403")
    void createQuiz_forbidden_for_student() throws Exception {
        mockMvc.perform(post("/interaction/quiz").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":3,\"title\":\"练习\",\"questionIds\":[101]}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /interaction/quiz/course/3/student - 学生取题不含答案")
    void listQuizForStudent_hidesAnswer() throws Exception {
        com.aicourse.learning.model.ClassroomQuizVOs.StudentActivityVO activity =
                new com.aicourse.learning.model.ClassroomQuizVOs.StudentActivityVO();
        activity.setId(21L);
        activity.setTitle("第4章 随堂练习");
        activity.setSubmitted(false);
        com.aicourse.learning.model.ClassroomQuizVOs.QuestionVO question = new com.aicourse.learning.model.ClassroomQuizVOs.QuestionVO();
        question.setId(101L);
        question.setContent("题干");
        activity.setQuestions(List.of(question));
        when(classroomQuizService.listForStudent(eq(3L), any())).thenReturn(List.of(activity));

        mockMvc.perform(get("/interaction/quiz/course/3/student").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(21))
                .andExpect(jsonPath("$.data[0].submitted").value(false))
                .andExpect(jsonPath("$.data[0].questions[0].correctAnswer").doesNotExist());
    }

    @Test
    @DisplayName("POST /interaction/quiz/21/submit - 学生提交返回即时得分")
    void submitQuiz_ok() throws Exception {
        com.aicourse.learning.model.ClassroomQuizVOs.SubmitResultVO vo = new com.aicourse.learning.model.ClassroomQuizVOs.SubmitResultVO();
        vo.setActivityId(21L);
        vo.setScore(new java.math.BigDecimal("5"));
        vo.setFullScore(new java.math.BigDecimal("10"));
        vo.setPercentage(new java.math.BigDecimal("50.00"));
        when(classroomQuizService.submit(eq(21L), any(), eq(30), any())).thenReturn(vo);

        mockMvc.perform(post("/interaction/quiz/21/submit").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\":{\"101\":\"A\"},\"timeSpent\":30}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").value(5))
                .andExpect(jsonPath("$.data.percentage").value(50.00));
    }

    @Test
    @DisplayName("POST /interaction/quiz/21/submit - 教师越权返回403")
    void submitQuiz_forbidden_for_teacher() throws Exception {
        mockMvc.perform(post("/interaction/quiz/21/submit").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answers\":{\"101\":\"A\"}}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /interaction/quiz/21/close - 教师结束并返回 CLOSED")
    void closeQuiz_ok() throws Exception {
        com.aicourse.learning.model.ClassroomQuizVOs.ActivityVO vo = new com.aicourse.learning.model.ClassroomQuizVOs.ActivityVO();
        vo.setId(21L);
        vo.setStatus("CLOSED");
        when(classroomQuizService.close(eq(21L), eq(1L), any())).thenReturn(vo);

        mockMvc.perform(post("/interaction/quiz/21/close").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"));
    }

    @Test
    @DisplayName("DELETE /interaction/quiz/21 - 教师删除已结束活动")
    void deleteQuiz_ok() throws Exception {
        mockMvc.perform(delete("/interaction/quiz/21").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk());
        verify(classroomQuizService).delete(eq(21L), eq(1L), any());
    }

    @Test
    @DisplayName("GET /interaction/quiz/21/distribution - 教师看分布")
    void quizDistribution_ok() throws Exception {
        com.aicourse.learning.model.ClassroomQuizVOs.DistributionVO vo = new com.aicourse.learning.model.ClassroomQuizVOs.DistributionVO();
        vo.setActivityId(21L);
        vo.setSubmittedCount(2);
        vo.setNotSubmittedCount(1);
        when(classroomQuizService.distribution(eq(21L), eq(1L), any())).thenReturn(vo);

        mockMvc.perform(get("/interaction/quiz/21/distribution").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submittedCount").value(2))
                .andExpect(jsonPath("$.data.notSubmittedCount").value(1));
    }
}
