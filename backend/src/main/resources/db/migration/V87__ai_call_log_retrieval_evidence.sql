-- V87 LLM 调用日志检索证据 trace（X-06-3）：
-- 记录本次生成所依据的检索模式、来源数与来源 ID 列表（截断存储），便于按 trace_id 还原“检索→生成→降级”链路。
ALTER TABLE ai_call_logs
    ADD COLUMN retrieval_mode VARCHAR(32) NULL COMMENT '检索模式：ENGINE / LOCAL / NONE；非检索场景为空' AFTER fallback_reason,
    ADD COLUMN source_count INT NULL COMMENT '本次检索命中的来源数（含文档片段与图谱知识点）；非检索场景为空' AFTER retrieval_mode,
    ADD COLUMN source_ids_json VARCHAR(1024) NULL COMMENT '来源 ID 列表 JSON（最多 20 个，截断 1024 字符）' AFTER source_count;