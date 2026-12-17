-- 下线平台自建遗留小节 7203001–7203020（仅 course_id=4178，幂等可重跑）
-- 依据（2026-12-17 评估）：20 个小节章节与教材小节编号冲突，知识点挂接 0；
--   关联数据仅 22 条 chapter_items（占位“图文”）、7 个讨论主题、21 条帖子、3 条点赞、2 条举报，
--   学习记录/资源/任务/考试/笔记等均为 0；以上数据已归档到
--   data/backups/archive/legacy-subchapters-7203001-7203020-20261217.sql，可恢复。
-- 执行前请保留整库备份；回滚可从上述归档 SQL 恢复。

START TRANSACTION;

-- 讨论域（先子表后主表）
DELETE FROM discussion_post_likes
 WHERE post_id IN (
   SELECT id FROM discussion_posts
    WHERE topic_id IN (SELECT id FROM discussion_topics WHERE chapter_id BETWEEN 7203001 AND 7203020)
 );

DELETE FROM discussion_reports
 WHERE topic_id IN (SELECT id FROM discussion_topics WHERE chapter_id BETWEEN 7203001 AND 7203020)
    OR post_id IN (
   SELECT id FROM discussion_posts
    WHERE topic_id IN (SELECT id FROM discussion_topics WHERE chapter_id BETWEEN 7203001 AND 7203020)
 );

DELETE FROM discussion_posts
 WHERE topic_id IN (SELECT id FROM discussion_topics WHERE chapter_id BETWEEN 7203001 AND 7203020);

DELETE FROM discussion_topics
 WHERE chapter_id BETWEEN 7203001 AND 7203020;

-- 章节内容、知识点挂接与学习/考试/资源等关联（评估时这些表命中均为 0，保留删除语句防止遗漏）
DELETE FROM chapter_knowledge_points WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM chapter_items             WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM chapter_annotations       WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM chapter_item_progress     WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM chapter_quiz_attempts     WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM learning_path_nodes       WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM learning_records          WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM notes                     WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM resources                 WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM sign_ins                  WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM task_completions          WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM tasks                     WHERE chapter_id BETWEEN 7203001 AND 7203020;
DELETE FROM votes                     WHERE chapter_id BETWEEN 7203001 AND 7203020;

-- 最后删除小节章节本身
DELETE FROM course_chapters
 WHERE course_id = 4178 AND id BETWEEN 7203001 AND 7203020;

COMMIT;

-- 验收（均应返回 0）：
-- SELECT COUNT(*) FROM course_chapters WHERE course_id=4178 AND id BETWEEN 7203001 AND 7203020;
-- SELECT COUNT(*) FROM chapter_items WHERE chapter_id BETWEEN 7203001 AND 7203020;
-- SELECT COUNT(*) FROM discussion_topics WHERE chapter_id BETWEEN 7203001 AND 7203020;
-- 剩余教材对齐后的课程章：9 个顶层章 + 1 个 4.6 小节（7003005）：
-- SELECT COUNT(*) FROM course_chapters WHERE course_id=4178;  -- 期望 10