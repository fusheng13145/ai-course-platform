-- 阶段 3-① 通知事件 outbox：业务事务内入队，后台投递、指数退避与死信。
CREATE TABLE notification_event_outbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_type VARCHAR(64) NOT NULL COMMENT '事件类型',
    payload TEXT NOT NULL COMMENT '事件载荷 JSON',
    dedupe_key VARCHAR(128) NULL COMMENT '幂等键',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PROCESSING/SENT/DEAD',
    attempts INT NOT NULL DEFAULT 0 COMMENT '已尝试次数',
    next_attempt_at DATETIME NULL COMMENT '下次投递时间',
    last_error VARCHAR(1000) NULL COMMENT '最近失败原因',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_outbox_type_dedupe (event_type, dedupe_key),
    KEY idx_outbox_status_next (status, next_attempt_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '通知事件 outbox';
