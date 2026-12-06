-- V52（2026-12-06）：课程资料访问留痕。
-- 背景：资源统计只有数量/体积/类型分布，教师看不到哪些资料被真正看过、下载过；
--       站内预览与下载此前完全不记录，访问量无任何数据来源。
-- 边界：只追加访问日志，不改 resources 表；日志按资源+课程+用户+动作记录，允许重复（同一人多天多次访问是事实）。
-- 回滚：DROP TABLE IF EXISTS resource_access_logs;

CREATE TABLE IF NOT EXISTS resource_access_logs (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    resource_id BIGINT       NOT NULL COMMENT '资源ID',
    course_id   BIGINT       NULL COMMENT '课程ID（冗余，便于按课程聚合）',
    user_id     BIGINT       NULL COMMENT '访问人ID；匿名或系统任务为 NULL',
    action      VARCHAR(16)  NOT NULL COMMENT '动作：VIEW 预览 / DOWNLOAD 下载',
    created_at  DATETIME     NOT NULL COMMENT '发生时间',
    PRIMARY KEY (id),
    KEY idx_ral_course_action (course_id, action),
    KEY idx_ral_resource (resource_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '课程资料访问日志';
