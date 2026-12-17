-- V83 工程与功能遗留收口：成绩/考试/测验/门禁/路径/推荐/讨论/互动/分组/门户/推送/教务/租户
-- 所有新增表与列只增不改既有数据语义。

ALTER TABLE grade_policies
    ADD COLUMN publish_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN published_at DATETIME NULL,
    ADD COLUMN freeze_at DATETIME NULL;

CREATE TABLE IF NOT EXISTS grade_final_snapshots (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    policy_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    teaching_class_id BIGINT NULL,
    total DECIMAL(8,2) NULL,
    components JSON NULL,
    snapshot_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_gfs_policy_student (policy_id, student_id),
    INDEX idx_gfs_course_class (course_id, teaching_class_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS grade_appeals (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    component VARCHAR(64) NULL,
    reason TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    handler_id BIGINT NULL,
    result TEXT NULL,
    handled_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_grade_appeal_course (course_id, status),
    INDEX idx_grade_appeal_student (student_id, course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE exam_papers
    ADD COLUMN entry_deadline_minutes INT NOT NULL DEFAULT 0,
    ADD COLUMN makeup_aggregate VARCHAR(16) NOT NULL DEFAULT 'BEST';

ALTER TABLE exam_sessions
    ADD COLUMN is_makeup TINYINT(1) NOT NULL DEFAULT 0,
    ADD COLUMN makeup_of_session_id BIGINT NULL;

CREATE TABLE IF NOT EXISTS exam_attendance (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    session_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PRESENT',
    reason VARCHAR(500) NULL,
    recorded_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_exam_attendance (session_id, student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS chapter_quiz_sessions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    item_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    attempt_no INT NOT NULL DEFAULT 1,
    started_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deadline_at DATETIME NOT NULL,
    submitted_at DATETIME NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'IN_PROGRESS',
    question_order JSON NULL,
    option_orders JSON NULL,
    answers JSON NULL,
    result JSON NULL,
    total_score DECIMAL(8,2) NULL,
    full_score DECIMAL(8,2) NULL,
    correct_count INT NULL,
    question_count INT NULL,
    time_spent INT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_chapter_quiz_session (item_id, student_id, attempt_no),
    INDEX idx_chapter_quiz_session_course (course_id, item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE course_chapters
    ADD COLUMN unlock_mode VARCHAR(16) NULL,
    ADD COLUMN unlock_threshold DECIMAL(5,2) NULL;

CREATE TABLE IF NOT EXISTS chapter_unlock_exemptions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    chapter_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    reason VARCHAR(255) NULL,
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_chapter_unlock_exemption (chapter_id, student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE learning_path_nodes
    ADD COLUMN target_type VARCHAR(16) NULL,
    ADD COLUMN target_id BIGINT NULL;

ALTER TABLE learning_paths
    ADD COLUMN available_minutes_per_day INT NULL,
    ADD COLUMN target_knowledge_point_id BIGINT NULL,
    ADD COLUMN mode VARCHAR(16) NULL;

ALTER TABLE tasks
    ADD COLUMN group_mode VARCHAR(16) NOT NULL DEFAULT 'INDIVIDUAL',
    ADD COLUMN group_id BIGINT NULL;

ALTER TABLE submissions
    ADD COLUMN group_id BIGINT NULL;

CREATE TABLE IF NOT EXISTS question_grading_suggestions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    task_id BIGINT NOT NULL,
    submission_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    question_id BIGINT NULL,
    suggested_score DECIMAL(8,2) NULL,
    max_score DECIMAL(8,2) NULL,
    reason TEXT NULL,
    evidence_quotes JSON NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    flagged TINYINT(1) NOT NULL DEFAULT 0,
    flag_reason VARCHAR(255) NULL,
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_qgs_submission (submission_id),
    INDEX idx_qgs_task_status (task_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS question_variants (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    source_question_id BIGINT NOT NULL,
    variant_question_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    knowledge_point VARCHAR(255) NULL,
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_question_variant (source_question_id, variant_question_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS student_mastery (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    student_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    knowledge_point_id BIGINT NOT NULL,
    consecutive_correct INT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL DEFAULT 'TO_CONSOLIDATE',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_student_mastery (student_id, course_id, knowledge_point_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS resource_recommendation_clicks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    resource_id BIGINT NOT NULL,
    knowledge_point_id BIGINT NULL,
    clicked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_rrc_student_course (student_id, course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE discussion_posts
    ADD COLUMN is_accepted TINYINT(1) NOT NULL DEFAULT 0,
    ADD COLUMN accepted_by BIGINT NULL,
    ADD COLUMN accepted_at DATETIME NULL;

CREATE TABLE IF NOT EXISTS discussion_rules (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    min_chars INT NOT NULL DEFAULT 2,
    max_chars INT NOT NULL DEFAULT 2000,
    daily_post_limit INT NOT NULL DEFAULT 20,
    duplicate_threshold DECIMAL(5,2) NOT NULL DEFAULT 0.90,
    updated_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_discussion_rules_course (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE sign_ins ADD COLUMN teaching_class_id BIGINT NULL;
ALTER TABLE votes ADD COLUMN teaching_class_id BIGINT NULL;
ALTER TABLE classroom_quiz_activities ADD COLUMN teaching_class_id BIGINT NULL;
ALTER TABLE classroom_rush_activities
    ADD COLUMN teaching_class_id BIGINT NULL,
    ADD COLUMN score_rule JSON NULL,
    ADD COLUMN round INT NOT NULL DEFAULT 1,
    ADD COLUMN parent_id BIGINT NULL;

CREATE TABLE IF NOT EXISTS classroom_rush_participants (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    activity_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    round INT NOT NULL DEFAULT 1,
    rank_no INT NOT NULL,
    score DECIMAL(8,2) NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_rush_participant (activity_id, student_id, round)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS random_student_picks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    teaching_class_id BIGINT NULL,
    student_id BIGINT NOT NULL,
    activity_id BIGINT NULL,
    round INT NOT NULL DEFAULT 1,
    picked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    score DECIMAL(8,2) NULL,
    note VARCHAR(500) NULL,
    picked_by BIGINT NULL,
    INDEX idx_random_pick_round (course_id, activity_id, round)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS course_operation_reports (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    period_type VARCHAR(16) NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    payload JSON NOT NULL,
    generated_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_course_report (course_id, period_type, period_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS course_risk_thresholds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    dimension VARCHAR(64) NOT NULL,
    warn_value DECIMAL(8,2) NOT NULL,
    critical_value DECIMAL(8,2) NOT NULL,
    updated_by BIGINT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_risk_threshold (course_id, dimension)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE questions ADD COLUMN discrimination DECIMAL(6,3) NULL;

ALTER TABLE course_definitions
    ADD COLUMN visibility VARCHAR(16) NOT NULL DEFAULT 'COLLEGE';

CREATE TABLE IF NOT EXISTS course_join_applications (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    reason VARCHAR(1000) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    reviewer_id BIGINT NULL,
    review_note VARCHAR(500) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at DATETIME NULL,
    INDEX idx_join_application_course (course_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS push_subscriptions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    endpoint VARCHAR(1000) NOT NULL,
    p256dh VARCHAR(255) NOT NULL,
    auth_secret VARCHAR(255) NOT NULL,
    categories JSON NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_push_endpoint (endpoint(255)),
    INDEX idx_push_user (user_id, enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE peer_review_configs
    ADD COLUMN group_weight DECIMAL(5,2) NOT NULL DEFAULT 0,
    ADD COLUMN intergroup_weight DECIMAL(5,2) NOT NULL DEFAULT 0,
    ADD COLUMN teacher_weight DECIMAL(5,2) NOT NULL DEFAULT 90;

ALTER TABLE course_groups
    ADD COLUMN leader_id BIGINT NULL,
    ADD COLUMN teaching_class_id BIGINT NULL,
    ADD COLUMN max_members INT NULL;

CREATE TABLE IF NOT EXISTS scorm_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    item_id VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'COMPLETED',
    completion_score DECIMAL(8,2) NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_scorm_record (course_id, student_id, item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE group_task_submissions
    ADD COLUMN attachment_urls JSON NULL;

CREATE TABLE IF NOT EXISTS integration_sync_jobs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    adapter_type VARCHAR(16) NOT NULL,
    job_type VARCHAR(16) NOT NULL,
    course_id BIGINT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    total_rows INT NOT NULL DEFAULT 0,
    success_rows INT NOT NULL DEFAULT 0,
    failed_rows INT NOT NULL DEFAULT 0,
    errors JSON NULL,
    payload JSON NULL,
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at DATETIME NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lti_score_returns (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    score DECIMAL(8,2) NOT NULL,
    max_score DECIMAL(8,2) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'QUEUED',
    payload JSON NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE tenants
    ADD COLUMN max_courses INT NOT NULL DEFAULT 100,
    ADD COLUMN max_users INT NOT NULL DEFAULT 1000;