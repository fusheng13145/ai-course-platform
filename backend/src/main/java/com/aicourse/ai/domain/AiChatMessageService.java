package com.aicourse.ai.domain;

import com.aicourse.ai.model.AiChatMessage;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;


/**
 * AI聊天消息接口：相关业务逻辑入口，提供增删改查与编排能力。
 */
public interface AiChatMessageService extends IService<AiChatMessage> {

    /**
     * 保存一条对话消息（无追溯字段，兼容旧调用方）。
     *
     * @param sessionId 业务会话ID
     * @param role     角色 user / assistant
     * @param content  消息内容
     */
    default void saveMessage(String sessionId, String role, String content) {
        saveMessage(sessionId, role, content, null, null, null);
    }

    /**
     * 保存一条对话消息并携带追溯字段。
     *
     * @param sessionId  业务会话ID
     * @param role       角色 user / assistant
     * @param content    消息内容
     * @param traceId    对应 AI 交互追溯ID；用户消息可空
     * @param sourcesJson 助手消息的 RAG 来源快照 JSON；无来源可空
     */
    default void saveMessage(String sessionId, String role, String content, String traceId, String sourcesJson) {
        saveMessage(sessionId, role, content, traceId, sourcesJson, null);
    }

    /**
     * 保存一条对话消息并携带追溯字段与语料版本。
     *
     * @param sessionId     业务会话ID
     * @param role          角色 user / assistant
     * @param content       消息内容
     * @param traceId       对应 AI 交互追溯ID；用户消息可空
     * @param sourcesJson   助手消息的 RAG 来源快照 JSON；无来源可空
     * @param corpusVersion 回答时的课程语料版本；无课程可空
     */
    void saveMessage(String sessionId, String role, String content, String traceId,
                     String sourcesJson, String corpusVersion);

    /**
     * 查询会话下的消息（按创建时间正序）
     *
     * @param sessionId 业务会话ID
     * @return 消息列表
     */
    List<AiChatMessage> listBySessionId(String sessionId);
}
