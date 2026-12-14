package com.aicourse.ai.api;
import com.aicourse.ai.domain.AiAssistantService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.learning.domain.LearningRecommendationService;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.ai.api.AIController;
import com.aicourse.ai.model.AiChatMessage;
import com.aicourse.ai.model.AiChatSession;
import com.aicourse.learning.model.LearningPath;
import com.aicourse.shared.web.ContractPaths;
import com.aicourse.ai.domain.AIService;
import com.aicourse.ai.domain.AiChatSessionService;
import com.aicourse.analytics.domain.AnalyticsService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.learning.domain.LearningPathService;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.ai.model.QaAnswerVO;
import com.aicourse.ai.model.QaSourceVO;
import com.aicourse.ai.model.QaStreamVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.aicourse.shared.web.exception.LLMUnavailableException;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.ApiCode;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Flux;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
/**
 * AIController 接口测试。
 * 升级自生成器产出的弱断言（status != 401 && status != 403），改为真实业务断言：
 * 对 service 方法打桩并用 jsonPath 校验响应体关键字段透传，verify 确认路由委托与参数透传。
 * 所有接口返回 Callable（异步），故采用 asyncDispatch 解析最终响应。
 * 安全规则（SecurityConfig）：POST /ai/qa/ask、/ai/qa/continue、/ai/essay/correct、/ai/essay/polish
 * 以及 /ai/learning-path/generate、/ai/learning-path/generate-personalized 放行给任意已登录角色
 * （学生可用 AI 助教与自助学习路径）；其余 POST/PUT/DELETE /ai/** 需 TEACHER/ADMIN；GET /ai/** 任意已认证角色。
 */
@WebMvcTest({AIController.class, AIInsightController.class, AILearningPathController.class})
@Import({com.aicourse.shared.security.AIAccessSupport.class,
        com.aicourse.enrollment.application.CourseEnrollmentApplicationService.class})
class AIControllerTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.identity.domain.UserService userService;

    @MockitoBean
    private com.aicourse.shared.security.AdminScopeGuard adminScopeGuard;

    @MockitoBean
    private com.aicourse.shared.security.TeachingClassAccessControl teachingClassAccessControl;

    @MockitoBean
    private com.aicourse.ai.domain.AIService aiService;
    @MockitoBean
    private com.aicourse.analytics.domain.AnalyticsService analyticsService;
    @MockitoBean
    private com.aicourse.learning.domain.LearningPathService learningPathService;
    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService courseEnrollmentService;
    @MockitoBean
    private com.aicourse.learning.domain.LearningRecordService learningRecordService;
    @MockitoBean
    private com.aicourse.course.domain.CourseService courseService;
    @MockitoBean
    private com.aicourse.ai.domain.AiChatSessionService aiChatSessionService;
    @MockitoBean
    private com.aicourse.ai.domain.AiAssistantService aiAssistantService;
    @MockitoBean
    private com.aicourse.knowledge.domain.KnowledgePointService knowledgePointService;
    @MockitoBean
    private com.aicourse.learning.domain.LearningRecommendationService learningRecommendationService;
    @MockitoBean
    private com.aicourse.shared.security.CourseAccessControl courseAccessControl;

    @MockitoBean
    private com.aicourse.ai.application.AiTutorContextService tutorContextService;

    // ==================== 智能问答 ====================

    @Test
    @DisplayName("POST /ai/qa/ask - TEACHER 智能答疑返回 code=200 且字段透传")
    void qaAsk_authorized_passes_security() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L); // 库里 user_id NOT NULL：夹具必须带归属人
        session.setSessionId("sess-1");
        when(aiChatSessionService.createSession(anyLong(), any(), any())).thenReturn(session);
        when(aiChatSessionService.getMessages(anyString())).thenReturn(Collections.emptyList());
        when(aiService.ragAsk(anyString(), any())).thenReturn(new QaAnswerVO("RAG答案",
                List.of(new QaSourceVO(9L, "<b>第6章 传输层</b>", 0.9937, "三次握手同步初始序号")),
                ContractPaths.MODE_ENGINE));

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是闭包\",\"courseId\":\"2\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.answer").value("RAG答案"))
                .andExpect(jsonPath("$.data.sessionId").value("sess-1"))
                // 证据来源必须透出：前端可忽略，验收/排障据此区分引擎应答与降级作答
                .andExpect(jsonPath("$.data.mode").value(ContractPaths.MODE_ENGINE))
                // 溯源下发：出处随答案一并返回，按纯文本契约原样下发
                .andExpect(jsonPath("$.data.sources[0].documentId").value(9))
                .andExpect(jsonPath("$.data.sources[0].documentName").value("<b>第6章 传输层</b>"))
                .andExpect(jsonPath("$.data.sources[0].relevanceScore").value(0.9937))
                .andExpect(jsonPath("$.data.sources[0].snippet").value("三次握手同步初始序号"));

        verify(aiService).ragAsk(eq("什么是闭包"), eq(2L));
        // 跨课程 AI 统计修复：入口收到的 courseId 必须写入会话，不再被丢弃（原先固定传 null）
        verify(aiChatSessionService).createSession(eq(1L), any(), eq(2L));
    }


    @Test
    @DisplayName("POST /ai/qa/ask - 未认证返回401")
    void qaAsk_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/qa/ask - 回答与出处按纯文本下发，中文引号/尖括号不得变成 HTML 实体（B-13 ⑭）")
    void qaAsk_returnsPlainTextWithoutHtmlEntities() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L); // 库里 user_id NOT NULL：夹具必须带归属人
        session.setSessionId("sess-1");
        when(aiChatSessionService.createSession(anyLong(), any(), any())).thenReturn(session);
        String raw = "他说“闭包”就是 <script> 之前的作用域…&";
        when(aiService.ragAsk(anyString(), any())).thenReturn(new QaAnswerVO(raw,
                List.of(new QaSourceVO(9L, "第6章 “传输层”", 0.9, "a & b"))));

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是闭包\",\"courseId\":\"2\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value(raw))
                .andExpect(jsonPath("$.data.sources[0].documentName").value("第6章 “传输层”"))
                .andExpect(jsonPath("$.data.sources[0].snippet").value("a & b"));

        // 落库的也必须是原文：被转义的文本会把实体码带进下一轮上下文
        verify(aiChatSessionService).appendMessage(eq("sess-1"), eq("assistant"), eq(raw),
                anyString(), anyString());
    }

    @Test
    @DisplayName("POST /ai/qa/ask - 携带章节上下文：提示词增强、原问题落库、上下文回传")
    void qaAsk_withChapterContext_enrichesPromptAndReturnsContext() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L);
        session.setSessionId("sess-ctx");
        when(aiChatSessionService.createSession(anyLong(), any(), any())).thenReturn(session);
        when(aiService.ragAsk(anyString(), eq(2L))).thenReturn(new QaAnswerVO("本章答案", List.of(),
                ContractPaths.MODE_ENGINE));
        when(tutorContextService.resolve(eq(2L), eq(10L), isNull(), any())).thenReturn(
                new com.aicourse.ai.application.AiTutorContextService.ResolvedContext(
                        2L,
                        Map.of("chapterId", 10L, "chapterTitle", "第3章 传输层"),
                        "【课程学习上下文】\n当前章节：第3章 传输层"));

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"这一章讲什么\",\"courseId\":\"2\",\"chapterId\":10}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value("本章答案"))
                .andExpect(jsonPath("$.data.context.chapterTitle").value("第3章 传输层"));

        verify(aiService).ragAsk(argThat(question ->
                question.contains("当前章节：第3章 传输层")
                        && question.endsWith("用户问题：这一章讲什么")), eq(2L));
        // 上下文只进提示词，会话历史仍保存用户原问题
        verify(aiChatSessionService).appendMessage("sess-ctx", "user", "这一章讲什么");
    }

    @Test
    @DisplayName("GET /ai/qa/stream - 携带知识点上下文：上下文帧先于增量帧")
    void streamChat_withPointContext_emitsContextFrame() {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L);
        session.setSessionId("s1");
        session.setCourseId(2L);
        when(aiChatSessionService.getBySessionId("s1")).thenReturn(session);
        when(aiChatSessionService.getMessages("s1")).thenReturn(Collections.emptyList());
        when(tutorContextService.resolve(eq(2L), isNull(), eq(101L), any())).thenReturn(
                new com.aicourse.ai.application.AiTutorContextService.ResolvedContext(
                        2L,
                        Map.of("knowledgePointId", 101L, "knowledgePointName", "TCP 拥塞控制"),
                        "【课程学习上下文】\n当前知识点：TCP 拥塞控制"));
        when(aiService.streamChat(contains("当前知识点：TCP 拥塞控制"), eq(2L), anyList()))
                .thenReturn(new QaStreamVO(Flux.just("答"), List.of()));

        AIController controller = new AIController(aiService, aiChatSessionService,
                new com.aicourse.shared.security.AIAccessSupport(courseAccessControl), tutorContextService);
        Authentication auth = new UsernamePasswordAuthenticationToken(1L, null, List.of());

        List<String> frames = controller.streamChat("讲解一下", 2L, "s1", null, 101L, auth)
                .collectList().block();

        assertNotNull(frames);
        assertEquals(5, frames.size());
        assertEquals("{\"done\":true}", frames.get(4));
        assertTrue(frames.get(0).contains("\"sessionId\":\"s1\""));
        assertTrue(frames.get(1).contains("\"knowledgePointName\":\"TCP 拥塞控制\""));
        // 原问题落库，拼接前缀不进入历史
        verify(aiChatSessionService).appendMessage("s1", "user", "讲解一下");
    }

    @Test
    @DisplayName("POST /ai/qa/ask - 无课程 ACL 的 courseId：403 且不调用模型/RAG")
    void qaAsk_courseAccessDenied_forbidden() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程，无权查看课程内容"))
                .when(courseAccessControl).assertCanReadCourse(eq(2L), any());

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是闭包\",\"courseId\":\"2\"}")
                        .with(withUser(9L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        verify(aiService, never()).ragAsk(anyString(), any());
        verify(aiChatSessionService, never()).createSession(any(), any(), any());
    }

    @Test
    @DisplayName("GET /ai/recommendations/questions - 无课程 ACL：403，不生成题目")
    void questionRecommendations_courseAccessDenied_forbidden() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程，无权查看课程内容"))
                .when(courseAccessControl).assertCanReadCourse(eq(8L), any());

        mockMvc.perform(get("/ai/recommendations/questions?courseId=8")
                        .with(withUser(9L, "STUDENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        verify(aiService, never()).recommendQuestionsJson(any(), anyString(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate - 无课程 ACL：403，不生成路径")
    void generateLearningPath_courseAccessDenied_forbidden() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程，无权查看课程内容"))
                .when(courseAccessControl).assertCanReadCourse(eq(8L), any());

        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"8\"}")
                        .with(withUser(9L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        verify(learningPathService, never()).generatePathPersonalized(any(), any(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("POST /ai/qa/global/ask - 全局助手不读课程：无 courseId 正常返回")
    void qaAskGlobal_withoutCourse_returnsAnswer() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(9L);
        session.setSessionId("global-sess");
        when(aiChatSessionService.createSession(9L, null, null)).thenReturn(session);
        when(aiService.ragAsk("什么是TCP", null))
                .thenReturn(new QaAnswerVO("通用回答", Collections.emptyList()));

        MvcResult mvc = mockMvc.perform(post("/ai/qa/global/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是TCP\"}")
                        .with(withUser(9L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value("通用回答"));

        verify(aiService).ragAsk(eq("什么是TCP"), isNull());
    }

    @Test
    @DisplayName("POST /ai/qa/global/ask - 全局助手携带 courseId：400，防止借课程上下文读私有资料")
    void qaAskGlobal_withCourse_rejected() throws Exception {
        MvcResult mvc = mockMvc.perform(post("/ai/qa/global/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是TCP\",\"courseId\":\"2\"}")
                        .with(withUser(9L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        verify(aiService, never()).ragAsk(anyString(), any());
    }


    void qaAsk_student_authorized_200() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(2L); // 库里 user_id NOT NULL：夹具必须带归属人
        session.setSessionId("sess-1");
        when(aiChatSessionService.createSession(anyLong(), any(), any())).thenReturn(session);
        when(aiChatSessionService.getMessages(anyString())).thenReturn(Collections.emptyList());
        when(aiService.ragAsk(anyString(), any())).thenReturn(new QaAnswerVO("RAG答案", Collections.emptyList()));

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是闭包\",\"courseId\":\"2\"}").with(withUser(2L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.answer").value("RAG答案"))
                .andExpect(jsonPath("$.data.sources").isArray())
                .andExpect(jsonPath("$.data.sources").isEmpty());

        verify(aiService).ragAsk(eq("什么是闭包"), eq(2L));
    }


    @Test
    @DisplayName("POST /ai/qa/continue - TEACHER 继续对话返回 code=200 且字段透传")
    void qaContinue_authorized_passes_security() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L); // 库里 user_id NOT NULL：夹具必须带归属人
        session.setSessionId("sess-1");
        when(aiChatSessionService.getBySessionId(anyString())).thenReturn(session);
        when(aiChatSessionService.getMessages(anyString())).thenReturn(Collections.emptyList());
        when(aiService.chat(anyList(), anyLong())).thenReturn("继续答案");

        MvcResult mvc = mockMvc.perform(post("/ai/qa/continue").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"继续\",\"sessionId\":\"sess-1\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.answer").value("继续答案"))
                .andExpect(jsonPath("$.data.sessionId").value("sess-1"));

        verify(aiChatSessionService).getBySessionId(eq("sess-1"));
        verify(aiService).chat(anyList(), eq(1L));
    }


    @Test
    @DisplayName("POST /ai/qa/continue - 未认证返回401")
    void qaContinue_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/qa/continue").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/qa/continue - STUDENT角色可访问（AI助教对学生开放）")
    void qaContinue_student_authorized_200() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(2L); // 库里 user_id NOT NULL：夹具必须带归属人
        session.setSessionId("sess-1");
        when(aiChatSessionService.getBySessionId(anyString())).thenReturn(session);
        when(aiChatSessionService.getMessages(anyString())).thenReturn(Collections.emptyList());
        when(aiService.chat(anyList(), anyLong())).thenReturn("继续答案");

        MvcResult mvc = mockMvc.perform(post("/ai/qa/continue").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"继续\",\"sessionId\":\"sess-1\"}").with(withUser(2L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.answer").value("继续答案"));

        verify(aiChatSessionService).getBySessionId(eq("sess-1"));
        verify(aiService).chat(anyList(), eq(2L));
    }


    @Test
    @DisplayName("GET /ai/qa/sessions - STUDENT 获取会话列表返回 code=200 且为数组")
    void getSessions_authorized_passes_security() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L); // 库里 user_id NOT NULL：夹具必须带归属人
        session.setSessionId("s1");
        session.setTitle("标题");
        session.setMessageCount(3);
        session.setCourseId(2L);
        when(aiChatSessionService.listSessions(anyLong())).thenReturn(List.of(session));
        when(aiChatSessionService.getMessages(anyString())).thenReturn(Collections.emptyList());

        MvcResult mvc = mockMvc.perform(get("/ai/qa/sessions").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].sessionId").value("s1"))
                // 前端只展示本课程历史：列表必须带课程归属，缺失会被整批筛掉
                .andExpect(jsonPath("$.data[0].courseId").value(2));

        verify(aiChatSessionService).listSessions(eq(1L));
    }


    @Test
    @DisplayName("GET /ai/qa/sessions - 未认证返回401")
    void getSessions_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/ai/qa/sessions"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /ai/qa/sessions/{id} - 本人可读，返回持久化消息正文供前端回放")
    void getSessionDetail_owner_returns_messages() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L);
        session.setSessionId("s1");
        session.setTitle("上次问的分层");
        session.setCourseId(2L);
        AiChatMessage user = new AiChatMessage();
        user.setRole("user");
        user.setContent("上次我问了什么？");
        AiChatMessage assistant = new AiChatMessage();
        assistant.setRole("assistant");
        assistant.setContent("上次你问的是协议分层。");
        when(aiChatSessionService.getBySessionId("s1")).thenReturn(session);
        when(aiChatSessionService.getMessages("s1")).thenReturn(List.of(user, assistant));

        MvcResult mvc = mockMvc.perform(get("/ai/qa/sessions/s1").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("上次问的分层"))
                .andExpect(jsonPath("$.data.messages[0].role").value("user"))
                .andExpect(jsonPath("$.data.messages[0].content").value("上次我问了什么？"))
                .andExpect(jsonPath("$.data.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.data.messages[1].content").value("上次你问的是协议分层。"));

        verify(aiChatSessionService).getMessages("s1");
    }

    @Test
    @DisplayName("GET /ai/qa/sessions/{id} - 他人会话 403，且不读消息")
    void getSessionDetail_otherUser_forbidden() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(2L);
        session.setSessionId("s1");
        when(aiChatSessionService.getBySessionId("s1")).thenReturn(session);

        MvcResult mvc = mockMvc.perform(get("/ai/qa/sessions/s1").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        verify(aiChatSessionService, never()).getMessages(anyString());
    }

    @Test
    @DisplayName("GET /ai/qa/stream - 续接会话：首帧下发 sessionId，历史进模型，问答双向落库")
    void streamChat_existingSession_persistsAndPassesHistory() {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L);
        session.setSessionId("s1");
        session.setCourseId(2L);
        AiChatMessage previousUser = new AiChatMessage();
        previousUser.setRole("user");
        previousUser.setContent("上一问");
        AiChatMessage previousAssistant = new AiChatMessage();
        previousAssistant.setRole("assistant");
        previousAssistant.setContent("上一答");
        when(aiChatSessionService.getBySessionId("s1")).thenReturn(session);
        when(aiChatSessionService.getMessages("s1")).thenReturn(List.of(previousUser, previousAssistant));
        when(aiService.streamChat(eq("新问题"), eq(2L), anyList()))
                .thenReturn(new QaStreamVO(Flux.just("新", "回答"), List.of()));

        AIController controller = new AIController(aiService, aiChatSessionService,
                new com.aicourse.shared.security.AIAccessSupport(courseAccessControl), tutorContextService);
        Authentication auth = new UsernamePasswordAuthenticationToken(1L, null, List.of());

        List<String> frames = controller.streamChat("新问题", 2L, "s1", null, null, auth)
                .collectList().block();

        assertNotNull(frames);
        assertTrue(frames.get(0).contains("\"sessionId\":\"s1\""));
        // 历史只带 user/assistant 两条，本轮问题由模型侧单独追加，不能重复进上下文
        verify(aiService).streamChat(eq("新问题"), eq(2L), argThat(history ->
                history.size() == 2
                        && "user".equals(history.get(0).get("role"))
                        && "上一问".equals(history.get(0).get("content"))
                        && "assistant".equals(history.get(1).get("role"))));
        verify(aiChatSessionService).appendMessage("s1", "user", "新问题");
        // 无来源也要落 "[]"，与“未知(null)”区分：前端可按数组语义直接渲染
        verify(aiChatSessionService).appendMessage(eq("s1"), eq("assistant"), eq("新回答"),
                anyString(), eq("[]"));
    }


    // ==================== 作文批改 ====================

    @Test
    @DisplayName("POST /ai/essay/correct - TEACHER 作文批改返回 code=200 且字段透传")
    void essayCorrect_authorized_passes_security() throws Exception {
        when(aiService.generateContent(anyString(), anyString())).thenReturn("批改结果");

        MvcResult mvc = mockMvc.perform(post("/ai/essay/correct").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"我的作文\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.result").value("批改结果"));

        verify(aiService).generateContent(eq("correct"), eq("我的作文"));
    }


    @Test
    @DisplayName("POST /ai/essay/correct - 未认证返回401")
    void essayCorrect_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/essay/correct").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/essay/correct - STUDENT角色可访问（AI助教对学生开放）")
    void essayCorrect_student_authorized_200() throws Exception {
        when(aiService.generateContent(anyString(), anyString())).thenReturn("批改结果");

        MvcResult mvc = mockMvc.perform(post("/ai/essay/correct").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"我的作文\"}").with(withUser(2L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.result").value("批改结果"));

        verify(aiService).generateContent(eq("correct"), eq("我的作文"));
    }


    @Test
    @DisplayName("POST /ai/essay/polish - TEACHER 作文润色返回 code=200 且字段透传")
    void essayPolish_authorized_passes_security() throws Exception {
        when(aiService.generateContent(anyString(), anyString())).thenReturn("润色结果");

        MvcResult mvc = mockMvc.perform(post("/ai/essay/polish").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"我的作文\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.result").value("润色结果"));

        verify(aiService).generateContent(eq("polish"), any());
    }


    @Test
    @DisplayName("POST /ai/essay/polish - 未认证返回401")
    void essayPolish_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/essay/polish").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/essay/polish - STUDENT角色可访问（AI助教对学生开放）")
    void essayPolish_student_authorized_200() throws Exception {
        when(aiService.generateContent(anyString(), anyString())).thenReturn("润色结果");

        MvcResult mvc = mockMvc.perform(post("/ai/essay/polish").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"我的作文\"}").with(withUser(2L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.result").value("润色结果"));

        verify(aiService).generateContent(eq("polish"), any());
    }


    // ==================== 智能推荐 ====================

    @Test
    @DisplayName("GET /ai/recommendations/learning - STUDENT 学习推荐返回 code=200 且字段透传")
    void learningRecommendations_authorized_passes_security() throws Exception {
        // 业务编排已下沉至 LearningRecommendationService，Controller 仅做委托
        Map<String, Object> recommendationResult = new HashMap<>();
        recommendationResult.put("recommendation", "推荐文本");
        recommendationResult.put("dataDriven", true);
        when(learningRecommendationService.recommendLearning(anyLong())).thenReturn(recommendationResult);

        MvcResult mvc = mockMvc.perform(get("/ai/recommendations/learning").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.recommendation").value("推荐文本"))
                .andExpect(jsonPath("$.data.dataDriven").value(true));

        verify(learningRecommendationService).recommendLearning(anyLong());
    }


    @Test
    @DisplayName("GET /ai/recommendations/learning - 未认证返回401")
    void learningRecommendations_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/ai/recommendations/learning"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /ai/recommendations/questions - STUDENT 题目推荐返回 code=200 且字段透传")
    void questionRecommendations_authorized_passes_security() throws Exception {
        when(aiService.recommendQuestionsJson(anyLong(), anyString(), anyInt()))
                .thenReturn("{\"questions\":[{\"content\":\"Q1\",\"type\":\"SINGLE_CHOICE\",\"difficulty\":\"EASY\"}]}");
        when(aiService.parseQuestions(anyString(), any()))
                .thenReturn(List.of(Map.of("content", "Q1", "type", "SINGLE_CHOICE", "difficulty", "EASY")));

        MvcResult mvc = mockMvc.perform(get("/ai/recommendations/questions?courseId=5&difficulty=EASY").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.courseId").value(5))
                .andExpect(jsonPath("$.data.recommendations[0].content").value("Q1"));

        verify(aiService).recommendQuestionsJson(eq(5L), eq("EASY"), eq(3));
        verify(aiService).parseQuestions(anyString(), eq("EASY"));
    }


    @Test
    @DisplayName("GET /ai/recommendations/questions?courseId=1&difficulty=test - 未认证返回401")
    void questionRecommendations_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/ai/recommendations/questions?courseId=1&difficulty=test"))
                .andExpect(status().isUnauthorized());
    }


    // ==================== 学情分析 ====================

    @Test
    @DisplayName("GET /ai/analysis/weak-points - STUDENT 薄弱点分析返回 code=200 且字段透传")
    void weakPointsAnalysis_authorized_passes_security() throws Exception {
        when(analyticsService.getUserDashboard(anyLong())).thenReturn(Map.of("score", 80));
        when(aiService.analyzeWeakPoints(any()))
                .thenReturn(List.of(Map.of("description", "薄弱点描述", "severity", "LOW")));

        MvcResult mvc = mockMvc.perform(get("/ai/analysis/weak-points?courseId=5").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.weakPoints[0].description").value("薄弱点描述"));

        verify(analyticsService).getUserDashboard(eq(1L));
        verify(aiService).analyzeWeakPoints(any());
    }


    @Test
    @DisplayName("GET /ai/analysis/weak-points?courseId=1 - 未认证返回401")
    void weakPointsAnalysis_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/ai/analysis/weak-points?courseId=1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /ai/advice/learning - STUDENT 学习建议返回 code=200 且字段透传")
    void learningAdvice_authorized_passes_security() throws Exception {
        when(analyticsService.getUserDashboard(anyLong())).thenReturn(Map.of("score", 80));
        when(aiService.generateLearningAdvice(any())).thenReturn(Map.of(
                "summary", "学习建议",
                "items", List.of(Map.of("title", "标题1", "detail", "详情1", "level", "HIGH"))));

        MvcResult mvc = mockMvc.perform(get("/ai/advice/learning?courseId=5").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.summary").value("学习建议"))
                .andExpect(jsonPath("$.data.items[0].title").value("标题1"));

        verify(aiService).generateLearningAdvice(any());
    }


    @Test
    @DisplayName("GET /ai/advice/learning?courseId=1 - 未认证返回401")
    void learningAdvice_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/ai/advice/learning?courseId=1"))
                .andExpect(status().isUnauthorized());
    }


    // ==================== 学习路径 ====================

    @Test
    @DisplayName("POST /ai/learning-path/generate - TEACHER 生成学习路径返回 code=200 且字段透传")
    void generateLearningPath_authorized_passes_security() throws Exception {
        LearningPath lp = new LearningPath();
        lp.setId(99L);
        when(learningPathService.generatePathPersonalized(eq(1L), eq(5L), anyString(), anyString(), isNull()))
                .thenReturn(lp);

        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"5\",\"goal\":\"掌握核心\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("created"));

        verify(learningPathService).generatePathPersonalized(eq(1L), eq(5L), anyString(), eq("掌握核心"), isNull());
    }


    @Test
    @DisplayName("POST /ai/learning-path/generate - 未认证返回401")
    void generateLearningPath_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/learning-path/generate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/learning-path/generate - STUDENT 自助生成返回 code=200")
    void generateLearningPath_student_self_service_200() throws Exception {
        LearningPath lp = new LearningPath();
        lp.setId(100L);
        when(learningPathService.generatePathPersonalized(eq(2L), eq(5L), anyString(), anyString(), isNull()))
                .thenReturn(lp);

        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"5\",\"goal\":\"补齐薄弱点\"}").with(withUser(2L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("created"));

        verify(learningPathService).generatePathPersonalized(
                eq(2L), eq(5L), anyString(), eq("补齐薄弱点"), isNull());
    }


    // ==================== AI 上游不可用的对外语义（DR-74-B） ====================
    //
    // 钉的是"失败在协议层就得是失败"：这四个端点原先在 LLM 挂掉时返回
    // HTTP 200 / code 200 / message=success，正文是 "AI 服务暂时不可用，请稍后再试。"
    // （手册 DR-74 实测：问答与批改如此，出题把这句当 JSON 解析报 400，建议报"未返回有效建议"）。

    private static LLMUnavailableException credentialDown() {
        return new LLMUnavailableException(LLMUnavailableException.Kind.CREDENTIAL_REJECTED,
                "大模型 [deepseek] 凭据被拒（HTTP 401）：API Key 无效、已失效或不属于该供应商，请联系管理员更换");
    }

    @Test
    @DisplayName("POST /ai/qa/ask - 大模型凭据被拒必须落 503，而非 200 带降级文案")
    void qaAsk_llmDown_returns503() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setUserId(1L); // 库里 user_id NOT NULL：夹具必须带归属人
        session.setSessionId("sess-down");
        when(aiChatSessionService.createSession(anyLong(), any(), any())).thenReturn(session);
        when(aiChatSessionService.getMessages(anyString())).thenReturn(Collections.emptyList());
        when(aiService.ragAsk(anyString(), any())).thenThrow(credentialDown());

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是闭包\",\"courseId\":\"2\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503))
                // 文案要能指认病因：出现"凭据被拒/401"才算可诊断，"暂时不可用"这种无差别句不行
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("凭据")));
    }

    @Test
    @DisplayName("POST /ai/essay/correct - 批改调用失败落 503")
    void essayCorrect_llmDown_returns503() throws Exception {
        when(aiService.generateContent(anyString(), anyString())).thenThrow(credentialDown());

        MvcResult mvc = mockMvc.perform(post("/ai/essay/correct").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"我的作文\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503));
    }

    @Test
    @DisplayName("GET /ai/advice/learning - 503 不能被控制器重写成 400「生成学习建议失败」")
    void learningAdvice_llmDown_keeps503() throws Exception {
        when(analyticsService.getUserDashboard(anyLong())).thenReturn(new HashMap<>());
        when(aiService.generateLearningAdvice(any())).thenThrow(credentialDown());

        MvcResult mvc = mockMvc.perform(get("/ai/advice/learning").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503));
    }

    @Test
    @DisplayName("GET /ai/analysis/weak-points - 上游故障不得伪装成 severity=LOW 的分析条目")
    void weakPoints_llmDown_returns503() throws Exception {
        when(analyticsService.getUserDashboard(anyLong())).thenReturn(new HashMap<>());
        when(aiService.analyzeWeakPoints(any())).thenThrow(credentialDown());

        MvcResult mvc = mockMvc.perform(get("/ai/analysis/weak-points").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503));
    }

    // ==================== 已废弃兼容接口（端点已移除，仅保留安全行为断言） ====================
    // 历史遗留端点 /chat /generate-question /generate-summary /check-plagiarism /rag/ask
    // 已从 AIController 移除（见类注释），对应成功路径测试一并删除；
    // 未认证 401 / 越权 403 断言仍有效（安全过滤器先于路由匹配生效）。

    @Test
    @DisplayName("POST /ai/chat - 未认证返回401")
    void chat_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/chat").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/chat - STUDENT角色返回403")
    void chat_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/ai/chat").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }


    @Test
    @DisplayName("POST /ai/generate-question - 未认证返回401")
    void generateQuestion_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/generate-question").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/generate-question - STUDENT角色返回403")
    void generateQuestion_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/ai/generate-question").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }


    @Test
    @DisplayName("POST /ai/generate-summary - 未认证返回401")
    void generateSummary_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/generate-summary").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/generate-summary - STUDENT角色返回403")
    void generateSummary_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/ai/generate-summary").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }


    @Test
    @DisplayName("POST /ai/check-plagiarism - 未认证返回401")
    void checkPlagiarism_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/ai/check-plagiarism").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /ai/check-plagiarism - STUDENT角色返回403")
    void checkPlagiarism_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/ai/check-plagiarism").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }


    @Test
    @DisplayName("GET /ai/rag/ask?courseId=1 - 未认证返回401")
    void ragAsk_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/ai/rag/ask?courseId=1"))
                .andExpect(status().isUnauthorized());
    }

}
