-- 2026-12-06 作业题目化（对标学习通：老师可布置选择题/简答题，学生提交后自动判题）
--
-- 背景：章节任务点（chapter_items.question_ids）已支持挂题与自动判分，
-- 但「作业」（tasks）没有题目概念——教师只能布置纯文本/附件提交，学生交上去没有判分结果。
-- 本迁移给 tasks 增加与 chapter_items 同构的 question_ids 列（JSON 有序数组），
-- 复用既有 questions 表（correctAnswers / explanation / knowledgePoints 均已具备），
-- 不新建关联表：与章节测验保持同一套挂题与判分口径，避免两套实现分叉。
--
-- 作答明细与判分结果写入既有 submissions.submission_data（JSON），
-- 客观题得分与判分明细随提交落库，主观题分数仍由教师终审。
ALTER TABLE tasks
    ADD COLUMN question_ids JSON NULL COMMENT '题目ID有序数组（与 chapter_items.question_ids 同构；空=纯文本作业）';
