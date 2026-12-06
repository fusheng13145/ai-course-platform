-- V51（2026-12-06）：讨论回复评分。
-- 背景：discussion_posts 只有点赞数，没有教师评分；学习通讨论区支持教师给回复评分并统计。
-- 边界：三列均可空（未评分 = NULL），不改既有回复；评分只对课程教师/管理员开放。
-- 回滚：ALTER TABLE discussion_posts DROP COLUMN score, DROP COLUMN scored_by, DROP COLUMN scored_at;

SET @v51_score := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'discussion_posts' AND COLUMN_NAME = 'score');
SET @v51_ddl := IF(@v51_score = 0,
    'ALTER TABLE discussion_posts ADD COLUMN score DECIMAL(5,2) NULL COMMENT ''教师评分（0-100）；NULL 表示未评分''',
    'SELECT 1');
PREPARE v51_stmt FROM @v51_ddl;
EXECUTE v51_stmt;
DEALLOCATE PREPARE v51_stmt;

SET @v51_by := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'discussion_posts' AND COLUMN_NAME = 'scored_by');
SET @v51_ddl2 := IF(@v51_by = 0,
    'ALTER TABLE discussion_posts ADD COLUMN scored_by BIGINT NULL COMMENT ''评分人ID''',
    'SELECT 1');
PREPARE v51_stmt2 FROM @v51_ddl2;
EXECUTE v51_stmt2;
DEALLOCATE PREPARE v51_stmt2;

SET @v51_at := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'discussion_posts' AND COLUMN_NAME = 'scored_at');
SET @v51_ddl3 := IF(@v51_at = 0,
    'ALTER TABLE discussion_posts ADD COLUMN scored_at DATETIME NULL COMMENT ''评分时间''',
    'SELECT 1');
PREPARE v51_stmt3 FROM @v51_ddl3;
EXECUTE v51_stmt3;
DEALLOCATE PREPARE v51_stmt3;
