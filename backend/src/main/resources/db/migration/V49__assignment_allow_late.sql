-- V49（2026-12-06）：作业逾期提交开关。
-- 背景：SubmissionWriteComponent 历史上对逾期一律放行并按 late_penalty_per_day 扣分，
-- 「是否允许逾期提交」没有任何字段可配，教师无法关掉过期提交。
-- 边界：只加一列；默认 1（允许）以保持存量作业的可交行为不变，教师显式关闭后过期即拒收。
-- 回滚：ALTER TABLE tasks DROP COLUMN allow_late;

SET @v49_col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'tasks' AND COLUMN_NAME = 'allow_late');
SET @v49_ddl := IF(@v49_col_exists = 0,
    'ALTER TABLE tasks ADD COLUMN allow_late TINYINT(1) NOT NULL DEFAULT 1 COMMENT ''是否允许逾期提交：1-允许（默认），0-截止后拒收''',
    'SELECT 1');
PREPARE v49_stmt FROM @v49_ddl;
EXECUTE v49_stmt;
DEALLOCATE PREPARE v49_stmt;
