-- 阶段 2-⑥ 公告附件与独立已读态。
CREATE TABLE announcement_attachments (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    announcement_id BIGINT NOT NULL COMMENT '公告ID',
    file_name VARCHAR(255) NOT NULL COMMENT '展示文件名',
    file_url VARCHAR(500) NOT NULL COMMENT '下载地址（/uploads/**）',
    file_size BIGINT NOT NULL DEFAULT 0 COMMENT '文件字节数',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '展示顺序',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_announcement_attachments_announcement (announcement_id, sort_order),
    CONSTRAINT fk_announcement_attachments_announcement
        FOREIGN KEY (announcement_id) REFERENCES announcements (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '公告附件';

CREATE TABLE announcement_reads (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    announcement_id BIGINT NOT NULL COMMENT '公告ID',
    user_id BIGINT NOT NULL COMMENT '阅读人',
    read_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次阅读时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_announcement_read (announcement_id, user_id),
    KEY idx_announcement_reads_user (user_id, read_at),
    CONSTRAINT fk_announcement_reads_announcement
        FOREIGN KEY (announcement_id) REFERENCES announcements (id) ON DELETE CASCADE,
    CONSTRAINT fk_announcement_reads_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '公告独立已读记录';
