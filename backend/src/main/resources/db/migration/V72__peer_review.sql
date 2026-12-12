-- V72（2026-12-12）：作业自评/互评（L0-05）
-- 默认关闭；教师显式启用并配置权重后才分配。教师评分仍是主分，自评/互评只形成性参考。

CREATE TABLE IF NOT EXISTS peer_review_configs (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_id BIGINT NOT NULL COMMENT '任务ID',
    enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否启用：0-关闭 1-启用',
    self_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '自评权重（百分比）',
    peer_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '互评权重（百分比）',
    reviewer_count INT NOT NULL DEFAULT 2 COMMENT '每份提交分配的互评人数',
    anonymous TINYINT(1) NOT NULL DEFAULT 1 COMMENT '互评是否匿名（当前恒为1）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_peer_review_config_task (task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='任务自评/互评配置';

CREATE TABLE IF NOT EXISTS peer_review_assignments (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_id BIGINT NOT NULL COMMENT '任务ID',
    submission_id BIGINT NOT NULL COMMENT '被评提交ID',
    reviewer_id BIGINT NOT NULL COMMENT '评价人ID（自评时为提交人本人）',
    submitter_id BIGINT NOT NULL COMMENT '提交人ID（仅服务端可见）',
    is_self TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否自评',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUBMITTED/VOIDED',
    score DECIMAL(6,2) NULL COMMENT '评价总分',
    comment VARCHAR(1000) NULL COMMENT '评语',
    time_spent_seconds INT NULL COMMENT '评价耗时（秒）',
    submitted_at DATETIME NULL COMMENT '提交时间',
    void_reason VARCHAR(255) NULL COMMENT '作废原因',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_peer_review_assignment (task_id, submission_id, reviewer_id),
    KEY idx_peer_review_reviewer (task_id, reviewer_id, status),
    KEY idx_peer_review_submission (task_id, submission_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='任务自评/互评分派与评价记录';

CREATE TABLE IF NOT EXISTS peer_review_flags (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    assignment_id BIGINT NOT NULL COMMENT '分派ID',
    flag_type VARCHAR(16) NOT NULL COMMENT 'DEVIATION/TOO_SHORT/TOO_FAST/OUTLIER',
    detail VARCHAR(255) NULL COMMENT '说明',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_peer_review_flag (assignment_id, flag_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='互评质量异常标记';
