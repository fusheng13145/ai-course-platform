-- 主观题评分量规（L0-05）：教师为任务配置分项标准，批改时逐项给分。
CREATE TABLE task_rubric_criteria (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL COMMENT '所属任务',
    name VARCHAR(120) NOT NULL COMMENT '分项名称',
    description VARCHAR(1000) NULL COMMENT '分项说明',
    max_score DECIMAL(10,2) NOT NULL COMMENT '分项满分',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '展示顺序',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_rubric_task (task_id, sort_order)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '任务评分量规分项';
