-- SC-09（2026-12-17）：课程交接与协作。
-- 为什么单独建表而不是复用课程审批流水 / 教学班主讲：
--   1) 协作者是「可编辑课程内容」的一层独立授权，不是审批状态，也不是教学班主讲；
--   2) 负责人移交必须留一份不可改写的流水（谁交给谁、为什么、顺带转了几个教学班），
--      只靠 operation_logs 无法按课程反查，也无法保证与 courses.teacher_id 同事务一致。
CREATE TABLE course_collaborators (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id  BIGINT   NOT NULL COMMENT '课程ID',
    user_id    BIGINT   NOT NULL COMMENT '协作者用户ID（仅教师账号）',
    granted_by BIGINT   NULL     COMMENT '授予人（课程负责人/管理员）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '授权时间',
    UNIQUE KEY uk_course_collaborators_course_user (course_id, user_id),
    KEY idx_course_collaborators_user (user_id),
    CONSTRAINT fk_course_collaborators_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    CONSTRAINT fk_course_collaborators_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_course_collaborators_grantor FOREIGN KEY (granted_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '课程协作者（可编辑课程内容，不享有负责人治理权）';

CREATE TABLE course_handover_records (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id           BIGINT       NOT NULL COMMENT '课程ID',
    from_teacher_id     BIGINT       NOT NULL COMMENT '移交前负责人',
    to_teacher_id       BIGINT       NOT NULL COMMENT '移交后负责人',
    reason              VARCHAR(500) NULL     COMMENT '移交原因',
    transferred_classes INT          NOT NULL DEFAULT 0 COMMENT '随移交给新负责人的教学班数量',
    operator_id         BIGINT       NULL     COMMENT '操作人（负责人本人或管理员）',
    created_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '移交时间',
    KEY idx_course_handover_course (course_id, created_at),
    KEY idx_course_handover_to (to_teacher_id),
    CONSTRAINT fk_course_handover_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    CONSTRAINT fk_course_handover_from FOREIGN KEY (from_teacher_id) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_course_handover_to FOREIGN KEY (to_teacher_id) REFERENCES users(id) ON DELETE RESTRICT,
    CONSTRAINT fk_course_handover_operator FOREIGN KEY (operator_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '课程负责人移交流水，只增不改';