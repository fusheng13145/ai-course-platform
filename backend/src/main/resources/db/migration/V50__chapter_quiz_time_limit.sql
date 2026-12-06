-- V50（2026-12-06）：章节测验限时。
-- 背景：chapter_items 只有 max_attempts（重考次数），没有作答时长；学习通的章节测验可设限时，
-- 到点自动交卷。这里补一列，0 表示不限时（与历史行为一致）。
-- 边界：只加一列，不改既有作答记录；服务端按提交回传的 time_spent 做超时兜底（容差 60 秒）。
-- 回滚：ALTER TABLE chapter_items DROP COLUMN time_limit;

SET @v50_col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'chapter_items' AND COLUMN_NAME = 'time_limit');
SET @v50_ddl := IF(@v50_col_exists = 0,
    'ALTER TABLE chapter_items ADD COLUMN time_limit INT NOT NULL DEFAULT 0 COMMENT ''QUIZ 限时（分钟）；0 表示不限时''',
    'SELECT 1');
PREPARE v50_stmt FROM @v50_ddl;
EXECUTE v50_stmt;
DEALLOCATE PREPARE v50_stmt;
