-- 作业发布契约：开始时间生效、分数/答案公布时间
-- 空值语义：score_visible_at/answer_visible_at 为 NULL 时保持历史行为（批改/判分后即可见）。
ALTER TABLE tasks
    ADD COLUMN score_visible_at DATETIME NULL COMMENT '分数公布时间；NULL=批改后立即可见' AFTER allow_late,
    ADD COLUMN answer_visible_at DATETIME NULL COMMENT '答案与解析公布时间；NULL=提交后立即可见' AFTER score_visible_at;
