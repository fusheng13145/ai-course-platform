-- T-08（2026-12-01）：待批阅查询的复合索引。
-- 背景：教师工作台的待批阅统计按 (task_id, status) 过滤 SUBMITTED/RESUBMITTED，
-- 此前仅有 task_id 单列索引，status 条件需回表；任务与提交量增长后 COUNT 会线性变慢。
-- 回滚：ALTER TABLE submissions DROP INDEX idx_submissions_task_status;
ALTER TABLE submissions
    ADD INDEX idx_submissions_task_status (task_id, status);
