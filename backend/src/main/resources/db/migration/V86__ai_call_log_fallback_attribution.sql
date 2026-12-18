-- V86 LLM 调用日志降级归因（X-06）：
-- 记录实际走本机 Ollama 回落的原因，便于按调用追溯云端失败类别与降级路径。
ALTER TABLE ai_call_logs
    ADD COLUMN fallback_used TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否触发主供应商回落本机 Ollama（0/1）' AFTER model,
    ADD COLUMN fallback_reason VARCHAR(255) NULL COMMENT '回落原因（失败类别+上游摘要，截断255）' AFTER fallback_used;