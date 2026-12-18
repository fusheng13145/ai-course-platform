-- V90 AI 分层提示日志（X-05）：
-- 记录学生按层级展开苏格拉底式提示的请求，用于统计提示层级使用分布并与后续独立作答正确率关联。
CREATE TABLE ai_hint_logs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NULL COMMENT '请求学生ID',
    course_id BIGINT NULL COMMENT '归属课程ID',
    question VARCHAR(500) NOT NULL COMMENT '学生原始问题',
    level TINYINT NOT NULL COMMENT '提示层级：1=思路 2=关键步骤 3=完整解析',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_ai_hint_logs_user_time (user_id, created_at),
    KEY idx_ai_hint_logs_course_time (course_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 分层提示使用日志（X-05）';

INSERT IGNORE INTO ai_scene_thresholds (scene, min_success_rate, max_avg_duration_ms, max_fallback_rate, max_daily_cost, enabled) VALUES
('HINT_L1', 0.9000, 30000, 0.3000, 10.0000, 1),
('HINT_L2', 0.9000, 30000, 0.3000, 10.0000, 1),
('HINT_L3', 0.9000, 30000, 0.3000, 10.0000, 1);