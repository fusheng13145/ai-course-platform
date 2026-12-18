CREATE TABLE IF NOT EXISTS learning_recommendation_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    student_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    action_key VARCHAR(128) NOT NULL,
    action_type VARCHAR(32) NULL,
    target_id BIGINT NULL,
    event_type VARCHAR(16) NOT NULL,
    dedup_key VARCHAR(255) NOT NULL,
    overall_mastery DECIMAL(6,2) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_lrec_dedup (dedup_key),
    KEY idx_lrec_student_course (student_id, course_id),
    KEY idx_lrec_course (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='X-04 推荐动作事件（幂等记录）';