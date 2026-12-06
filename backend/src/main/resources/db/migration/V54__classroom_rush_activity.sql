-- V54（2026-12-06）：课堂抢答活动。
-- 背景：签到/投票已有，但"抢答"只有前端概念、没有数据模型；教师无法发起，学生无法抢。
-- 边界：只记录活动与首个抢答成功的学生；不保存抢答失败记录、不保存答案文本。
-- 回滚：DROP TABLE IF EXISTS classroom_rush_activities;

CREATE TABLE IF NOT EXISTS classroom_rush_activities (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    course_id   BIGINT       NOT NULL COMMENT '课程ID',
    creator_id  BIGINT       NULL COMMENT '发起教师ID',
    question    VARCHAR(500) NOT NULL COMMENT '抢答题目',
    status      VARCHAR(20)  NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
    winner_id   BIGINT       NULL COMMENT '抢答成功的学生ID；NULL 表示尚无人抢到',
    winner_at   DATETIME     NULL COMMENT '抢答成功时间',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发起时间',
    closed_at   DATETIME     NULL COMMENT '结束时间',
    PRIMARY KEY (id),
    KEY idx_cra_course_time (course_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '课堂抢答活动';
