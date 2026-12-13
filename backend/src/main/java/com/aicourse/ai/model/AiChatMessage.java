package com.aicourse.ai.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 对话消息实体
 * 表名：ai_chat_messages
 */
@TableName("ai_chat_messages")
@Data
public class AiChatMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("session_id")
    private String sessionId;

    /** 角色：user / assistant */
    private String role;

    private String content;

    /** 对应 AI 交互追溯ID；用户消息为空 */
    @TableField("trace_id")
    private String traceId;

    /** 助手消息的 RAG 来源快照（JSON 数组）；无来源为空 */
    @TableField("sources_json")
    private String sourcesJson;

    /** 回答时的课程语料版本（知识库构建指纹）；未绑定课程/历史数据为空 */
    @TableField("corpus_version")
    private String corpusVersion;

    private Integer deleted;

    /** 自动填充创建时间 */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

}
