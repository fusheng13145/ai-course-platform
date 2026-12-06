-- V55（2026-12-06）：教学班邀请码。
-- 背景：学生只能从课程目录里找课，教师无法把一门课/一个教学班直接“发”给学生；
--       学习通的班级邀请码/二维码是低摩擦入口，本系统需要同等能力，但不能绕过既有容量/审批状态机。
-- 边界：邀请码只绑定教学班，是准入线索不是准入凭证；按码加入仍走 CourseEnrollmentService.enrollStudent
--       的课程过审、启停、教学班归属、容量、重复选课与审批判定。
-- 回滚：DROP TABLE IF EXISTS teaching_class_invite_logs;
--       ALTER TABLE teaching_classes DROP INDEX uk_teaching_classes_invite_code,
--         DROP COLUMN invite_enabled, DROP COLUMN invite_expires_at, DROP COLUMN invite_code;

ALTER TABLE teaching_classes
    ADD COLUMN invite_code VARCHAR(32) NULL COMMENT '教学班邀请码；NULL 表示未生成' AFTER capacity,
    ADD COLUMN invite_expires_at DATETIME NULL COMMENT '邀请码失效时间；NULL 表示未生成' AFTER invite_code,
    ADD COLUMN invite_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '邀请码开关：1 启用，0 停用' AFTER invite_expires_at;

CREATE UNIQUE INDEX uk_teaching_classes_invite_code ON teaching_classes (invite_code);

CREATE TABLE IF NOT EXISTS teaching_class_invite_logs (
    id                BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    teaching_class_id BIGINT      NOT NULL COMMENT '教学班ID',
    invite_code       VARCHAR(32) NOT NULL COMMENT '当次使用的邀请码',
    action            VARCHAR(16) NOT NULL COMMENT '动作：GENERATE/REVOKE/JOIN',
    operator_id       BIGINT      NULL COMMENT '生成/停用的教师ID',
    student_id        BIGINT      NULL COMMENT '按码加入的学生ID',
    ip                VARCHAR(64) NULL COMMENT '按码加入时的客户端IP',
    created_at        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
    PRIMARY KEY (id),
    KEY idx_tcil_class_time (teaching_class_id, created_at),
    KEY idx_tcil_code (invite_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '教学班邀请码操作与使用留痕';
