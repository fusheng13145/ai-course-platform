package com.aicourse.ai.api;

import com.aicourse.ai.domain.AiAssistantService;
import com.aicourse.ai.domain.AiDialogueComponent;
import com.aicourse.identity.domain.UserService;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.ai.model.AiChatMessage;
import com.aicourse.ai.model.AiChatSession;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.exception.LLMUnavailableException;
import com.aicourse.ai.domain.AiChatSessionService;
import com.aicourse.ai.domain.AIService;
import com.aicourse.analytics.domain.AnalyticsService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.learning.domain.LearningPathService;
import com.aicourse.learning.domain.LearningRecommendationService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.ai.model.QaAnswerVO;
import com.aicourse.ai.model.QaSourceVO;
import com.aicourse.ai.model.QaStreamVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AIController 覆盖率补强测试（不改动既有 {@link AIControllerTest}，专攻其未触及的分支与异常包装路径）。
 *
 * <p>逐条枚举源码分支后设计的用例族：</p>
 * <ul>
 *     <li>会话定位分叉：sessionId 提供且命中已有会话 / 未提供而新建 / 未命中退化新建；</li>
 *     <li>空值分叉：courseId 为 null、AI 返回 null（回落空串）、历史消息 content 为 null、
 *         会话 title/createdAt/updatedAt 有无、lastMessage 空与超长截断（&gt;100 加省略号）；</li>
 *     <li>推荐与学情：无 courseId 时跳过生成、difficulty 缺省回落 MEDIUM、生成异常包装为 400；</li>
 *     <li>未登录语义：principal 为 null 的已认证主体 → 列表类接口返回空、建议接口 401（ApiCode.UNAUTHORIZED）、
 *         路径生成接口 400「缺少必要参数」；</li>
 *     <li>学习路径（含个性化端点全量分支）：goal 缺省文案、masteryData 缺失/空 Map/非数值值、
 *         掌握度驱动路径名与 personalized 标志、服务抛错包装；</li>
 *     <li>纯文本契约：user 输入与 AI 返回均按原文落库/回显，服务端不做 HTML 转义（前端只插值）。</li>
 * </ul>
 *
 * <p>鉴权面断言沿用 SecurityConfig 规则：POST /ai/qa/*、/ai/essay/* 任意已登录角色可用；
 * 其余 POST /ai/** 仅 TEACHER/ADMIN；所有 /ai/** 未认证一律 401。</p>
 */
@WebMvcTest({AIController.class, AIInsightController.class, AILearningPathController.class})
// SSE 用例（/ai/qa/stream）在异步 dispatch 时 MockHttpServletResponse 的 header map 仍会
// 被流式线程写入，而 MockMvc 默认的 PrintingResultHandler 恰好在这一刻遍历 headers，
// 偶发 ConcurrentModificationException（CI 上复现过，本地难复现）。关掉默认打印即可消除：
// 断言全部落在响应体上，不依赖控制台输出。
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import({com.aicourse.shared.security.AIAccessSupport.class,
        com.aicourse.enrollment.application.CourseEnrollmentApplicationService.class})
class AIControllerCoverageTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.identity.domain.UserService userService;

    @MockitoBean
    private com.aicourse.shared.security.AdminScopeGuard adminScopeGuard;

    @MockitoBean
    private com.aicourse.shared.security.TeachingClassAccessControl teachingClassAccessControl;

    @MockitoBean
    private AIService aiService;
    @MockitoBean
    private AnalyticsService analyticsService;
    @MockitoBean
    private LearningPathService learningPathService;
    @MockitoBean
    private CourseEnrollmentService courseEnrollmentService;
    @MockitoBean
    private CourseService courseService;
    @MockitoBean
    private AiChatSessionService aiChatSessionService;
    @MockitoBean
    private com.aicourse.ai.domain.AiAssistantService aiAssistantService;
    @MockitoBean
    private LearningRecommendationService learningRecommendationService;
    @MockitoBean
    private KnowledgePointService knowledgePointService;
    @MockitoBean
    private com.aicourse.shared.security.CourseAccessControl courseAccessControl;

    @MockitoBean
    private com.aicourse.ai.application.AiTutorContextService tutorContextService;

    /**
     * 会话夹具。owner 必须显式给出：库里 ai_chat_sessions.user_id 是 NOT NULL，
     * 且控制器自 2026-11-06 起做归属比对（见 AIController#assertSessionOwned），
     * 不带归属人的夹具读成的红灯不是产品缺陷。
     */
    private static AiChatSession session(String sessionId, Long owner) {
        AiChatSession s = new AiChatSession();
        s.setSessionId(sessionId);
        s.setUserId(owner);
        return s;
    }

    private static AiChatMessage message(String role, String content) {
        AiChatMessage m = new AiChatMessage();
        m.setRole(role);
        m.setContent(content);
        return m;
    }

    // ==================== /ai/qa/ask ====================

    @Test
    @DisplayName("POST /ai/qa/ask - 携带已存在 sessionId：复用会话不新建，AI 返回内容按纯文本原样下发")
    void qaAsk_existingSession_reusedAndPlainText() throws Exception {
        when(aiChatSessionService.getBySessionId("s-9")).thenReturn(session("s-9", 5L));
        when(aiService.ragAsk("什么是闭包", null))
                .thenReturn(new QaAnswerVO("“答案”<em>原文</em>",
                        List.of(new QaSourceVO(3L, "第<1>章", 0.8, "<script>危险片段</script>"))));

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是闭包\",\"sessionId\":\"s-9\"}")
                        .with(withUser(5L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.answer").value("“答案”<em>原文</em>"))
                .andExpect(jsonPath("$.data.sessionId").value("s-9"))
                // 纯文本契约：服务端不转义，中文引号与标签原样下发，前端只许插值
                .andExpect(jsonPath("$.data.sources[0].documentName").value("第<1>章"))
                .andExpect(jsonPath("$.data.sources[0].snippet").value("<script>危险片段</script>"))
                .andExpect(jsonPath("$.data.sources[0].documentId").value(3))
                .andExpect(jsonPath("$.data.sources[0].relevanceScore").value(0.8));

        // 命中已有会话：不得再新建；courseId 未提供时以 null 透传 RAG
        verify(aiChatSessionService, never()).createSession(any(), any(), any());
        verify(aiService).ragAsk(eq("什么是闭包"), isNull());
        verify(aiChatSessionService).appendMessage("s-9", "user", "什么是闭包");
        verify(aiChatSessionService).appendMessage(eq("s-9"), eq("assistant"), eq("“答案”<em>原文</em>"),
                anyString(), anyString());
    }

    @Test
    @DisplayName("POST /ai/qa/ask - AI 返回 null：answer 回落空串而非 NPE")
    void qaAsk_nullAnswer_fallsBackToEmpty() throws Exception {
        when(aiChatSessionService.createSession(5L, null, null)).thenReturn(session("s-new", 5L));
        when(aiService.ragAsk(anyString(), any())).thenReturn(null);

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"你好\"}").with(withUser(5L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value(""))
                .andExpect(jsonPath("$.data.sessionId").value("s-new"));

        verify(aiChatSessionService, never()).getBySessionId(anyString());
    }

    // ==================== /ai/qa/continue ====================

    @Test
    @DisplayName("POST /ai/qa/continue - 无 sessionId 新建会话；历史 content 为 null 转空串；AI null 回落空串；历史原文透传")
    void qaContinue_noSession_createsAndKeepsPlainHistory() throws Exception {
        when(aiChatSessionService.createSession(2L, null, null)).thenReturn(session("s-2", 2L));
        when(aiChatSessionService.getMessages("s-2"))
                .thenReturn(List.of(message("user", null), message("assistant", "ok")));
        when(aiService.chat(anyList(), eq(2L))).thenReturn(null);

        MvcResult mvc = mockMvc.perform(post("/ai/qa/continue").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"<b>继续</b>\"}").with(withUser(2L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value(""))
                .andExpect(jsonPath("$.data.sessionId").value("s-2"));

        ArgumentCaptor<List<Map<String, String>>> captor = ArgumentCaptor.captor();
        verify(aiService).chat(captor.capture(), eq(2L));
        List<Map<String, String>> history = captor.getValue();
        assertEquals(3, history.size(), "两条历史 + 本轮用户消息");
        assertEquals("", history.get(0).get("content"), "null 历史内容应为空串");
        assertEquals("ok", history.get(1).get("content"));
        assertEquals("<b>继续</b>", history.get(2).get("content"), "用户输入按纯文本原样透传");
        verify(aiChatSessionService, never()).getBySessionId(anyString());
    }

    // ==================== /ai/qa/sessions ====================

    @Test
    @DisplayName("GET /ai/qa/sessions - 已认证但 principal 为 null：返回空列表且不查库")
    void getSessions_nullPrincipal_returnsEmpty() throws Exception {
        MvcResult mvc = mockMvc.perform(get("/ai/qa/sessions").with(withUser(null, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());

        verify(aiChatSessionService, never()).listSessions(any());
    }

    @Test
    @DisplayName("GET /ai/qa/sessions - 各字段空值分叉：title null、时间戳有值、lastMessage 空/超长截断")
    void getSessions_richSessions_coversNullAndTruncation() throws Exception {
        AiChatSession a = session("a", 7L);
        a.setTitle(null);
        a.setMessageCount(1);
        a.setCreatedAt(LocalDateTime.of(2026, 1, 2, 3, 4));
        a.setUpdatedAt(LocalDateTime.of(2026, 1, 2, 3, 5));
        AiChatSession b = session("b", 7L);
        b.setTitle("标题B");
        b.setMessageCount(2);
        AiChatSession c = session("c", 7L);
        c.setTitle("标题C");
        when(aiChatSessionService.listSessions(7L)).thenReturn(List.of(a, b, c));
        when(aiChatSessionService.getMessages("a")).thenReturn(List.of(message("user", null)));
        when(aiChatSessionService.getMessages("b")).thenReturn(List.of(message("user", "x".repeat(120))));
        when(aiChatSessionService.getMessages("c")).thenReturn(List.of());

        MvcResult mvc = mockMvc.perform(get("/ai/qa/sessions").with(withUser(7L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].title").value(""))
                .andExpect(jsonPath("$.data[0].createdAt").value("2026-01-02T03:04"))
                .andExpect(jsonPath("$.data[0].updatedAt").value("2026-01-02T03:05"))
                .andExpect(jsonPath("$.data[0].lastMessage").value(""))
                .andExpect(jsonPath("$.data[1].lastMessage").value("x".repeat(100) + "…"))
                // application.yaml 的 spring.jackson.default-property-inclusion=non_null：
                // createdAt/updatedAt 为 null 时键整体不序列化，jsonPath 视为「无值」
                .andExpect(jsonPath("$.data[2].createdAt").doesNotExist())
                .andExpect(jsonPath("$.data[2].updatedAt").doesNotExist())
                .andExpect(jsonPath("$.data[2].lastMessage").value(""));
    }

    // ==================== /ai/qa/stream ====================

    @Test
    @DisplayName("GET /ai/qa/stream - SSE 逐段下发 JSON token 帧，末尾补空 sources 帧")
    void streamChat_returnsStreamedTokens() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("s-stream-1");
        session.setUserId(1L);
        when(aiChatSessionService.createSession(anyLong(), any(), any())).thenReturn(session);
        when(aiChatSessionService.getMessages("s-stream-1")).thenReturn(List.of());
        when(aiService.streamChat(eq("hi"), isNull(), anyList()))
                .thenReturn(new QaStreamVO(reactor.core.publisher.Flux.just("A", "B"), List.of()));

        MvcResult mvc = mockMvc.perform(get("/ai/qa/stream").param("question", "hi")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                // 首帧先给客户端会话ID，再进入逐 token 帧
                .andExpect(content().string(containsString("{\"sessionId\":\"s-stream-1\"}")))
                // token 帧必须是 JSON 包装：裸文本里的换行会被 SSE 分行规则截断而失真
                .andExpect(content().string(containsString("{\"token\":\"A\"}")))
                .andExpect(content().string(containsString("{\"token\":\"B\"}")))
                // 无出处时仍要显式下发空 sources 末帧，前端据此判定检索为空而非缺帧
                .andExpect(content().string(containsString("{\"sources\":[]}")));

        // courseId 未提供：以 null 透传检索接地
        verify(aiService).streamChat(eq("hi"), isNull(), anyList());
        verify(aiChatSessionService).appendMessage("s-stream-1", "user", "hi");
        verify(aiChatSessionService).appendMessage(eq("s-stream-1"), eq("assistant"), eq("AB"),
                anyString(), anyString());
    }

    @Test
    @DisplayName("GET /ai/qa/stream - 携带 courseId 与出处：末帧下发原文 sources")
    void streamChat_withCourseId_emitsPlainTextSources() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("s-stream-2");
        session.setUserId(1L);
        session.setCourseId(7L);
        when(aiChatSessionService.createSession(anyLong(), any(), any())).thenReturn(session);
        when(aiChatSessionService.getMessages("s-stream-2")).thenReturn(List.of());
        when(aiService.streamChat(eq("什么是闭包"), eq(7L), anyList()))
                .thenReturn(new QaStreamVO(reactor.core.publisher.Flux.just("答案"),
                        List.of(new QaSourceVO(3L, "第<1>章", 0.8, "<script>危险片段</script>"))));

        MvcResult mvc = mockMvc.perform(get("/ai/qa/stream").param("question", "什么是闭包")
                        .param("courseId", "7").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        MvcResult dispatched = mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andReturn();
        // 流内含中文，而 MockHttpServletResponse 默认按 ISO-8859-1 解码（content().string() 会失真），
        // 故直接按 UTF-8 取回原始字节（SSE 规范本就要求 UTF-8）。
        String body = new String(dispatched.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertTrue(body.contains("{\"token\":\"答案\"}"), body);
        // 出处与同步问答同口径：纯文本原样下发
        assertTrue(body.contains("第<1>章"), body);
        assertTrue(body.contains("<script>危险片段</script>"), body);

        verify(aiService).streamChat(eq("什么是闭包"), eq(7L), anyList());
    }

    @Test
    @DisplayName("GET /ai/qa/stream - 服务编排处于 QA_STREAM 归属作用域内（流式落库快照的捕获点）")
    void streamChat_runsWithinQaStreamCallContext() throws Exception {
        AtomicReference<com.aicourse.ai.model.AiCallContext.Snapshot> captured =
                new AtomicReference<>();
        AiChatSession session = new AiChatSession();
        session.setSessionId("s-stream-3");
        session.setUserId(9L);
        session.setCourseId(7L);
        when(aiChatSessionService.createSession(anyLong(), any(), any())).thenReturn(session);
        when(aiChatSessionService.getMessages("s-stream-3")).thenReturn(List.of());
        // 服务层在该端点的真实链路里于作用域内捕获归属快照（AiDialogueComponent.streamChat），
        // 这里以 thenAnswer 原位捕获，验证控制器确实建立了 userId/courseId/scene 三元组作用域
        when(aiService.streamChat(eq("什么是闭包"), eq(7L), anyList())).thenAnswer(inv -> {
            captured.set(com.aicourse.ai.model.AiCallContext.capture());
            return new QaStreamVO(reactor.core.publisher.Flux.just("答案"), List.of());
        });

        MvcResult mvc = mockMvc.perform(get("/ai/qa/stream").param("question", "什么是闭包")
                        .param("courseId", "7").with(withUser(9L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc)).andExpect(status().isOk());

        org.junit.jupiter.api.Assertions.assertNotNull(captured.get(), "服务编排必须在归属作用域内执行");
        org.junit.jupiter.api.Assertions.assertEquals(9L, captured.get().userId());
        org.junit.jupiter.api.Assertions.assertEquals(7L, captured.get().courseId());
        org.junit.jupiter.api.Assertions.assertEquals("QA_STREAM", captured.get().scene());
    }

    @Test
    @DisplayName("GET /ai/qa/sessions/{id} - 会话不存在返回 404，不读取消息")
    void getSessionDetail_missing_returnsNotFound() throws Exception {
        when(aiChatSessionService.getBySessionId("missing")).thenReturn(null);

        MvcResult mvc = mockMvc.perform(get("/ai/qa/sessions/missing").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        verify(aiChatSessionService, never()).getMessages(anyString());
    }

    @Test
    @DisplayName("GET /ai/qa/sessions/{id} - 全局会话无 courseId 时不做课程 ACL")
    void getSessionDetail_globalSession_skipsCourseAcl() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("global-1");
        session.setUserId(1L);
        when(aiChatSessionService.getBySessionId("global-1")).thenReturn(session);
        when(aiChatSessionService.getMessages("global-1")).thenReturn(List.of());

        MvcResult mvc = mockMvc.perform(get("/ai/qa/sessions/global-1").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value("global-1"));
    }

    @Test
    @DisplayName("PUT /ai/qa/sessions/{id} - 自己的会话可改名，标题去首尾空白")
    void renameSession_updatesOwnTitle() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("rename-1");
        session.setUserId(1L);
        session.setTitle("旧标题");
        when(aiChatSessionService.getBySessionId("rename-1")).thenReturn(session);

        MvcResult mvc = mockMvc.perform(put("/ai/qa/sessions/rename-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"  新标题  \"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("新标题"));

        assertEquals("新标题", session.getTitle());
        verify(aiChatSessionService).updateById(session);
    }

    @Test
    @DisplayName("PUT /ai/qa/sessions/{id} - 空标题与超长标题拒绝")
    void renameSession_rejectsBlankAndOversizeTitle() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("rename-2");
        session.setUserId(1L);
        when(aiChatSessionService.getBySessionId("rename-2")).thenReturn(session);

        MvcResult blank = mockMvc.perform(put("/ai/qa/sessions/rename-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"   \"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(blank))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("会话标题不能为空"));

        MvcResult oversize = mockMvc.perform(put("/ai/qa/sessions/rename-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + "x".repeat(61) + "\"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(oversize))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("会话标题不能超过 60 个字符"));

        when(aiChatSessionService.getBySessionId("rename-missing")).thenReturn(null);
        MvcResult missing = mockMvc.perform(put("/ai/qa/sessions/rename-missing")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"新标题\"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(missing)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("PUT /ai/qa/sessions/{id} - 不能改别人的会话")
    void renameSession_rejectsOtherOwner() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("rename-3");
        session.setUserId(9L);
        when(aiChatSessionService.getBySessionId("rename-3")).thenReturn(session);

        MvcResult mvc = mockMvc.perform(put("/ai/qa/sessions/rename-3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"偷改\"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isForbidden());

        verify(aiChatSessionService, never()).updateById(any(AiChatSession.class));
    }

    @Test
    @DisplayName("DELETE /ai/qa/sessions/{id} - 自己的会话逻辑删除，别人的会话 403")
    void deleteSession_checksOwnership() throws Exception {
        AiChatSession mine = new AiChatSession();
        mine.setSessionId("delete-1");
        mine.setUserId(1L);
        when(aiChatSessionService.getBySessionId("delete-1")).thenReturn(mine);

        MvcResult ok = mockMvc.perform(delete("/ai/qa/sessions/delete-1").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(ok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));
        verify(aiChatSessionService).deleteSession("delete-1");

        AiChatSession other = new AiChatSession();
        other.setSessionId("delete-2");
        other.setUserId(9L);
        when(aiChatSessionService.getBySessionId("delete-2")).thenReturn(other);

        MvcResult forbidden = mockMvc.perform(delete("/ai/qa/sessions/delete-2").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(forbidden)).andExpect(status().isForbidden());
        verify(aiChatSessionService, never()).deleteSession("delete-2");

        when(aiChatSessionService.getBySessionId("delete-3")).thenReturn(null);
        MvcResult missing = mockMvc.perform(delete("/ai/qa/sessions/delete-3").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(missing)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /ai/qa/stream - 会话不存在在开流前返回 404")
    void streamChat_existingSession_missing_returnsNotFound() throws Exception {
        when(aiChatSessionService.getBySessionId("missing")).thenReturn(null);

        mockMvc.perform(get("/ai/qa/stream").param("question", "hi").param("sessionId", "missing")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        verify(aiService, never()).streamChat(anyString(), any(), anyList());
    }

    @Test
    @DisplayName("GET /ai/qa/stream - 全局会话不能带课程ID继续")
    void streamChat_globalSession_withCourseId_rejected() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("global-2");
        session.setUserId(1L);
        when(aiChatSessionService.getBySessionId("global-2")).thenReturn(session);

        mockMvc.perform(get("/ai/qa/stream").param("question", "hi").param("courseId", "7")
                        .param("sessionId", "global-2").with(withUser(1L, "STUDENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        verify(aiService, never()).streamChat(anyString(), any(), anyList());
    }

    @Test
    @DisplayName("GET /ai/qa/stream - 课程会话必须携带课程ID")
    void streamChat_courseSession_withoutCourseId_rejected() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("course-1");
        session.setUserId(1L);
        session.setCourseId(7L);
        when(aiChatSessionService.getBySessionId("course-1")).thenReturn(session);

        mockMvc.perform(get("/ai/qa/stream").param("question", "hi")
                        .param("sessionId", "course-1").with(withUser(1L, "STUDENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        verify(aiService, never()).streamChat(anyString(), any(), anyList());
    }

    @Test
    @DisplayName("GET /ai/qa/stream - 会话课程与请求课程不一致时拒绝")
    void streamChat_courseMismatch_rejected() throws Exception {
        AiChatSession session = new AiChatSession();
        session.setSessionId("course-2");
        session.setUserId(1L);
        session.setCourseId(7L);
        when(aiChatSessionService.getBySessionId("course-2")).thenReturn(session);

        mockMvc.perform(get("/ai/qa/stream").param("question", "hi").param("courseId", "8")
                        .param("sessionId", "course-2").with(withUser(1L, "STUDENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        verify(aiService, never()).streamChat(anyString(), any(), anyList());
    }

    @Test
    @DisplayName("流式续接：空正文/非法角色/空记录不进入模型上下文")
    void streamChat_history_filtersInvalidMessages() {
        AiChatSession session = new AiChatSession();
        session.setSessionId("history-1");
        session.setUserId(1L);
        AiChatMessage nullRole = new AiChatMessage();
        nullRole.setContent("无角色");
        AiChatMessage system = new AiChatMessage();
        system.setRole("system");
        system.setContent("系统提示不应透传");
        AiChatMessage blank = new AiChatMessage();
        blank.setRole("assistant");
        blank.setContent("   ");
        AiChatMessage user = new AiChatMessage();
        user.setRole("user");
        user.setContent("上一问");
        AiChatMessage assistant = new AiChatMessage();
        assistant.setRole("assistant");
        assistant.setContent("上一答");
        when(aiChatSessionService.getBySessionId("history-1")).thenReturn(session);
        when(aiChatSessionService.getMessages("history-1"))
                .thenReturn(java.util.Arrays.asList(null, nullRole, system, blank, user, assistant));
        when(aiService.streamChat(eq("新问题"), isNull(), anyList()))
                .thenReturn(new QaStreamVO(reactor.core.publisher.Flux.just("答"), List.of()));

        AIController controller = new AIController(aiService, aiChatSessionService,
                new com.aicourse.shared.security.AIAccessSupport(courseAccessControl), tutorContextService);
        Authentication auth = new UsernamePasswordAuthenticationToken(1L, null, List.of());

        List<String> frames = controller.streamChat("新问题", null, "history-1", null, null, auth)
                .collectList().block();

        assertEquals(4, frames.size());
        assertEquals("{\"done\":true}", frames.get(3));
        verify(aiService).streamChat(eq("新问题"), isNull(), argThat(history ->
                history.size() == 2
                        && "user".equals(history.get(0).get("role"))
                        && "assistant".equals(history.get(1).get("role"))));
    }

    @Test
    @DisplayName("流式续接：助手回答落库失败不打断已经完成的 SSE")
    void streamChat_assistantSaveFailure_keepsStream() {
        AiChatSession session = new AiChatSession();
        session.setSessionId("save-1");
        session.setUserId(1L);
        when(aiChatSessionService.getBySessionId("save-1")).thenReturn(session);
        when(aiChatSessionService.getMessages("save-1")).thenReturn(List.of());
        when(aiService.streamChat(eq("hi"), isNull(), anyList()))
                .thenReturn(new QaStreamVO(reactor.core.publisher.Flux.just("A"), List.of()));
        org.mockito.Mockito.doThrow(new RuntimeException("db down"))
                .when(aiChatSessionService).appendMessage("save-1", "assistant", "A");

        AIController controller = new AIController(aiService, aiChatSessionService,
                new com.aicourse.shared.security.AIAccessSupport(courseAccessControl), tutorContextService);
        Authentication auth = new UsernamePasswordAuthenticationToken(1L, null, List.of());

        List<String> frames = controller.streamChat("hi", null, "save-1", null, null, auth)
                .collectList().block();

        assertEquals(4, frames.size());
        assertTrue(frames.get(1).contains("A"));
        assertEquals("{\"done\":true}", frames.get(3));
    }

    @Test
    @DisplayName("会话详情：无认证主体时按未登录处理，会话不存在仍返回 404")
    void getSessionDetail_withoutAuth_usesNullUserId() {
        when(aiChatSessionService.getBySessionId("missing")).thenReturn(null);
        AIController controller = new AIController(aiService, aiChatSessionService,
                new com.aicourse.shared.security.AIAccessSupport(courseAccessControl), tutorContextService);
        Callable<com.aicourse.shared.web.ApiResponse<Map<String, Object>>> callable =
                controller.getSessionDetail("missing", null);
        assertThrows(com.aicourse.shared.web.exception.BusinessException.class, callable::call);
    }

    @Test
    @DisplayName("SSE 心跳：按间隔下发控制帧，不携带任何回答内容")
    void heartbeatTicks_emitControlFrames() {
        List<String> frames = AIController.heartbeatTicks(Duration.ofMillis(20))
                .take(2).collectList().block(Duration.ofSeconds(2));

        assertEquals(List.of("{\"heartbeat\":true}", "{\"heartbeat\":true}"), frames);
    }

    @Test
    @DisplayName("用户中途停止：已生成的部分回答也要落库，刷新后不丢")
    void streamChat_cancel_savesPartialAnswer() {
        AiChatSession session = new AiChatSession();
        session.setSessionId("cancel-1");
        session.setUserId(1L);
        when(aiChatSessionService.getBySessionId("cancel-1")).thenReturn(session);
        when(aiChatSessionService.getMessages("cancel-1")).thenReturn(List.of());
        when(aiService.streamChat(eq("hi"), isNull(), anyList()))
                .thenReturn(new QaStreamVO(
                        reactor.core.publisher.Flux.just("A", "B", "C"), List.of()));

        AIController controller = new AIController(aiService, aiChatSessionService,
                new com.aicourse.shared.security.AIAccessSupport(courseAccessControl), tutorContextService);
        Authentication auth = new UsernamePasswordAuthenticationToken(1L, null, List.of());

        // 跳过 sessionId 帧取第一个 token 后取消订阅，模拟浏览器断开
        controller.streamChat("hi", null, "cancel-1", null, null, auth)
                .skip(1).take(1).blockLast();

        verify(aiChatSessionService).appendMessage(eq("cancel-1"), eq("assistant"), eq("A"),
                anyString(), anyString());
    }

    @Test
    @DisplayName("流式失败：以结构化 error 帧收尾，不把异常原文泄露给浏览器")
    void streamChat_upstreamFailure_emitsErrorFrame() {
        AiChatSession session = new AiChatSession();
        session.setSessionId("err-1");
        session.setUserId(1L);
        when(aiChatSessionService.getBySessionId("err-1")).thenReturn(session);
        when(aiChatSessionService.getMessages("err-1")).thenReturn(List.of());
        when(aiService.streamChat(eq("hi"), isNull(), anyList()))
                .thenReturn(new QaStreamVO(
                        reactor.core.publisher.Flux.error(new RuntimeException("secret upstream detail")),
                        List.of()));

        AIController controller = new AIController(aiService, aiChatSessionService,
                new com.aicourse.shared.security.AIAccessSupport(courseAccessControl), tutorContextService);
        Authentication auth = new UsernamePasswordAuthenticationToken(1L, null, List.of());

        List<String> frames = controller.streamChat("hi", null, "err-1", null, null, auth)
                .collectList().block();

        assertEquals(2, frames.size());
        assertEquals("{\"error\":\"回答生成中断，请稍后重试\"}", frames.get(1));
    }

    // ==================== /ai/recommendations/questions ====================

    @Test
    @DisplayName("GET /ai/recommendations/questions - 无 courseId：跳过生成，recommendations 为空数组")
    void questionRecommendations_noCourseId_skipsGeneration() throws Exception {
        MvcResult mvc = mockMvc.perform(get("/ai/recommendations/questions").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").doesNotExist())
                .andExpect(jsonPath("$.data.recommendations").isArray())
                .andExpect(jsonPath("$.data.recommendations").isEmpty());

        verify(aiService, never()).recommendQuestionsJson(any(), anyString(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("GET /ai/recommendations/questions - difficulty 缺省：回落 MEDIUM 生成")
    void questionRecommendations_missingDifficulty_defaultsMedium() throws Exception {
        when(aiService.recommendQuestionsJson(eq(8L), eq("MEDIUM"), eq(3))).thenReturn("{}");
        when(aiService.parseQuestions(eq("{}"), isNull()))
                .thenReturn(List.of(Map.of("content", "Q1")));

        MvcResult mvc = mockMvc.perform(get("/ai/recommendations/questions?courseId=8")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.difficulty").doesNotExist())
                .andExpect(jsonPath("$.data.recommendations[0].content").value("Q1"));

        verify(aiService).parseQuestions(eq("{}"), isNull());
    }

    @Test
    @DisplayName("GET /ai/recommendations/questions - 生成异常：包装为业务 400 且透出原因")
    void questionRecommendations_generationFailure_wrapped400() throws Exception {
        when(aiService.recommendQuestionsJson(any(), anyString(), org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new RuntimeException("LLM连接超时"));

        MvcResult mvc = mockMvc.perform(get("/ai/recommendations/questions?courseId=8&difficulty=EASY")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("题目生成失败: LLM连接超时"));
    }

    @Test
    @DisplayName("GET /ai/recommendations/questions - LLM 不可用：保持 503，不降级为业务 400")
    void questionRecommendations_llmUnavailable_preserves503() throws Exception {
        when(aiService.recommendQuestionsJson(any(), anyString(), org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new LLMUnavailableException(
                        LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE, "上游不可用"));

        MvcResult mvc = mockMvc.perform(get("/ai/recommendations/questions?courseId=8&difficulty=EASY")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503))
                .andExpect(jsonPath("$.message").value("上游不可用"));
    }

    // ==================== /ai/analysis/weak-points ====================

    @Test
    @DisplayName("GET /ai/analysis/weak-points - principal 为 null：跳过统计，weakPoints 空数组")
    void weakPoints_nullPrincipal_skipsStats() throws Exception {
        MvcResult mvc = mockMvc.perform(get("/ai/analysis/weak-points").with(withUser(null, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.courseId").doesNotExist())
                .andExpect(jsonPath("$.data.weakPoints").isEmpty());

        verify(analyticsService, never()).getUserDashboard(any());
        verify(aiService, never()).analyzeWeakPoints(any());
    }

    // ==================== /ai/advice/learning ====================

    @Test
    @DisplayName("GET /ai/advice/learning - principal 为 null：抛 ApiCode.UNAUTHORIZED 业务 401")
    void learningAdvice_nullPrincipal_401() throws Exception {
        MvcResult mvc = mockMvc.perform(get("/ai/advice/learning").with(withUser(null, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("未登录"));

        verify(analyticsService, never()).getUserDashboard(any());
    }

    @Test
    @DisplayName("GET /ai/advice/learning - 统计/生成异常：包装为业务 400 且透出原因")
    void learningAdvice_serviceFailure_wrapped400() throws Exception {
        when(analyticsService.getUserDashboard(any())).thenThrow(new RuntimeException("统计服务不可用"));

        MvcResult mvc = mockMvc.perform(get("/ai/advice/learning?courseId=5").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("生成学习建议失败: 统计服务不可用"));
    }

    @Test
    @DisplayName("GET /ai/advice/learning - LLM 输出不可解析/不可用：503 原样上抛，不落 400")
    void learningAdvice_llmUnavailable_503() throws Exception {
        when(aiService.generateLearningAdvice(any()))
                .thenThrow(new LLMUnavailableException(LLMUnavailableException.Kind.EMPTY_RESPONSE,
                        "AI 返回内容无法解析，请稍后重试"));

        MvcResult mvc = mockMvc.perform(get("/ai/advice/learning?courseId=5").with(withUser(1L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503))
                .andExpect(jsonPath("$.message").value("AI 返回内容无法解析，请稍后重试"));
    }

    // ==================== /ai/learning-path/generate ====================

    @Test
    @DisplayName("POST /ai/learning-path/generate - goal 缺省：回落默认文案「掌握课程核心知识」")
    void generateLearningPath_defaultGoal() throws Exception {
        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"5\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("created"))
                .andExpect(jsonPath("$.data.message").value("学习路径已生成"));

        verify(learningPathService).generatePathPersonalized(
                eq(1L), eq(5L), eq("AI学习路径"), eq("掌握课程核心知识"), isNull());
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate - principal 为 null：400 缺少必要参数")
    void generateLearningPath_nullPrincipal_missingParams400() throws Exception {
        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"5\",\"goal\":\"g\"}").with(withUser(null, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("缺少必要参数：userId或courseId"));

        verify(learningPathService, never()).generatePathPersonalized(
                any(), any(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate - 服务异常：包装为业务 400")
    void generateLearningPath_serviceFailure_wrapped400() throws Exception {
        when(learningPathService.generatePathPersonalized(any(), any(), anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("图数据缺失"));

        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"5\",\"goal\":\"g\"}").with(withUser(1L, "ADMIN")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("学习路径生成失败: 图数据缺失"));
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate - LLM 不可用：503 原样上抛，不落 400")
    void generateLearningPath_llmUnavailable_503() throws Exception {
        when(learningPathService.generatePathPersonalized(any(), any(), anyString(), anyString(), any()))
                .thenThrow(new LLMUnavailableException(LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE,
                        "大模型上游不可达"));

        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"5\",\"goal\":\"g\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503));
    }

    // ==================== /ai/learning-path/generate-personalized ====================

    @Test
    @DisplayName("POST /ai/learning-path/generate-personalized - 数值掌握度：走掌握度驱动路径名，personalized=true")
    void personalized_numericMastery_drivenPath() throws Exception {
        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate-personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"7\",\"goal\":\"补强\",\"masteryData\":{\"数据结构\":30.5,\"算法\":80}}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("created"))
                .andExpect(jsonPath("$.data.personalized").value(true));

        ArgumentCaptor<Map<String, Double>> captor = ArgumentCaptor.captor();
        verify(learningPathService).generatePathPersonalized(
                eq(1L), eq(7L), eq("个性化学习路径（掌握度驱动）"), eq("补强"), captor.capture());
        assertEquals(Map.of("数据结构", 30.5, "算法", 80.0), captor.getValue(), "非数值应被过滤、数值转 Double");
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate-personalized - masteryData 为空 Map：退化标准路径且 goal 缺省")
    void personalized_emptyMastery_fallsBackStandard() throws Exception {
        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate-personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"7\",\"masteryData\":{}}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.personalized").value(false));

        verify(learningPathService).generatePathPersonalized(
                eq(1L), eq(7L), eq("AI学习路径"), eq("针对性补强薄弱点"), isNull());
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate-personalized - masteryData 仅含非数值：mastery 为空 Map，走标准路径")
    void personalized_nonNumericOnly_standardPath() throws Exception {
        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate-personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"7\",\"goal\":\"g\",\"masteryData\":{\"k\":\"abc\"}}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.personalized").value(false));

        verify(learningPathService).generatePathPersonalized(
                eq(1L), eq(7L), eq("AI学习路径"), eq("g"), eq(Map.of()));
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate-personalized - 缺失 masteryData：mastery=null 标准路径")
    void personalized_missingMastery_standardPath() throws Exception {
        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate-personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"7\",\"goal\":\"g\"}").with(withUser(2L, "ADMIN")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.personalized").value(false));

        verify(learningPathService).generatePathPersonalized(
                eq(2L), eq(7L), eq("AI学习路径"), eq("g"), isNull());
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate-personalized - LLM 不可用：503 原样上抛，不落 400")
    void personalized_llmUnavailable_503() throws Exception {
        when(learningPathService.generatePathPersonalized(any(), any(), anyString(), anyString(), any()))
                .thenThrow(new LLMUnavailableException(LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE,
                        "大模型上游不可达"));

        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate-personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"7\",\"goal\":\"g\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503));
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate-personalized - principal 为 null：400 缺少必要参数")
    void personalized_nullPrincipal_missingParams400() throws Exception {
        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate-personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"7\"}").with(withUser(null, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("缺少必要参数：userId或courseId"));
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate-personalized - 服务异常：包装为业务 400")
    void personalized_serviceFailure_wrapped400() throws Exception {
        when(learningPathService.generatePathPersonalized(any(), any(), anyString(), anyString(), any()))
                .thenThrow(new BusinessException(500, "路径引擎不可用"));

        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate-personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"7\",\"goal\":\"g\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("学习路径生成失败: 路径引擎不可用"));
    }

    // ==================== 鉴权面（安全语义正证） ====================

    @Test
    @DisplayName("POST /ai/qa/ask - 未认证 401；GET /ai/qa/sessions - 未认证 401")
    void qaEndpoints_unauthenticated_401() throws Exception {
        mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"x\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/ai/qa/sessions"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /ai/learning-path/generate-personalized - STUDENT 自助生成返回 200")
    void personalized_student_self_service_200() throws Exception {
        when(learningPathService.generatePathPersonalized(any(), any(), anyString(), anyString(), any()))
                .thenReturn(null);
        MvcResult mvc = mockMvc.perform(post("/ai/learning-path/generate-personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":\"7\"}").with(withUser(9L, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(learningPathService).generatePathPersonalized(
                eq(9L), eq(7L), anyString(), anyString(), any());
    }

    // ==================== Authentication 参数为 null（withUser(null, …) 注入的切片可复现） ====================

    @Test
    @DisplayName("POST /ai/qa/ask - Authentication 为 null：userId 以 null 建会话，链路不中断")
    void qaAsk_nullAuth_createsSessionWithNullUser() throws Exception {
        when(aiChatSessionService.createSession(null, null, null)).thenReturn(session("s-anon", 1L));
        when(aiService.ragAsk("anon?", null)).thenReturn(new QaAnswerVO("ok", List.of()));

        MvcResult mvc = mockMvc.perform(post("/ai/qa/ask").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"anon?\"}").with(withUser(null, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value("s-anon"))
                .andExpect(jsonPath("$.data.answer").value("ok"));

        verify(aiChatSessionService).createSession(isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("POST /ai/qa/continue - Authentication 为 null：新建会话并以 null userId 委托 chat")
    void qaContinue_nullAuth_createsSession() throws Exception {
        when(aiChatSessionService.createSession(null, null, null)).thenReturn(session("s-canon", 1L));
        when(aiChatSessionService.getMessages("s-canon")).thenReturn(List.of());
        when(aiService.chat(anyList(), isNull())).thenReturn("done");

        MvcResult mvc = mockMvc.perform(post("/ai/qa/continue").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"继续\"}").with(withUser(null, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value("s-canon"))
                .andExpect(jsonPath("$.data.answer").value("done"));

        verify(aiService).chat(anyList(), isNull());
    }

    @Test
    @DisplayName("GET /ai/recommendations/learning - Authentication 为 null：以 null 委托推荐服务")
    void learningRecommendations_nullAuth_delegatesNull() throws Exception {
        when(learningRecommendationService.recommendLearning(isNull()))
                .thenReturn(Map.of("recommendation", "兜底推荐"));

        MvcResult mvc = mockMvc.perform(get("/ai/recommendations/learning").with(withUser(null, "STUDENT")))
                .andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(mvc))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendation").value("兜底推荐"));

        verify(learningRecommendationService).recommendLearning(isNull());
    }
}
