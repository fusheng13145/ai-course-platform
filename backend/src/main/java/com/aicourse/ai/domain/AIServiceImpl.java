package com.aicourse.ai.domain;

import com.aicourse.ai.infrastructure.llm.LLMProvider;
import com.aicourse.ai.domain.AIService;
import com.aicourse.ai.domain.RAGService;
import com.aicourse.ai.domain.AiCoreComponent;
import com.aicourse.ai.domain.AiDialogueComponent;
import com.aicourse.ai.domain.AiRagComponent;
import com.aicourse.ai.domain.AiStructuredComponent;
import com.aicourse.ai.model.QaAnswerVO;
import com.aicourse.ai.model.QaStreamVO;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * AI 服务门面：对话/流式/结构化输出/RAG 问答职责委托给 service.component 包下协作者组件。
 * <p>拆分自原 658 行单类（2026-08-29）。通过可插拔的 {@link LLMProvider} 对接各类大模型
 * （DeepSeek/OpenAI/Qwen），供应商由配置 {@code ai.provider} 决定，与业务解耦。</p>
 */
@Service
public class AIServiceImpl implements AIService {

    private final AiDialogueComponent dialogueComponent;
    private final AiRagComponent ragComponent;
    private final AiStructuredComponent structuredComponent;
    private final AiCoreComponent coreComponent;
    private final AiInvocationGuard invocationGuard;

    @Autowired
    public AIServiceImpl(AiDialogueComponent dialogueComponent,
                         AiRagComponent ragComponent,
                         AiStructuredComponent structuredComponent,
                         AiCoreComponent coreComponent,
                         AiInvocationGuard invocationGuard) {
        this.dialogueComponent = dialogueComponent;
        this.ragComponent = ragComponent;
        this.structuredComponent = structuredComponent;
        this.coreComponent = coreComponent;
        this.invocationGuard = invocationGuard;
    }

    // ===================== 对话/生成 =====================

    @Override
    public String chat(String message, String context, Long userId) {
        invocationGuard.assertQuestionAllowed(message);
        return dialogueComponent.chat(message, context, userId);
    }

    @Override
    public String chat(List<Map<String, String>> messages, Long userId) {
        // 多轮续聊的“本轮提问”是最后一条 user 消息；历史不重复拦截（历史已在首次提问时过闸）。
        invocationGuard.assertQuestionAllowed(lastUserMessage(messages));
        return dialogueComponent.chat(messages, userId);
    }

    @Override
    public String generateQuestion(Long courseId, String type, String difficulty, int count) {
        invocationGuard.assertServiceAvailable();
        return dialogueComponent.generateQuestion(courseId, type, difficulty, count);
    }

    @Override
    public String generateContent(String type, String params) {
        invocationGuard.assertServiceAvailable();
        return dialogueComponent.generateContent(type, params);
    }

    @Override
    public String generateSummary(String content) {
        invocationGuard.assertServiceAvailable();
        return dialogueComponent.generateSummary(content);
    }

    @Override
    public String checkPlagiarism(String text1, String text2) {
        invocationGuard.assertServiceAvailable();
        return dialogueComponent.checkPlagiarism(text1, text2);
    }

    @Override
    public QaStreamVO streamChat(String question, Long courseId) {
        invocationGuard.assertQuestionAllowed(question);
        return dialogueComponent.streamChat(question, courseId);
    }

    @Override
    public QaStreamVO streamChat(String question, Long courseId, java.util.List<java.util.Map<String, String>> history) {
        invocationGuard.assertQuestionAllowed(question);
        return dialogueComponent.streamChat(question, courseId, history);
    }

    @Override
    public QaStreamVO streamChat(String question, Long courseId,
                                 java.util.List<java.util.Map<String, String>> history,
                                 com.aicourse.ai.domain.AiAssistantRuntime assistant) {
        invocationGuard.assertQuestionAllowed(question);
        return dialogueComponent.streamChat(question, courseId, history, assistant);
    }

    // ===================== RAG 问答 =====================

    @Override
    public QaAnswerVO ragAsk(String question, Long courseId) {
        invocationGuard.assertQuestionAllowed(question);
        return ragComponent.ragAsk(question, courseId);
    }

    /** 取最后一条 user 消息作为本轮提问；没有则返回 null（不拦截）。 */
    private static String lastUserMessage(List<Map<String, String>> messages) {
        if (messages == null) {
            return null;
        }
        for (int i = messages.size() - 1; i >= 0; i--) {
            Map<String, String> row = messages.get(i);
            if (row != null && "user".equals(row.get("role"))) {
                return row.get("content");
            }
        }
        return null;
    }

    // ===================== 结构化输出/解析 =====================

    @Override
    public String analyzeWeakPointsJson(String statsJson) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.analyzeWeakPointsJson(statsJson);
    }

    @Override
    public List<Map<String, String>> parseWeakPoints(String jsonText) {
        return structuredComponent.parseWeakPoints(jsonText);
    }

    @Override
    public String recommendQuestionsJson(Long courseId, String difficulty, int count) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.recommendQuestionsJson(courseId, difficulty, count);
    }

    @Override
    public String recommendLearningJson(String courseList) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.recommendLearningJson(courseList);
    }

    @Override
    public String recommendLearningWithContext(Map<String, Object> context) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.recommendLearningWithContext(context);
    }

    @Override
    public String extractKnowledgeGraphJson(String content) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.extractKnowledgeGraphJson(content);
    }

    @Override
    public String generateLearningAdviceJson(String statsJson, String weakPointsJson) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.generateLearningAdviceJson(statsJson, weakPointsJson);
    }

    @Override
    public String analyzeAnomaliesJson(String logsJson) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.analyzeAnomaliesJson(logsJson);
    }

    @Override
    public List<Map<String, Object>> parseQuestions(String jsonText, String diff) {
        return structuredComponent.parseQuestions(jsonText, diff);
    }

    @Override
    public List<Map<String, String>> analyzeWeakPoints(Map<String, Object> userStats) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.analyzeWeakPoints(userStats);
    }

    @Override
    public Map<String, Object> generateLearningAdvice(Map<String, Object> userStats) {
        invocationGuard.assertServiceAvailable();
        return structuredComponent.generateLearningAdvice(userStats);
    }

    // ===================== 供应商状态 =====================

    @Override
    public boolean isProviderConfigured() {
        return coreComponent.isProviderConfigured();
    }

    /**
     * 当供应商未配置 Key 时返回的统一提示（非接口方法，供既有调用方/测试使用）
     */
    public String noProviderMessage() {
        return coreComponent.noProviderMessage();
    }
}
