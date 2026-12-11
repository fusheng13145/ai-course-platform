-- V68（2026-12-11）：公告业务关联（L1-09）
-- 公告可指向一条站内业务（作业 TASK / 考试 EXAM / 资源 RESOURCE），
-- 扇出的站内通知按关联生成 actionUrl，收件人可直接跳转到业务页面。
ALTER TABLE announcements
  ADD COLUMN related_type VARCHAR(32) NULL COMMENT '关联业务类型：TASK/EXAM/RESOURCE' AFTER admin_class_id,
  ADD COLUMN related_id BIGINT NULL COMMENT '关联业务ID' AFTER related_type,
  ADD KEY idx_announcements_related (related_type, related_id);
