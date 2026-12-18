package com.aicourse.ai.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 调用日志实体
 * 表名：ai_call_logs
 *
 * <p>跨课程 AI 统计的<b>唯一数据源</b>：每次实际发起的大模型调用落一行，
 * 记录调用者、归属课程、业务场景、供应商、token 估算、耗时与成败。</p>
 *
 * <p>⚠️ 该表自 2026-10-13 埋点上线才开始有数据——此前的调用没有留痕，**无法回填**。
 * 任何基于本表的"历史趋势"都必须标注起算日，否则即为伪造。</p>
 */
@TableName("ai_call_logs")
@Data
public class AiCallLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 调用者用户ID；未认证为空 */
    @TableField("user_id")
    private Long userId;

    /** 关联课程ID；NULL 表示未绑定课程（通识问答/作文批改等） */
    @TableField("course_id")
    private Long courseId;

    /** 业务场景，见 {@code V8__ai_call_logging.sql} 列注释 */
    private String scene;

    /** 一次 AI 交互的追溯ID；同一次问答的多次模型调用共用 */
    @TableField("trace_id")
    private String traceId;

    /** LLM 供应商（deepseek/openai/qwen）；未配置时为 null */
    private String provider;

    /** 实际使用的模型名（同一供应商可切换模型）；无法确定时为 null */
    private String model;

    /** 是否触发主供应商→本机 Ollama 回落（0/1） */
    @TableField("fallback_used")
    private Integer fallbackUsed;

    /** 回落原因（失败类别 + 上游摘要，截断 255 字符） */
    @TableField("fallback_reason")
    private String fallbackReason;

    /** 检索模式：ENGINE / LOCAL / NONE；非检索场景为空（X-06-3） */
    @TableField("retrieval_mode")
    private String retrievalMode;

    /** 本次检索命中的来源数（含文档片段与图谱知识点）；非检索场景为空 */
    @TableField("source_count")
    private Integer sourceCount;

    /** 来源 ID 列表 JSON（最多 20 个，截断 1024 字符） */
    @TableField("source_ids_json")
    private String sourceIdsJson;

    /** 提示词登记键（X-06-1） */
    @TableField("prompt_key")
    private String promptKey;

    /** 提示词语义版本（如 1.0.0） */
    @TableField("prompt_version")
    private String promptVersion;

    /** 输入 token 估算 */
    @TableField("prompt_tokens")
    private Integer promptTokens;

    /** 输出 token 估算 */
    @TableField("completion_tokens")
    private Integer completionTokens;

    /** AI 调用耗时(ms) */
    @TableField("duration_ms")
    private Integer durationMs;

    /** 1-成功；0-失败或降级为兜底文案 */
    private Integer success;

    /** 失败原因（截断 255 字符） */
    @TableField("error_msg")
    private String errorMsg;

    /** 自动填充创建时间 */
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
