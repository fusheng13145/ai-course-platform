package com.aicourse.ai.api;

import com.aicourse.ai.domain.AiDialogueComponent;
import com.aicourse.application.ai.AiTutorContextService;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.persistence.JsonUtils;
import com.aicourse.assessment.api.dto.EssayDTO;
import com.aicourse.ai.api.dto.QaAskDTO;
import com.aicourse.ai.api.dto.QaContinueDTO;
import com.aicourse.ai.model.AiChatMessage;
import com.aicourse.ai.model.AiChatSession;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AIAccessSupport;
import com.aicourse.ai.domain.AIService;
import com.aicourse.ai.domain.AiAssistantService;
import com.aicourse.ai.domain.AiChatSessionService;
import com.aicourse.ai.model.AiCallContext;
import com.aicourse.ai.model.QaAnswerVO;
import com.aicourse.ai.model.QaSourceVO;
import com.aicourse.ai.model.QaStreamVO;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * AI 问答与作文批改接口（2026-11-18 从 597 行 AIController 拆分）。
 *
 * <p>保留 RAG 问答、全局问答、继续对话、会话历史、SSE 流式问答与作文批改/润色；
 * 推荐与学情见 {@link AIInsightController}，学习路径见 {@link AILearningPathController}。
 * 基础路径仍为 /api/ai。</p>
 */
@RestController
@RequestMapping("/ai")
@Tag(name = "AI 助手-问答与作文")
@PreAuthorize("isAuthenticated()")
public class AIController {

    private static final Logger log = LoggerFactory.getLogger(AIController.class);

    /** 流式回答超过该间隔没有新 token 时补一个心跳，避免代理/浏览器把长思考判成断连。 */
    private static final Duration SSE_HEARTBEAT_INTERVAL = Duration.ofSeconds(15);

    private final AIService aiService;
    private final AiChatSessionService aiChatSessionService;
    private final AIAccessSupport aiAccessSupport;
    private final AiTutorContextService tutorContextService;
    private final AiAssistantService aiAssistantService;

    @Autowired
    public AIController(AIService aiService,
                        AiChatSessionService aiChatSessionService,
                        AIAccessSupport aiAccessSupport,
                        AiTutorContextService tutorContextService,
                        AiAssistantService aiAssistantService) {
        this.aiService = aiService;
        this.aiChatSessionService = aiChatSessionService;
        this.aiAccessSupport = aiAccessSupport;
        this.tutorContextService = tutorContextService;
        this.aiAssistantService = aiAssistantService;
    }

    /** 兼容既有单测构造：未注入助手服务时不改变原流式调用路径。 */
    public AIController(AIService aiService,
                        AiChatSessionService aiChatSessionService,
                        AIAccessSupport aiAccessSupport,
                        AiTutorContextService tutorContextService) {
        this(aiService, aiChatSessionService, aiAccessSupport, tutorContextService, null);
    }

    // ==================== 智能问答（3个接口） ====================

    /**
     * 智能答疑 - RAG增强专业问题解答。
     * POST /api/ai/qa/ask
     */
    @PostMapping("/qa/ask")
    public Callable<ApiResponse<Map<String, Object>>> qaAsk(@Valid @RequestBody QaAskDTO body,
                                                            Authentication auth) {
        return qaAskInternal(body, auth, false);
    }

    /**
     * 全局 AI 助手：跨课程通用问答，不读取任何课程知识库/课程私有资料。
     * 与 {@link #qaAsk} 显式分离，避免“课程内问答”和“全局助手”共用同一入口后，
     * 调用方误以为不传 courseId 仍会命中课程 RAG。全局会话以 courseId=null 落库。
     */
    @PostMapping("/qa/global/ask")
    public Callable<ApiResponse<Map<String, Object>>> qaAskGlobal(@Valid @RequestBody QaAskDTO body,
                                                                  Authentication auth) {
        return qaAskInternal(body, auth, true);
    }

