-- V47（2026-12-05）：学习完成态统一到 chapter_item_progress（V46 新表）。
--
-- 背景：V46 落地了「章节 → 任务点 → 完成度」的新模型，但历史上「完成」写散在别处：
--   ① task_completions：学生端旧任务点链路的唯一写入表（本批已删除写入链路）；
--   ② learning_records：action_type='complete'，由客户端传入；
--   ③ submissions：作业型任务点「提交即完成」，其完成语义本身是业务事实。
-- 本迁移把三者的历史完成态搬进 chapter_item_progress，此后
--   **任何对外的完成判定只读 chapter_item_progress**；前两张旧表降级为只读历史，
--   不再有任何完成态写入与读取（V1 的建表与存量数据都保留，不删表不删行）。
--
-- 映射规则（V46 的任务点模型）：
--   · 作业型任务点 chapter_items.task_id 唯一（uk_chapter_items_task）→ 按 task_id 映射；
--   · 图文任务点按 chapter_items.chapter_id 归属章节 → 按 chapter_id 映射；
--   · 视频／文档型任务点没有 task_id，旧表里的 VIDEO/DOC/READING 行**无映射**。
--
-- 回填 A：task_completions.completed = 1 → 作业型任务点（带视频时长类字段）
-- 回填 B：learning_records.action_type = 'complete' → 该章节的 PAGE 型任务点
-- 回填 C：submissions（非草稿）→ 作业型任务点
--          （作业型任务点的完成既来自旧 task_completions 也来自提交记录；
--            不搬提交记录会让历史作业完成态在新表里凭空消失）
--
-- 无映射的行（VIDEO/DOC/READING 型旧行、章节还没有 PAGE 任务点）**不删除**：
--   它们留在旧表里作为只读历史，不再参与完成判定。
--
-- 幂等：三条语句都用 INSERT ... ON DUPLICATE KEY UPDATE，对齐
--   uk_chapter_item_progress(student_id, item_id)；重复执行不报错、不重复插入，
--   且不会把已完成改回未完成（completed 恒置 1，completed_at 只在缺失时补齐）。
--
-- 边界：V46 的 chapter_items 由 ChapterItemReconcileComponent 在读取时补建（规则只此一份），
--   因此本迁移只能搬「此刻已有任务点」的历史完成态；迁移之后才对账出任务点的课程，
--   由 LegacyCompletionBackfillComponent 在对账时补搬（同一套映射规则）。
--
-- 回滚：
--   DELETE FROM chapter_item_progress WHERE completed = 1;
--   （旧表数据未被本迁移改动，无需回滚）

-- --------------------------------------------------------------------
-- 回填 A：旧完成表 task_completions → 作业型任务点
-- --------------------------------------------------------------------
INSERT INTO chapter_item_progress
    (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
     dwell_seconds, completed, completed_at, created_at, updated_at)
SELECT tc.student_id,
       ci.course_id,
       ci.chapter_id,
       ci.id,
       COALESCE(tc.watched_duration, 0),
       COALESCE(tc.last_position, 0),
       COALESCE(tc.total_duration, 0),
       0,
       1,
       COALESCE(tc.completed_at, tc.updated_at, tc.created_at, CURRENT_TIMESTAMP),
       COALESCE(tc.created_at, CURRENT_TIMESTAMP),
       COALESCE(tc.updated_at, CURRENT_TIMESTAMP)
FROM task_completions tc
JOIN users u ON u.id = tc.student_id
JOIN chapter_items ci ON ci.task_id = tc.task_id
WHERE tc.completed = 1
ON DUPLICATE KEY UPDATE
    chapter_item_progress.completed = 1,
    chapter_item_progress.completed_at =
        COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
    chapter_item_progress.watched_seconds =
        GREATEST(chapter_item_progress.watched_seconds, VALUES(watched_seconds)),
    chapter_item_progress.last_position =
        GREATEST(chapter_item_progress.last_position, VALUES(last_position)),
    chapter_item_progress.total_duration =
        GREATEST(chapter_item_progress.total_duration, VALUES(total_duration)),
    chapter_item_progress.updated_at = VALUES(updated_at);

-- --------------------------------------------------------------------
-- 回填 B：学习记录 learning_records 的 complete 行为 → 该章节的 PAGE 型任务点
-- --------------------------------------------------------------------
INSERT INTO chapter_item_progress
    (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
     dwell_seconds, completed, completed_at, created_at, updated_at)
SELECT lr.user_id,
       ci.course_id,
       ci.chapter_id,
       ci.id,
       0,
       0,
       0,
       COALESCE(lr.duration, 0),
       1,
       COALESCE(lr.created_at, CURRENT_TIMESTAMP),
       COALESCE(lr.created_at, CURRENT_TIMESTAMP),
       COALESCE(lr.created_at, CURRENT_TIMESTAMP)
FROM learning_records lr
JOIN users u ON u.id = lr.user_id
JOIN chapter_items ci
  ON ci.chapter_id = lr.chapter_id
 AND ci.item_type = 'PAGE'
 AND ci.is_published = 1
WHERE lr.action_type = 'complete'
  AND lr.chapter_id IS NOT NULL
ON DUPLICATE KEY UPDATE
    chapter_item_progress.completed = 1,
    chapter_item_progress.completed_at =
        COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
    chapter_item_progress.dwell_seconds =
        GREATEST(chapter_item_progress.dwell_seconds, VALUES(dwell_seconds)),
    chapter_item_progress.updated_at = VALUES(updated_at);

-- --------------------------------------------------------------------
-- 回填 C：作业提交记录 submissions（非草稿）→ 作业型任务点
-- --------------------------------------------------------------------
INSERT INTO chapter_item_progress
    (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
     dwell_seconds, completed, completed_at, created_at, updated_at)
SELECT s.student_id,
       ci.course_id,
       ci.chapter_id,
       ci.id,
       0,
       0,
       0,
       0,
       1,
       COALESCE(s.submitted_at, s.created_at, CURRENT_TIMESTAMP),
       COALESCE(s.created_at, CURRENT_TIMESTAMP),
       COALESCE(s.updated_at, s.created_at, CURRENT_TIMESTAMP)
FROM submissions s
JOIN users u ON u.id = s.student_id
JOIN chapter_items ci ON ci.task_id = s.task_id
WHERE s.status <> 'DRAFT'
ON DUPLICATE KEY UPDATE
    chapter_item_progress.completed = 1,
    chapter_item_progress.completed_at =
        COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
    chapter_item_progress.updated_at = VALUES(updated_at);
