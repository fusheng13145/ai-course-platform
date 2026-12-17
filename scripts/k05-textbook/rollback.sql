-- K-05 回滚脚本（仅用于试导入环境；生产回滚需项目主书面授权）
-- 先备份：mysqldump --single-transaction ai_course_platform textbook_chapters > backup_before_rollback.sql
DROP TABLE IF EXISTS textbook_chapters;
-- 校验：SELECT COUNT(*) FROM information_schema.tables
--       WHERE table_schema = DATABASE() AND table_name = 'textbook_chapters';  -- 期望 0