    private Callable<ApiResponse<Map<String, Object>>> qaAskInternal(QaAskDTO body,
                                                                    Authentication auth,
                                                                    boolean globalOnly) {
        // 在 Tomcat 线程提取所需参数，避免异步线程读取 SecurityContext
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        final String question = body.getQuestion();
        final Long cid = aiAccessSupport.parseCourseId(body.getCourseId());
        final String providedSid = body.getSessionId();
        final Long chapterId = body.getChapterId();
        final Long knowledgePointId = body.getKnowledgePointId();
        return () -> {
            if (globalOnly && (chapterId != null || knowledgePointId != null)) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "全局 AI 助手不能携带课程上下文");
            }
            // 章节/知识点上下文由后端统一解析课程归属，避免前端传错 courseId 后越权读取他课
            final AiTutorContextService.ResolvedContext context = globalOnly
                    ? null
                    : tutorContextService.resolve(cid, chapterId, knowledgePointId, auth);
            final Long effectiveCid = context != null ? context.courseId() : cid;
            if (globalOnly && effectiveCid != null) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "全局 AI 助手不能指定课程");
            }
            if (!globalOnly && effectiveCid != null && userId != null) {
                aiAccessSupport.assertCourseReadable(effectiveCid, auth);
            }
            AiChatSession session = (providedSid != null) ? aiChatSessionService.getBySessionId(providedSid) : null;
            assertSessionOwned(session, userId);
            if (session != null) {
                // 全局助手、课程问答、课程继续对话三种上下文不得互相串用：
                // 课程会话可能已包含课程私有资料，不能在全局入口继续读取；课程入口也不得切换课程。
                if (globalOnly && session.getCourseId() != null) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "全局 AI 助手不能继续课程会话");
                }
                if (effectiveCid == null && session.getCourseId() != null) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "课程会话必须携带课程ID");
                }
                if (effectiveCid != null && session.getCourseId() != null
                        && !effectiveCid.equals(session.getCourseId())) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "会话所属课程与本次请求不一致");
                }
            }
            if (session == null) {
                session = aiChatSessionService.createSession(userId, null, effectiveCid);
            }
            final String sessionId = session.getSessionId();
            final String scene = effectiveCid == null ? "QA_GLOBAL" : "QA_ASK";
            // 上下文只增强本轮提示词，落库仍保存用户原问题，避免历史记录里出现拼接前缀
            final String enrichedQuestion = context == null
                    ? question : context.promptText() + "\n\n用户问题：" + question;
            return AiCallContext.run(userId, effectiveCid, scene, () -> {
                // 纯文本契约：用户输入与 AI 回答均按原文落库、原文下发，不做 HTML 转义
                aiChatSessionService.appendMessage(sessionId, "user", question);
                QaAnswerVO qa = aiService.ragAsk(enrichedQuestion, effectiveCid);
                String answer = qa != null && qa.getAnswer() != null ? qa.getAnswer() : "";
                String sourcesJson = qa != null && qa.getSources() != null
                        ? JsonUtils.toJson(qa.getSources()) : null;
                // SC-04：助手消息带上本次交互的 traceId 与来源快照，答案可反查到调用日志/来源。
                aiChatSessionService.appendMessage(sessionId, "assistant", answer,
                        AiCallContext.currentTraceId(), sourcesJson);
                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("answer", answer);
                resp.put("sessionId", sessionId);
                resp.put("sources", qa != null && qa.getSources() != null ? qa.getSources() : List.of());
                // mode：ENGINE=真实引擎召回 + 本端大模型生成，LOCAL=引擎不可用时的接地降级。
                resp.put("mode", qa != null ? qa.getMode() : null);
                // 上下文回传：前端据此渲染「围绕哪一章/哪个知识点」以及资料/作业/图谱跳转
                resp.put("context", context == null ? null : context.payload());
                return ApiResponse.success(resp);
            });
        };
    }

    /**
     * 继续对话 - 多轮上下文连续对话。
     * POST /api/ai/qa/continue
     */
    @PostMapping("/qa/continue")
    public Callable<ApiResponse<Map<String, Object>>> qaContinue(@Valid @RequestBody QaContinueDTO body,
                                                                Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        final String message = body.getMessage();
        final String providedSid = body.getSessionId();
        return () -> {
            AiChatSession session = (providedSid != null) ? aiChatSessionService.getBySessionId(providedSid) : null;
            assertSessionOwned(session, userId);
            if (session == null) {
                session = aiChatSessionService.createSession(userId, null, null);
            }
            final String sessionId = session.getSessionId();
            final Long sessionCourseId = session.getCourseId();
            // 会话归属只解决“不能读别人的会话”；课程权限是另一层：课程权限被收回后，
            // 已存在的课程会话不能继续成为绕过 ACL 的通道。全局会话（courseId=null）不受影响。
            if (sessionCourseId != null) {
                aiAccessSupport.assertCourseReadable(sessionCourseId, auth);
            }
            return AiCallContext.run(userId, sessionCourseId, "QA_CONTINUE", () -> {
                // 纯文本契约：历史消息、用户输入与 AI 回答均按原文传递，不做 HTML 转义
                List<Map<String, String>> history = new ArrayList<>();
                for (AiChatMessage m : aiChatSessionService.getMessages(sessionId)) {
                    history.add(Map.of("role", m.getRole(), "content", m.getContent() != null ? m.getContent() : ""));
                }
                history.add(Map.of("role", "user", "content", message));
                aiChatSessionService.appendMessage(sessionId, "user", message);
                String answer = aiService.chat(history, userId);
                aiChatSessionService.appendMessage(sessionId, "assistant",
                        answer != null ? answer : "", AiCallContext.currentTraceId(), null);
                Map<String, Object> resp = new LinkedHashMap<>();
                resp.put("answer", answer != null ? answer : "");
                resp.put("sessionId", sessionId);
                return ApiResponse.success(resp);
            });
        };
    }

    /**
     * 获取会话历史（基于真实持久化的 AI 会话表）。
     * GET /api/ai/qa/sessions
     */
    @GetMapping("/qa/sessions")
    public Callable<ApiResponse<List<Map<String, Object>>>> getSessions(Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        return () -> {
            List<Map<String, Object>> sessions = new ArrayList<>();
            if (userId != null) {
                for (AiChatSession s : aiChatSessionService.listSessions(userId)) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("sessionId", s.getSessionId());
                    m.put("title", s.getTitle() != null ? s.getTitle() : "");
                    // 会话归属课程：前端据此只展示当前课程历史，避免把全局/他课会话混进来
                    m.put("courseId", s.getCourseId());
                    m.put("messageCount", s.getMessageCount());
                    m.put("createdAt", s.getCreatedAt() != null ? s.getCreatedAt().toString() : null);
                    m.put("updatedAt", s.getUpdatedAt() != null ? s.getUpdatedAt().toString() : null);
                    List<AiChatMessage> msgs = aiChatSessionService.getMessages(s.getSessionId());
                    String last = msgs.isEmpty() ? "" : msgs.get(msgs.size() - 1).getContent();
                    String safeLast = last != null ? last : "";
                    m.put("lastMessage", safeLast.length() > 100 ? safeLast.substring(0, 100) + "…" : safeLast);
                    sessions.add(m);
                }
            }
            return ApiResponse.success(sessions);
        };
    }

    /**
     * 单个会话详情：返回持久化的消息正文，供前端恢复历史对话。
     * GET /api/ai/qa/sessions/{sessionId}
     *
     * <p>会话 ID 不可枚举，但仍必须校验归属人与课程 ACL：一条被转发的链接不能变成越权读。</p>
     */
    @GetMapping("/qa/sessions/{sessionId}")
    public Callable<ApiResponse<Map<String, Object>>> getSessionDetail(@PathVariable String sessionId,
                                                                      Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        return () -> {
            AiChatSession session = aiChatSessionService.getBySessionId(sessionId);
            if (session == null) {
                throw new BusinessException(ApiCode.NOT_FOUND, "会话不存在或已删除");
            }
            assertSessionOwned(session, userId);
            if (session.getCourseId() != null) {
                aiAccessSupport.assertCourseReadable(session.getCourseId(), auth);
            }

            List<Map<String, Object>> messages = new ArrayList<>();
            for (AiChatMessage message : aiChatSessionService.getMessages(sessionId)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("role", message.getRole());
                item.put("content", message.getContent() != null ? message.getContent() : "");
                item.put("createdAt", message.getCreatedAt() != null ? message.getCreatedAt().toString() : null);
                messages.add(item);
            }

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("sessionId", session.getSessionId());
            detail.put("title", session.getTitle() != null ? session.getTitle() : "");
            detail.put("courseId", session.getCourseId());
            detail.put("updatedAt", session.getUpdatedAt() != null ? session.getUpdatedAt().toString() : null);
            detail.put("messages", messages);
            return ApiResponse.success(detail);
        };
    }

    /**
     * 重命名会话：只允许改自己的会话标题，不触碰消息正文。
     * PUT /api/ai/qa/sessions/{sessionId}
     */
    @PutMapping("/qa/sessions/{sessionId}")
    public Callable<ApiResponse<Map<String, Object>>> renameSession(@PathVariable String sessionId,
                                                                    @RequestBody Map<String, String> body,
                                                                    Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        return () -> {
            AiChatSession session = aiChatSessionService.getBySessionId(sessionId);
            if (session == null) {
                throw new BusinessException(ApiCode.NOT_FOUND, "会话不存在或已删除");
            }
            assertSessionOwned(session, userId);

            String title = body != null ? body.get("title") : null;
            title = title != null ? title.trim() : null;
            if (title == null || title.isEmpty()) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "会话标题不能为空");
            }
            if (title.length() > 60) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "会话标题不能超过 60 个字符");
            }
            session.setTitle(title);
            aiChatSessionService.updateById(session);

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("sessionId", sessionId);
            resp.put("title", title);
            return ApiResponse.success(resp);
        };
    }

    /**
     * 删除会话：逻辑删除，历史列表中不再出现；消息正文不物理删除。
     * DELETE /api/ai/qa/sessions/{sessionId}
     */
    @DeleteMapping("/qa/sessions/{sessionId}")
    public Callable<ApiResponse<Map<String, Object>>> deleteSession(@PathVariable String sessionId,
                                                                    Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        return () -> {
            AiChatSession session = aiChatSessionService.getBySessionId(sessionId);
            if (session == null) {
                throw new BusinessException(ApiCode.NOT_FOUND, "会话不存在或已删除");
            }
            assertSessionOwned(session, userId);
            aiChatSessionService.deleteSession(sessionId);

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("sessionId", sessionId);
            resp.put("deleted", true);
            return ApiResponse.success(resp);
        };
    }

    /**
     * 流式智能问答 - SSE 逐 token 推送（含课程资料溯源）。
     * GET /api/ai/qa/stream
     */
    /**
     * 兼容既有单测的 6 参调用：不指定助手时等价于使用默认助手。
     * 正式 HTTP 入口仍是下面带 {@code assistantId} 的 7 参方法。
     */
    public Flux<String> streamChat(String question,
                                   Long courseId,
                                   String sessionId,
                                   Long chapterId,
                                   Long knowledgePointId,
                                   Authentication auth) {
        return streamChat(question, courseId, sessionId, chapterId, knowledgePointId, null, auth);
    }

    @GetMapping(value = "/qa/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> streamChat(@RequestParam @NotBlank(message = "提问内容不能为空") String question,
                                   @RequestParam(required = false) Long courseId,
                                   @RequestParam(required = false) String sessionId,
                                   @RequestParam(required = false) Long chapterId,
                                   @RequestParam(required = false) Long knowledgePointId,
                                   @RequestParam(required = false) Long assistantId,
                                   Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        // 助手配置在请求线程内解析：默认助手或本人个人助手，越权/停用直接 403/400。
        final var assistant = aiAssistantService == null
                ? null : aiAssistantService.resolveForUse(assistantId, auth);
        // 章节/知识点上下文用于增强本轮检索与提示词；课程归属以解析结果为准
        final AiTutorContextService.ResolvedContext context =
                tutorContextService.resolve(courseId, chapterId, knowledgePointId, auth);
        final Long resolvedCourseId = context != null ? context.courseId() : courseId;
        // courseId 可选：null 表示全局助手流式通道（不读课程资料）；非空必须先过课程 ACL，
        // 否则任何登录用户都能借流式端点读取他课知识库。
        if (resolvedCourseId != null) {
            aiAccessSupport.assertCourseReadable(resolvedCourseId, auth);
        }

        AiChatSession session;
        if (sessionId != null && !sessionId.isBlank()) {
            session = aiChatSessionService.getBySessionId(sessionId);
            if (session == null) {
                throw new BusinessException(ApiCode.NOT_FOUND, "会话不存在或已删除");
            }
            assertSessionOwned(session, userId);
            Long sessionCourseId = session.getCourseId();
            if (sessionCourseId == null && resolvedCourseId != null) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "该会话不属于课程，不能带课程ID继续");
            }
            if (sessionCourseId != null
                    && (resolvedCourseId == null || !sessionCourseId.equals(resolvedCourseId))) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "会话所属课程与本次请求不一致");
            }
            // 已存在的课程会话在权限被收回后也不能继续成为绕过 ACL 的通道
            if (sessionCourseId != null) {
                aiAccessSupport.assertCourseReadable(sessionCourseId, auth);
            }
        } else {
            session = aiChatSessionService.createSession(userId, null, resolvedCourseId);
        }

        final String sid = session.getSessionId();
        final Long effectiveCourseId = session.getCourseId();
        // 上下文只增强提示词与检索，用户提问仍按原问题落库
        final String enrichedQuestion = context == null
                ? question : context.promptText() + "\n\n用户问题：" + question;

        // 历史只取助手配置的窗口（默认 20 条），防止长会话把提示词撑爆；本轮问题在读取后单独追加
        List<Map<String, String>> history = new ArrayList<>();
        List<AiChatMessage> stored = aiChatSessionService.getMessages(sid);
        int historyLimit = assistant == null || assistant.historyLimit() == null
                ? 20 : assistant.historyLimit();
        int start = Math.max(0, stored.size() - Math.max(0, historyLimit));
        for (int i = start; i < stored.size(); i++) {
            AiChatMessage message = stored.get(i);
            if (message == null || message.getContent() == null || message.getContent().isBlank()) {
                continue;
            }
            String role = message.getRole();
            if (!"user".equals(role) && !"assistant".equals(role)) {
                continue;
            }
            history.add(Map.of("role", role, "content", message.getContent()));
        }

        // 用户提问在开流前落库：即使模型随后失败，历史里也能看到用户问过什么
        aiChatSessionService.appendMessage(sid, "user", question);

        // 作用域仅覆盖 Tomcat 线程内的服务编排：AiDialogueComponent 在其中捕获归属快照供流式落库。
        // traceId 在作用域内取出后随闭包带到 doFinally，保证流式助手消息也能反查调用日志。
        final String[] traceRef = new String[1];
        QaStreamVO stream = AiCallContext.run(userId, effectiveCourseId, "QA_STREAM",
                () -> {
                    traceRef[0] = AiCallContext.currentTraceId();
                    return assistant == null
                            ? aiService.streamChat(enrichedQuestion, effectiveCourseId, history)
                            : aiService.streamChat(enrichedQuestion, effectiveCourseId, history, assistant);
                });
        final String traceId = traceRef[0];

        // 出处与 /qa/ask 同口径：原文下发，不做 HTML 转义
        List<QaSourceVO> sources = stream.getSources() != null ? stream.getSources() : List.of();
        final String sourcesJson = JsonUtils.toJson(sources);
        StringBuilder answer = new StringBuilder();
        Flux<String> tokenFrames = stream.getTokens()
                .doOnNext(answer::append)
                // 正常完成、上游报错、用户中途停止都要把已生成部分落库；
                // 否则刷新后只剩提问、没有回答，和用户刚才看到的内容不一致。
                .doFinally(signal -> {
                    if (answer.toString().isBlank()) {
                        return;
                    }
                    try {
                        aiChatSessionService.appendMessage(sid, "assistant", answer.toString(),
                                traceId, sourcesJson);
                    } catch (Exception e) {
                        // 落库失败不能反过来打断已经成功的 SSE：用户已看到回答，日志留证即可
                        log.error("流式回答落库失败 sessionId={}", sid, e);
                    }
                })
                .map(this::tokenFrame);

        // 首帧告知前端会话ID（新会话据此在侧栏落记录），上下文帧紧随其后，再是增量与出处；
        // 末帧显式 done，前端据此区分“正常结束”和“连接被中断”。
        Flux<String> contextFlux = context == null
                ? Flux.empty()
                : Flux.just(contextFrame(context));
        Flux<String> tail = Flux.concat(tokenFrames,
                Flux.just(sourcesFrame(sources)), Flux.just(doneFrame()));
        Flux<String> heartbeat = heartbeatTicks(SSE_HEARTBEAT_INTERVAL);
        // merge 后按 done 帧收口：token 结束就取消心跳，不让空转的 interval 拖住连接
        Flux<String> streamed = Flux.merge(tail, heartbeat)
                .takeUntil(frame -> doneFrame().equals(frame));
        Flux<String> body = Flux.concat(Flux.just(sessionFrame(sid)), contextFlux, streamed);
        return body.onErrorResume(error -> {
            log.warn("AI 流式回答中断 sessionId={}: {}", sid, error.getClass().getSimpleName());
            return Flux.just(errorFrame());
        });
    }

    /**
     * 会话归属断言（B-05 对象级 ACL）。
     * sessionId 不可枚举不等于不需要校验：一次抓包、一条被转发的链接即失控。
     */
    private void assertSessionOwned(AiChatSession session, Long userId) {
        if (session == null) {
            return;
        }
        if (userId == null || !userId.equals(session.getUserId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权访问他人的 AI 会话");
        }
    }

    /** 增量帧：{"token":"..."}；序列化失败（理论不可达）时降级为空增量，不打断整条流。 */
    private String tokenFrame(String token) {
        try {
            return JsonUtils.toJson(Map.of("token", token != null ? token : ""));
        } catch (Exception e) {
            log.debug("SSE 增量帧序列化失败，降级为空增量: {}", e.getMessage());
            return "{\"token\":\"\"}";
        }
    }

    /** 会话帧：首帧把服务端会话ID交给前端，便于新会话立即出现在历史侧栏。 */
    private String sessionFrame(String sessionId) {
        try {
            return JsonUtils.toJson(Map.of("sessionId", sessionId != null ? sessionId : ""));
        } catch (Exception e) {
            log.debug("SSE 会话帧序列化失败，降级为空会话ID: {}", e.getMessage());
            return "{\"sessionId\":\"\"}";
        }
    }

    /** 出处末帧：{"sources":[...]}；无出处时为空数组，前端据此不渲染溯源区块。 */
    private String sourcesFrame(List<QaSourceVO> sources) {
        try {
            return JsonUtils.toJson(Map.of("sources", sources == null ? List.of() : sources));
        } catch (Exception e) {
            log.debug("SSE 出处帧序列化失败，降级为空出处: {}", e.getMessage());
            return "{\"sources\":[]}";
        }
    }

    /** 心跳节拍独立出来，便于用短间隔锁定控制帧契约，不必真等 15 秒。 */
    static Flux<String> heartbeatTicks(Duration interval) {
        return Flux.interval(interval).map(tick -> "{\"heartbeat\":true}");
    }

    /** 完成帧：{"done":true}；正常流末尾显式下发，前端不靠 TCP 关闭判断完成。 */
    private String doneFrame() {
        return "{\"done\":true}";
    }

    /** 错误帧：{"error":"..."}；不把上游异常细节与凭据泄露给浏览器。 */
    private String errorFrame() {
        return "{\"error\":\"回答生成中断，请稍后重试\"}";
    }

    /** 上下文帧：{"context":{...}}；前端据此显示本轮问答围绕的章节/知识点与学习内容。 */
    private String contextFrame(AiTutorContextService.ResolvedContext context) {
        try {
            return JsonUtils.toJson(Map.of("context", context.payload()));
        } catch (Exception e) {
            log.debug("SSE 上下文帧序列化失败，跳过上下文展示: {}", e.getMessage());
            return "{\"context\":{}}";
        }
    }

    // ==================== 作文批改（2个接口） ====================

    /** 作文批改 - AI自动批改作文。POST /api/ai/essay/correct */
    @PostMapping("/essay/correct")
    public Callable<ApiResponse<Map<String, String>>> essayCorrect(@Valid @RequestBody EssayDTO body,
                                                                   Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        final String content = body.getContent();
        return () -> AiCallContext.run(userId, null, "ESSAY_CORRECT", () -> {
            String result = aiService.generateContent("correct", content);
            return ApiResponse.success(Map.of("result", result));
        });
    }

    /** 作文润色 - AI优化作文表达。POST /api/ai/essay/polish */
    @PostMapping("/essay/polish")
    public Callable<ApiResponse<Map<String, String>>> essayPolish(@Valid @RequestBody EssayDTO body,
                                                                  Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        final String content = body.getContent();
        return () -> AiCallContext.run(userId, null, "ESSAY_POLISH", () -> {
            String result = aiService.generateContent("polish", content);
            return ApiResponse.success(Map.of("result", result));
        });
    }
}
