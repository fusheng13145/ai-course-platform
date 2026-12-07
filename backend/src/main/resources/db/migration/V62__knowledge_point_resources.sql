-- 知识点 ↔ 课程资源显式挂接（P1-5）。
-- 只记录教师确认的“这个资源讲这个知识点”，不替代 resources.chapter_id 的章节归属；
-- 同一知识点可挂多个资源，同一资源也可服务多个知识点。
CREATE TABLE IF NOT EXISTS knowledge_point_resources (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    knowledge_point_id BIGINT NOT NULL COMMENT '知识点ID（knowledge_points.id）',
    resource_id BIGINT NOT NULL COMMENT '资源ID（resources.id）',
    created_by BIGINT NULL COMMENT '绑定教师ID（users.id）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
    UNIQUE KEY uk_kpr_point_resource (knowledge_point_id, resource_id) COMMENT '同一点同一资源只挂一次',
    KEY idx_kpr_resource (resource_id) COMMENT '按资源反查挂接知识点',
    CONSTRAINT fk_kpr_point FOREIGN KEY (knowledge_point_id) REFERENCES knowledge_points(id) ON DELETE CASCADE,
    CONSTRAINT fk_kpr_resource FOREIGN KEY (resource_id) REFERENCES resources(id) ON DELETE CASCADE,
    CONSTRAINT fk_kpr_creator FOREIGN KEY (created_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识点资源挂接';
