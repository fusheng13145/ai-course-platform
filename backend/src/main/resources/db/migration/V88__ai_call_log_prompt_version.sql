-- V88 prompt 版本登记（X-06-1）：
-- 每次 AI 调用记录命中的 prompt_key 与语义版本，便于按 trace 回放到对应提示词版本。
ALTER TABLE ai_call_logs
    ADD COLUMN prompt_key VARCHAR(64) NULL COMMENT '提示词登记键（对应 prompts/prompt-registry.json）' AFTER source_ids_json,
    ADD COLUMN prompt_version VARCHAR(32) NULL COMMENT '提示词语义版本（如 1.0.0）' AFTER prompt_key;