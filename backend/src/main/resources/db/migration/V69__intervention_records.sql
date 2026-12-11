-- V69（2026-12-11）：学情干预闭环（L1-11）
-- 教师对风险学生发起一次干预（通知 / 面谈 / 加练），7 天后复核并填写结论。
-- 只落干预动作与结论，不复制学情读数；风险等级/分数是发起时的快照。
CREATE TABLE intervention_records (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  course_id BIGINT NOT NULL COMMENT '课程ID（courses.id）',
  student_id BIGINT NOT NULL COMMENT '学生ID（users.id）',
  risk_level VARCHAR(10) NOT NULL COMMENT '发起时风险等级：HIGH/MID/LOW',
  risk_score INT NULL COMMENT '发起时风险分（0-100）',
  action_type VARCHAR(20) NOT NULL COMMENT '干预动作：NOTICE/MEETING/PRACTICE',
  note VARCHAR(1000) NULL COMMENT '教师说明（学生可见）',
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
  follow_up_at DATETIME NULL COMMENT '计划复核时间（默认发起后 7 天）',
  practice_question_ids VARCHAR(255) NULL COMMENT '加练题目ID，逗号分隔（仅 PRACTICE）',
  created_by BIGINT NOT NULL COMMENT '发起教师ID（users.id）',
  closed_at DATETIME NULL COMMENT '关闭时间',
  conclusion VARCHAR(1000) NULL COMMENT '关闭结论（必填才能关闭）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_intervention_course_status (course_id, status) COMMENT '课程维度按状态列表',
  KEY idx_intervention_student_course (student_id, course_id) COMMENT '学生本人查询',
  KEY idx_intervention_due (status, follow_up_at) COMMENT '待复核扫描'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学情干预记录（L1-11）';
