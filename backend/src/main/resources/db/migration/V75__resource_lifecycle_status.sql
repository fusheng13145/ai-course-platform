-- SC-05b（2026-12-12）：资源语料生命周期独立状态。
-- 与 moderation_status 分离：
--   moderation_status = 内容审核（合规），由管理员处置；
--   lifecycle_status  = 教学生命周期（发布/归档/下线），由课程负责人处置。
-- 默认 PUBLISHED 保持存量与既有上传行为；不回填 HIDDEN 资源——
-- 审核隐藏已由 moderation_status 在候选集查询中排除，恢复审核后应回到原生命周期，避免两套状态互相改写。
ALTER TABLE resources
    ADD COLUMN lifecycle_status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED'
        COMMENT '语料生命周期：PUBLISHED-已发布（进入候选集）；ARCHIVED-已归档；OFFLINE-已下线（归档/下线不参与检索）'
        AFTER moderation_status,
    ADD INDEX idx_resources_lifecycle (lifecycle_status);
