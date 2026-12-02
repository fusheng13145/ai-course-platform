-- 阶段 2-④ 讨论举报闭环：用户举报 → 管理员审核队列（隐藏/恢复或忽略）。
CREATE TABLE discussion_reports (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '举报ID',
    post_id BIGINT NOT NULL COMMENT '被举报回复ID',
    topic_id BIGINT NULL COMMENT '所属话题ID（冗余便于展示）',
    reporter_id BIGINT NOT NULL COMMENT '举报人ID',
    reason VARCHAR(500) NULL COMMENT '举报理由',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING-待处理；RESOLVED-已处置；DISMISSED-已忽略',
    handled_by BIGINT NULL COMMENT '处理管理员ID',
    handled_at DATETIME NULL COMMENT '处理时间',
    resolution VARCHAR(16) NULL COMMENT '处置结果：HIDE/RESTORE/DISMISS',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '举报时间',
    PRIMARY KEY (id),
    KEY idx_discussion_reports_status (status, created_at) COMMENT '审核队列按状态与时间',
    KEY idx_discussion_reports_post (post_id) COMMENT '同帖举报聚合',
    CONSTRAINT fk_discussion_reports_post FOREIGN KEY (post_id) REFERENCES discussion_posts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='讨论举报表';
