-- 阶段 2-⑤ 公告生命周期：发布状态 / 置顶 / 定时发布 / 撤回留痕。
ALTER TABLE announcements ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED';
ALTER TABLE announcements ADD COLUMN pinned TINYINT(1) NOT NULL DEFAULT 0;
ALTER TABLE announcements ADD COLUMN publish_at DATETIME NULL;
ALTER TABLE announcements ADD COLUMN updated_by BIGINT NULL;
ALTER TABLE announcements ADD COLUMN withdrawn_at DATETIME NULL;
ALTER TABLE announcements ADD COLUMN withdrawn_by BIGINT NULL;

UPDATE announcements SET publish_at = created_at WHERE publish_at IS NULL;

CREATE INDEX idx_announcements_status_publish_at ON announcements (status, publish_at);
CREATE INDEX idx_announcements_pinned_created ON announcements (pinned, created_at);
