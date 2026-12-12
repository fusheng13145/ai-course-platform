-- V70（2026-12-12）：随堂练习（L1-05）
-- 教师从本课程题库选题发起一次限时练习，学生提交后即时判分；关闭后按活动出分布。
-- 作答结果只落本表，成绩方案通过 CLASSROOM_QUIZ 自动来源读取「已关闭活动」的百分比，
-- 不在活动行里冗余学生成绩，避免同一读数两处维护。
CREATE TABLE classroom_quiz_activities (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  course_id BIGINT NOT NULL COMMENT '课程ID（courses.id）',
  teacher_id BIGINT NOT NULL COMMENT '发起教师ID（users.id）',
  title VARCHAR(120) NOT NULL COMMENT '活动标题',
  question_ids TEXT NOT NULL COMMENT '题目ID JSON 数组，顺序即展示顺序',
  time_limit_seconds INT NOT NULL DEFAULT 300 COMMENT '限时（秒），学生进入后开始计时',
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
  started_at DATETIME NOT NULL COMMENT '开始时间',
  closed_at DATETIME NULL COMMENT '关闭时间；关闭后才进入成绩方案',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_classroom_quiz_course (course_id, status, started_at) COMMENT '课程列表与成绩聚合'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='随堂练习活动（L1-05）';

CREATE TABLE classroom_quiz_answers (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  activity_id BIGINT NOT NULL COMMENT '活动ID（classroom_quiz_activities.id）',
  student_id BIGINT NOT NULL COMMENT '学生ID（users.id）',
  answers LONGTEXT NOT NULL COMMENT '作答 JSON：questionId -> answer',
  result LONGTEXT NULL COMMENT '逐题判分结果 JSON，供关闭后回看',
  score DECIMAL(8,2) NOT NULL DEFAULT 0 COMMENT '得分（按题目分值合计）',
  full_score DECIMAL(8,2) NOT NULL DEFAULT 0 COMMENT '满分',
  correct_count INT NOT NULL DEFAULT 0 COMMENT '答对题数',
  question_count INT NOT NULL DEFAULT 0 COMMENT '题目总数',
  submitted_at DATETIME NOT NULL COMMENT '提交时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_classroom_quiz_answer (activity_id, student_id) COMMENT '同一活动每人只记一次作答',
  KEY idx_classroom_quiz_answer_student (student_id, activity_id) COMMENT '学生本人成绩聚合',
  CONSTRAINT fk_classroom_quiz_answer_activity FOREIGN KEY (activity_id)
    REFERENCES classroom_quiz_activities(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='随堂练习作答（L1-05）';
