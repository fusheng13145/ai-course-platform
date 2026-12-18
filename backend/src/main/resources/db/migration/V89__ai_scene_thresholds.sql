-- V89 AI 场景质量/成本阈值（X-06-5）：
-- 关键场景分别配置成功率下限、平均延迟上限、回落率上限与日均成本上限；看板按时间窗评估并给出超阈值项。
CREATE TABLE ai_scene_thresholds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    scene VARCHAR(32) NOT NULL,
    min_success_rate DECIMAL(5,4) NULL COMMENT '成功率下限（0~1）',
    max_avg_duration_ms INT NULL COMMENT '平均耗时上限（毫秒）',
    max_fallback_rate DECIMAL(5,4) NULL COMMENT '回落率上限（0~1）',
    max_daily_cost DECIMAL(12,4) NULL COMMENT '日均成本上限（按当前模型单价估算）',
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    updated_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_ai_scene_thresholds_scene (scene)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 场景质量/成本阈值（X-06-5）';

INSERT INTO ai_scene_thresholds (scene, min_success_rate, max_avg_duration_ms, max_fallback_rate, max_daily_cost, enabled) VALUES
('QA_ASK', 0.9000, 20000, 0.3000, 10.0000, 1),
('QA_STREAM', 0.9000, 30000, 0.3000, 10.0000, 1),
('QA_GLOBAL', 0.9000, 20000, 0.3000, 10.0000, 1),
('QUESTION_GENERATE', 0.9000, 30000, 0.3000, 10.0000, 1),
('ESSAY_CORRECT', 0.9000, 15000, 0.3000, 10.0000, 1),
('LEARNING_ADVICE', 0.9000, 30000, 0.3000, 10.0000, 1),
('WEAK_POINTS', 0.9000, 30000, 0.3000, 10.0000, 1);