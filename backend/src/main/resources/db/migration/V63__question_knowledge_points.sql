-- 题目 ↔ 知识点显式绑定（P1-6）。
-- questions.knowledge_points 是名称 JSON 数组，知识点改名、重名或名称不完全一致时
-- 掌握度与按点查题会静默错配。本表记录题目与 knowledge_points.id 的显式关系；
-- 旧名称列保留兼容，读路径优先本表，未绑定题目再回退名称匹配。
CREATE TABLE IF NOT EXISTS question_knowledge_points (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    question_id BIGINT NOT NULL COMMENT '题目ID（questions.id）',
    knowledge_point_id BIGINT NOT NULL COMMENT '知识点ID（knowledge_points.id）',
    created_by BIGINT NULL COMMENT '显式绑定教师ID（users.id）；迁移回填为空',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
    UNIQUE KEY uk_qkp_question_point (question_id, knowledge_point_id) COMMENT '同题同点只绑一次',
    KEY idx_qkp_point (knowledge_point_id) COMMENT '按知识点反查题目',
    CONSTRAINT fk_qkp_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE,
    CONSTRAINT fk_qkp_point FOREIGN KEY (knowledge_point_id) REFERENCES knowledge_points(id) ON DELETE CASCADE,
    CONSTRAINT fk_qkp_creator FOREIGN KEY (created_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题目知识点显式绑定';

-- 只回填“同课程内规范化名称唯一精确匹配”的存量题目。
-- 重名知识点、改名或近义名称一律不猜，留给教师用界面显式绑定。
INSERT IGNORE INTO question_knowledge_points (question_id, knowledge_point_id)
SELECT DISTINCT q.id, unique_name.keep_id
FROM questions q
JOIN JSON_TABLE(
        q.knowledge_points,
        '$[*]' COLUMNS (name VARCHAR(255) PATH '$')
     ) item ON TRUE
JOIN (
    SELECT course_id,
           LOWER(TRIM(name)) COLLATE utf8mb4_unicode_ci AS normalized_name,
           MIN(id) AS keep_id
    FROM knowledge_points
    WHERE course_id IS NOT NULL
      AND name IS NOT NULL
      AND TRIM(name) <> ''
    GROUP BY course_id, LOWER(TRIM(name)) COLLATE utf8mb4_unicode_ci
    HAVING COUNT(*) = 1
) unique_name
  ON unique_name.course_id = q.course_id
 AND unique_name.normalized_name = LOWER(TRIM(item.name)) COLLATE utf8mb4_unicode_ci
WHERE q.course_id IS NOT NULL
  AND q.is_active = 1
  AND q.knowledge_points IS NOT NULL
  AND JSON_TYPE(q.knowledge_points) = 'ARRAY'
  AND item.name IS NOT NULL
  AND TRIM(item.name) <> '';
