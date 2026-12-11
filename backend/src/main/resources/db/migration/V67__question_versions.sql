-- 题目版本快照（L1-07）：每次写入（创建 / 修改 / 恢复）追加一版，供历史复盘与还原。
-- 快照只存题目业务字段（题干 / 选项 / 答案 / 难度 / 分值 / 知识点 / 解析 / 启用态），
-- 不含统计字段（usage_count / correct_rate），避免把运行期读数写进历史。
CREATE TABLE question_versions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    question_id BIGINT NOT NULL COMMENT '题目ID（questions.id）',
    version_no INT NOT NULL COMMENT '版本号，同一题从 1 递增',
    snapshot LONGTEXT NOT NULL COMMENT '题目快照 JSON',
    created_by BIGINT NULL COMMENT '写入人（users.id）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '写入时间',
    UNIQUE KEY uk_question_version (question_id, version_no),
    KEY idx_question_versions_question (question_id),
    CONSTRAINT fk_question_versions_question FOREIGN KEY (question_id)
        REFERENCES questions(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = '题目版本快照';
