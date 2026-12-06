-- 作业及格分与自动打回：低于及格分的已批改作业自动置 RETURNED，学生可重做。
-- 空值语义：NULL 表示不启用自动打回，保持历史行为。
ALTER TABLE tasks
    ADD COLUMN pass_score DECIMAL(6,2) NULL COMMENT '及格分；NULL=不自动打回，低于该分自动退回' AFTER answer_visible_at;
