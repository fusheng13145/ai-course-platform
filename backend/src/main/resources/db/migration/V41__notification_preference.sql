-- 阶段 2-⑦ 通知分类免打扰偏好：每个用户一行，缺行视为全部开启。
CREATE TABLE notification_preferences (
    user_id BIGINT NOT NULL COMMENT '用户ID',
    assignment_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '作业类通知',
    course_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '课程类通知',
    announcement_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '公告类通知',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (user_id),
    CONSTRAINT fk_notification_preferences_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '通知分类免打扰偏好';
