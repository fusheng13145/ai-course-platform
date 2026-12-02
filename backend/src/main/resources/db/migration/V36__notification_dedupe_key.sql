-- R-04 通知幂等键：同一业务事件对同一接收人只产生一条通知。
-- MySQL 唯一索引允许多个 NULL，历史无键通知不受影响。
ALTER TABLE notifications
  ADD COLUMN dedupe_key VARCHAR(160) NULL COMMENT '幂等键：业务类型:对象ID（按 user_id 唯一）' AFTER related_type;

CREATE UNIQUE INDEX uk_notifications_user_dedupe ON notifications (user_id, dedupe_key);
