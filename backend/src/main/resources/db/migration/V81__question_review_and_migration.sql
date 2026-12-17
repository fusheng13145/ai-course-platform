-- 题目审核流与跨课程迁移（D-03）：已有题目统一回填为 APPROVED，保持存量可用。
ALTER TABLE questions
    ADD COLUMN review_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED' COMMENT '审核状态：DRAFT/PENDING/APPROVED/REJECTED' AFTER is_active,
    ADD COLUMN review_note VARCHAR(500) NULL COMMENT '审核意见' AFTER review_status,
    ADD COLUMN reviewed_by BIGINT NULL COMMENT '审核人 users.id' AFTER review_note,
    ADD COLUMN reviewed_at DATETIME NULL COMMENT '审核时间' AFTER reviewed_by,
    ADD COLUMN source_question_id BIGINT NULL COMMENT '迁移来源题目ID（questions.id）' AFTER reviewed_at,
    ADD KEY idx_questions_review_status (review_status),
    ADD KEY idx_questions_source_question (source_question_id);
