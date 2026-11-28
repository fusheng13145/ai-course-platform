-- 阶段 3-③ 通知未读游标 + 归档。
-- 未读计数按用户持久化，写入/已读/删除/归档时增量维护，查询 O(1)，不再全表 count。
CREATE TABLE notification_unread_state (
    user_id BIGINT NOT NULL COMMENT '用户ID',
    unread_count BIGINT NOT NULL DEFAULT 0 COMMENT '未读数量',
    last_notification_id BIGINT NOT NULL DEFAULT 0 COMMENT '已见最大通知ID，用于增量游标',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id),
    CONSTRAINT fk_notification_unread_state_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户通知未读计数与游标';

CREATE TABLE notifications_archive (
    id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    title VARCHAR(255) NOT NULL,
    content TEXT NULL,
    category VARCHAR(50) NOT NULL,
    type VARCHAR(50) NOT NULL,
    is_read TINYINT(1) NOT NULL,
    priority VARCHAR(20) NOT NULL,
    action_url VARCHAR(500) NULL,
    data JSON NULL,
    related_id BIGINT NULL,
    related_type VARCHAR(50) NULL,
    dedupe_key VARCHAR(160) NULL,
    created_at DATETIME NOT NULL,
    read_at DATETIME NULL,
    archived_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_archive_user_time (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '通知归档表（90天前）';

CREATE INDEX idx_notifications_created_at ON notifications (created_at);

-- 迁移时按现有通知初始化每个用户的计数与游标，避免上线后首条新通知把历史未读覆盖成 1。
INSERT INTO notification_unread_state (user_id, unread_count, last_notification_id)
SELECT user_id, SUM(CASE WHEN is_read = 0 THEN 1 ELSE 0 END), MAX(id)
FROM notifications
GROUP BY user_id;
