-- SC-04（2026-12-12）：AI 答案最小追溯链。
-- 一次问答生成一个 trace_id，同时写入 ai_call_logs 与 ai_chat_messages；
-- 助手消息额外保存 sources_json（RAG 来源快照），用于“答案 → 来源片段”反查。
-- 只加列与索引，不改存量数据；历史消息 trace_id 为空，表示埋点上线前不可回填。

ALTER TABLE ai_call_logs
    ADD COLUMN trace_id VARCHAR(64) NULL COMMENT '一次 AI 交互的追溯ID；同一次问答的多次模型调用共用' AFTER scene,
    ADD COLUMN model VARCHAR(100) NULL COMMENT '实际使用的模型名；同一供应商可切换模型，未配置为空' AFTER provider,
    ADD KEY idx_ai_call_logs_trace_id (trace_id);

ALTER TABLE ai_chat_messages
    ADD COLUMN trace_id VARCHAR(64) NULL COMMENT '对应 AI 交互追溯ID；用户消息为空' AFTER content,
    ADD COLUMN sources_json TEXT NULL COMMENT '助手消息的 RAG 来源快照（JSON 数组）；无来源为空' AFTER trace_id,
    ADD KEY idx_ai_chat_messages_trace_id (trace_id);
