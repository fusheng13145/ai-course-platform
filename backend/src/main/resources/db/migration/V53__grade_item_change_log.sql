-- V53（2026-12-06）：成绩手动调整留痕。
-- 背景：grade_items 只保留最后一次分数与 grader_id，教师改分后无法回答「谁在什么时候把多少分改成了多少、为什么」。
-- 边界：只追加审计行，不改 grade_items；自动汇总（GradeSyncComponent）不写本表，只有教师手工录入/改分留痕。
-- 回滚：DROP TABLE IF EXISTS grade_item_changes;

CREATE TABLE IF NOT EXISTS grade_item_changes (
    id            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    item_id       BIGINT        NULL COMMENT '成绩项ID；首次录入时为新插入行ID',
    policy_id     BIGINT        NOT NULL COMMENT '成绩方案ID',
    course_id     BIGINT        NOT NULL COMMENT '课程ID（冗余，便于按课程查调整记录）',
    student_id    BIGINT        NOT NULL COMMENT '学生ID',
    component_key VARCHAR(64)   NOT NULL COMMENT '成绩维度键',
    old_score     DECIMAL(5, 2) NULL COMMENT '调整前分数；首次录入为 NULL',
    new_score     DECIMAL(5, 2) NULL COMMENT '调整后分数',
    operator_id   BIGINT        NULL COMMENT '操作人ID',
    reason        VARCHAR(500)  NULL COMMENT '调整原因（取录入备注）',
    created_at    DATETIME      NOT NULL COMMENT '发生时间',
    PRIMARY KEY (id),
    KEY idx_gic_course_time (course_id, created_at),
    KEY idx_gic_item (item_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '成绩手动调整留痕';
