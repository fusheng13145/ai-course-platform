SET FOREIGN_KEY_CHECKS=0;
DROP TABLE IF EXISTS open_api_webhook_deliveries;
DROP TABLE IF EXISTS open_api_keys;
DROP TABLE IF EXISTS open_api_webhooks;
DROP TABLE IF EXISTS tenants;
DROP TABLE IF EXISTS knowledge_graph_candidate_batches;
DROP TABLE IF EXISTS knowledge_graph_candidates;
DROP TABLE IF EXISTS knowledge_graph_versions;
DROP TABLE IF EXISTS ai_scene_thresholds;
DROP TABLE IF EXISTS ai_hint_logs;
DROP TABLE IF EXISTS learning_recommendation_events;
SET FOREIGN_KEY_CHECKS=1;
-- ====================================================================
-- AI 智能课程平台 · 数据库初始化脚本（统一版）
-- ====================================================================
-- 用途：开发环境全量初始化（DROP + CREATE + SEED）
-- 警告：本脚本会删除所有已有数据，仅适用于全新部署！
-- 运行：mysql -u root -p < index.sql
-- 
-- 变更记录：
--   1. 添加 SET NAMES utf8mb4 修复管道模式下 GBK 编码导致的 INSERT 失败
--   2. 合并 db/ 目录下 7 个增量迁移脚本的变化到 CREATE TABLE 定义
--   3. 按外键依赖顺序重排全部建表语句
--   4. 移除冗余的 ALTER TABLE 增量迁移（已在 CREATE TABLE 中体现）
--   5. 统一 DROP 覆盖全部表
--   6. 表数口径修正：注释原写 47 已滞后；2026-10-17 前脚本内实际 CREATE TABLE 为 48 张
--   7. 2026-10-17 回补 V8/V9/V10/V11（DR-61 处置 A）：新增 semesters / ai_call_logs /
--      ai_generation_restrictions 三表，并补齐 users(3) / resources(4) / discussion_posts(4) /
--      ai_chat_sessions(1) 的列与 4 个索引；表数由 48 → 51，与 db/migration 现行schema 对齐
--      护栏：IndexSqlMigrationGuardTest 断言本脚本表集与列集 ⊇ 迁移产物，缺项即构建失败
--   8. 2026-11-05 回补 V12（B-12/P-08 WP1）：新增 schools / colleges / majors / admin_classes
--      四表；users 加 school_id / college_id / major_id / admin_class_id / admin_scope 与 3 索引；
--      role_permissions 加 scope 并把唯一键改为 (role, scope, permission_key)；
--      表数 51 → 55，与 db/migration 现行 schema 对齐
--   9. 2026-11-06 回补 V13（B-12/P-08 WP3）：courses 加 college_id 与索引；
--      新增 course_approval_records 审批流水表；表数 55 → 56
--  10. 2026-12-05 回补 V47：完成态统一到 chapter_item_progress —— 本脚本末尾追加三条历史完成态
--      回填（旧表 task_completions / learning_records / submissions → chapter_item_progress，
--      幂等）。不新增表：V47 不改表结构，旧表保留为只读历史。
--  11. 2026-12-06 回补 V49–V56：tasks 加 allow_late / question_ids；chapter_items 加 time_limit；
--      discussion_posts 加 score / scored_by / scored_at；teaching_classes 加邀请码三列与唯一索引；
--      新增 resource_access_logs / grade_item_changes / classroom_rush_activities /
--      teaching_class_invite_logs 四表；表数 72 → 76
--  12. 2026-12-07 回补 V57：tasks 加 score_visible_at / answer_visible_at（分数/答案公布时间）；
--      回补 V58：tasks 加 pass_score（低于及格分自动退回）；
--      回补 V59：sign_ins 加定位围栏中心点与半径（LOCATION 签到真实校验）；
--      回补 V60：course_groups / course_group_members（课程固定分组，PBL 基础）；
--      回补 V61：group_tasks / group_task_submissions（分组任务，按组提交与评分）
-- ====================================================================

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS ai_course_platform
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

USE ai_course_platform;

-- ====================================================================
-- Phase 1: 删除所有已有表（逆依赖序）
-- ====================================================================
SET FOREIGN_KEY_CHECKS = 0;

DROP TABLE IF EXISTS ai_model_prices;
DROP TABLE IF EXISTS ai_generation_restrictions;
DROP TABLE IF EXISTS ai_call_logs;
DROP TABLE IF EXISTS semesters;
DROP TABLE IF EXISTS grade_item_changes;
DROP TABLE IF EXISTS grade_items;
DROP TABLE IF EXISTS grade_policies;
DROP TABLE IF EXISTS proctor_events;
DROP TABLE IF EXISTS proctor_sessions;
DROP TABLE IF EXISTS discussion_reports;
DROP TABLE IF EXISTS discussion_post_likes;
DROP TABLE IF EXISTS discussion_posts;
DROP TABLE IF EXISTS discussion_topics;
DROP TABLE IF EXISTS classroom_rush_activities;
DROP TABLE IF EXISTS vote_records;
DROP TABLE IF EXISTS votes;
DROP TABLE IF EXISTS sign_in_records;
DROP TABLE IF EXISTS sign_ins;
DROP TABLE IF EXISTS ai_chat_messages;
DROP TABLE IF EXISTS course_corpus_versions;
DROP TABLE IF EXISTS ai_chat_sessions;
DROP TABLE IF EXISTS operation_logs;
DROP TABLE IF EXISTS file_upload_sessions;
DROP TABLE IF EXISTS system_configs;
DROP TABLE IF EXISTS role_permissions;
DROP TABLE IF EXISTS notifications_archive;
DROP TABLE IF EXISTS notification_unread_state;
DROP TABLE IF EXISTS notification_event_outbox;
DROP TABLE IF EXISTS notification_preferences;
DROP TABLE IF EXISTS notifications;
DROP TABLE IF EXISTS video_watch_sessions;
DROP TABLE IF EXISTS video_learning_records;
DROP TABLE IF EXISTS learning_records;
DROP TABLE IF EXISTS notes;
DROP TABLE IF EXISTS learning_path_nodes;
DROP TABLE IF EXISTS learning_paths;
DROP TABLE IF EXISTS intervention_records;
DROP TABLE IF EXISTS classroom_quiz_answers;
DROP TABLE IF EXISTS classroom_quiz_activities;
DROP TABLE IF EXISTS wrong_questions;
DROP TABLE IF EXISTS question_knowledge_points;
DROP TABLE IF EXISTS question_versions;
DROP TABLE IF EXISTS chapter_knowledge_points;
DROP TABLE IF EXISTS knowledge_point_resources;
DROP TABLE IF EXISTS knowledge_point_relations;
DROP TABLE IF EXISTS knowledge_points;
DROP TABLE IF EXISTS exam_sessions;
DROP TABLE IF EXISTS exam_questions;
DROP TABLE IF EXISTS questions;
DROP TABLE IF EXISTS exam_teaching_classes;
DROP TABLE IF EXISTS exam_papers;
DROP TABLE IF EXISTS reminders;
DROP TABLE IF EXISTS plagiarism_matches;
DROP TABLE IF EXISTS plagiarism_checks;
DROP TABLE IF EXISTS submissions;
DROP TABLE IF EXISTS task_completions;
DROP TABLE IF EXISTS task_teaching_classes;
DROP TABLE IF EXISTS tasks;
DROP TABLE IF EXISTS resource_access_logs;
DROP TABLE IF EXISTS resource_versions;
DROP TABLE IF EXISTS resources;
DROP TABLE IF EXISTS teaching_class_invite_logs;
DROP TABLE IF EXISTS teaching_class_admin_classes;
DROP TABLE IF EXISTS teaching_classes;
DROP TABLE IF EXISTS course_group_members;
DROP TABLE IF EXISTS course_groups;
DROP TABLE IF EXISTS group_task_submissions;
DROP TABLE IF EXISTS group_tasks;
DROP TABLE IF EXISTS course_handover_records;
DROP TABLE IF EXISTS course_collaborators;
DROP TABLE IF EXISTS course_approval_records;
DROP TABLE IF EXISTS course_enrollments;
-- V46：章节任务点学习流（先子后父）
DROP TABLE IF EXISTS chapter_annotations;
DROP TABLE IF EXISTS chapter_quiz_attempts;
DROP TABLE IF EXISTS chapter_item_progress;
DROP TABLE IF EXISTS chapter_items;
DROP TABLE IF EXISTS course_chapters;
DROP TABLE IF EXISTS courses;
DROP TABLE IF EXISTS course_definitions;
DROP TABLE IF EXISTS verification_codes;
DROP TABLE IF EXISTS login_logs;
DROP TABLE IF EXISTS user_sessions;
DROP TABLE IF EXISTS admin_classes;
DROP TABLE IF EXISTS majors;
DROP TABLE IF EXISTS colleges;
DROP TABLE IF EXISTS schools;
DROP TABLE IF EXISTS users;
SET FOREIGN_KEY_CHECKS = 1;

-- ====================================================================
-- Phase 2: 创建全部 55 张表（按外键依赖顺序）
-- ====================================================================

-- ── 2.1 用户核心模块 ──

-- users
CREATE TABLE users (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户ID，主键自增',
  email VARCHAR(255) NOT NULL COMMENT '用户邮箱，唯一登录凭证',
  username VARCHAR(100) NOT NULL COMMENT '用户名，唯一登录凭证',
  password VARCHAR(255) NOT NULL COMMENT '加密后的用户密码（BCrypt）',
  full_name VARCHAR(255) NOT NULL COMMENT '用户真实姓名',
  role VARCHAR(20) NOT NULL DEFAULT 'STUDENT' COMMENT '用户角色：ADMIN-管理员，TEACHER-教师，STUDENT-学生',
  is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '账户是否激活：0-禁用，1-启用',
  is_verified TINYINT(1) NOT NULL DEFAULT 0 COMMENT '邮箱是否验证：0-未验证，1-已验证',
  avatar_url VARCHAR(500) NULL COMMENT '用户头像URL',
  phone VARCHAR(20) NULL COMMENT '手机号码',
  gender VARCHAR(16) NULL COMMENT '性别：MALE/FEMALE/OTHER（V30）',
  student_id VARCHAR(50) NULL COMMENT '学号（仅学生）',
  major VARCHAR(100) NULL COMMENT '专业（仅学生）',
  grade VARCHAR(20) NULL COMMENT '年级（仅学生）',
  teacher_id VARCHAR(50) NULL COMMENT '教师工号（仅教师）',
  department VARCHAR(100) NULL COMMENT '所属院系（仅教师）',
  title VARCHAR(50) NULL COMMENT '职称（仅教师）',
  bio TEXT NULL COMMENT '个人简介',
  notification_settings JSON NULL COMMENT '通知设置，JSON格式存储',
  failed_login_attempts INT NOT NULL DEFAULT 0 COMMENT '登录失败次数，用于账户锁定',
  locked_until DATETIME NULL COMMENT '账户锁定截止时间',
  ban_reason VARCHAR(255) NULL COMMENT '封禁原因（经内容审核封禁时写入）',
  banned_at DATETIME NULL COMMENT '封禁时间',
  banned_by BIGINT NULL COMMENT '执行封禁的管理员ID',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0正常/1已删除（V31）',
  register_ip VARCHAR(50) NULL COMMENT '注册IP地址',
  last_login DATETIME NULL COMMENT '最后登录时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_users_email (email) COMMENT '邮箱唯一索引',
  UNIQUE KEY uk_users_username (username) COMMENT '用户名唯一索引',
  KEY idx_users_role (role) COMMENT '角色索引，用于按角色查询',
  KEY idx_users_banned (banned_at) COMMENT '封禁记录按时间检索（V11 同步）',
  school_id BIGINT NULL COMMENT '学校ID（V12，过渡期可空）',
  college_id BIGINT NULL COMMENT '学院ID（V12，过渡期可空）',
  major_id BIGINT NULL COMMENT '专业ID（V12，过渡期可空）',
  admin_class_id BIGINT NULL COMMENT '行政班ID，唯一归属来源（V29 收敛）',
  admin_scope VARCHAR(16) NULL COMMENT '管理员作用域 SCHOOL/COLLEGE，仅 ADMIN 使用（V12）',
  KEY idx_users_college (college_id) COMMENT '学院索引（V12）',
  KEY idx_users_admin_class (admin_class_id) COMMENT '行政班索引（V12）',
  KEY idx_users_admin_scope (admin_scope, college_id) COMMENT '管理员作用域索引（V12）',
  CONSTRAINT ck_users_gender CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'OTHER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';;

-- ── 2.1.1 组织架构模块（V12 / B-12-P-08 WP1） ──

-- schools
CREATE TABLE schools (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '学校ID，主键自增',
  code VARCHAR(32) NOT NULL COMMENT '学校编码',
  name VARCHAR(128) NOT NULL COMMENT '学校名称',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE-启用，ARCHIVED-归档',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_schools_code (code) COMMENT '学校编码唯一索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学校根（单校部署，一行）';

-- colleges
CREATE TABLE colleges (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '学院ID，主键自增',
  school_id BIGINT NOT NULL COMMENT '所属学校ID，关联schools表',
  code VARCHAR(32) NOT NULL COMMENT '学院编码（校内唯一）',
  name VARCHAR(128) NOT NULL COMMENT '学院名称',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE-启用，ARCHIVED-归档',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_colleges_school_code (school_id, code) COMMENT '学校-学院编码唯一索引',
  KEY idx_colleges_school (school_id) COMMENT '学校索引',
  CONSTRAINT fk_colleges_school FOREIGN KEY (school_id) REFERENCES schools(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学院';

-- majors
CREATE TABLE majors (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '专业ID，主键自增',
  college_id BIGINT NOT NULL COMMENT '所属学院ID，关联colleges表',
  code VARCHAR(32) NOT NULL COMMENT '专业编码（院内唯一）',
  name VARCHAR(128) NOT NULL COMMENT '专业名称',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE-启用，ARCHIVED-归档',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_majors_college_code (college_id, code) COMMENT '学院-专业编码唯一索引',
  KEY idx_majors_college (college_id) COMMENT '学院索引',
  CONSTRAINT fk_majors_college FOREIGN KEY (college_id) REFERENCES colleges(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='专业';

-- admin_classes
CREATE TABLE admin_classes (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '行政班ID，主键自增',
  school_id BIGINT NOT NULL COMMENT '所属学校ID，关联schools表',
  college_id BIGINT NOT NULL COMMENT '所属学院ID，关联colleges表',
  major_id BIGINT NOT NULL COMMENT '所属专业ID，关联majors表',
  name VARCHAR(100) NOT NULL COMMENT '行政班名称，如：计科 2301',
  code VARCHAR(50) NOT NULL COMMENT '行政班编号',
  grade_year VARCHAR(16) NULL COMMENT '年级，如 2023',
  advisor_teacher_id BIGINT NULL COMMENT '班主任（教师职责，不是登录角色），关联users表',
  student_count INT NOT NULL DEFAULT 0 COMMENT '当前学生人数',
  max_students INT NULL COMMENT '最大容纳人数',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE-启用，ARCHIVED-归档（归档不删学生历史）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_admin_classes_school_code (school_id, code) COMMENT '学校-行政班编号唯一索引',
  KEY idx_admin_classes_college (college_id) COMMENT '学院索引',
  KEY idx_admin_classes_major (major_id) COMMENT '专业索引',
  KEY idx_admin_classes_advisor (advisor_teacher_id) COMMENT '班主任索引',
  CONSTRAINT fk_admin_classes_school FOREIGN KEY (school_id) REFERENCES schools(id) ON DELETE RESTRICT,
  CONSTRAINT fk_admin_classes_college FOREIGN KEY (college_id) REFERENCES colleges(id) ON DELETE RESTRICT,
  CONSTRAINT fk_admin_classes_major FOREIGN KEY (major_id) REFERENCES majors(id) ON DELETE RESTRICT,
  CONSTRAINT fk_admin_classes_advisor FOREIGN KEY (advisor_teacher_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='行政班：学生归属与班主任工作对象，不绑定课程';

-- ── 2.2 班级管理模块 ──

-- user_sessions
CREATE TABLE user_sessions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '会话ID，主键自增',
  user_id BIGINT NOT NULL COMMENT '用户ID，关联users表',
  session_token VARCHAR(500) NOT NULL COMMENT '访问令牌（JWT）',
  refresh_token VARCHAR(500) NULL COMMENT '刷新令牌',
  device_name VARCHAR(200) NULL COMMENT '设备名称',
  browser VARCHAR(100) NULL COMMENT '浏览器信息',
  operating_system VARCHAR(100) NULL COMMENT '操作系统信息',
  ip_address VARCHAR(50) NULL COMMENT '登录IP地址',
  location VARCHAR(200) NULL COMMENT '登录地理位置',
  user_agent VARCHAR(500) NULL COMMENT '完整User-Agent字符串',
  is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '会话是否有效：0-失效，1-有效',
  is_current TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否为当前会话：0-否，1-是',
  login_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登录时间',
  last_activity DATETIME NULL COMMENT '最后活动时间',
  expires_at DATETIME NOT NULL COMMENT '会话过期时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_user_sessions_user_id (user_id) COMMENT '用户ID索引，用于查询用户所有会话',
  KEY idx_user_sessions_token (session_token(191)) COMMENT '访问令牌索引（前缀索引，避免超长索引）',
  CONSTRAINT fk_user_sessions_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户会话表';;

-- login_logs
CREATE TABLE login_logs (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '日志ID，主键自增',
  user_id BIGINT NULL COMMENT '用户ID（登录成功时不为空）',
  username VARCHAR(100) NULL COMMENT '尝试登录的用户名',
  login_status VARCHAR(20) NOT NULL COMMENT '登录状态：SUCCESS-成功，FAILURE-失败',
  ip_address VARCHAR(50) NULL COMMENT '登录IP地址',
  location VARCHAR(200) NULL COMMENT '登录地理位置',
  device_name VARCHAR(200) NULL COMMENT '设备名称',
  browser VARCHAR(100) NULL COMMENT '浏览器信息',
  operating_system VARCHAR(100) NULL COMMENT '操作系统信息',
  user_agent VARCHAR(500) NULL COMMENT '完整User-Agent字符串',
  failure_reason VARCHAR(500) NULL COMMENT '登录失败原因',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登录时间',
  PRIMARY KEY (id),
  KEY idx_login_logs_user_id (user_id) COMMENT '用户ID索引，用于查询用户登录历史',
  KEY idx_login_logs_created_at (created_at) COMMENT '创建时间索引，用于按时间范围查询'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='登录日志表';;

-- verification_codes
CREATE TABLE verification_codes (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '验证码ID，主键自增',
  email VARCHAR(255) NULL COMMENT '邮箱（邮箱验证码时不为空）',
  phone VARCHAR(20) NULL COMMENT '手机号（手机验证码时不为空）',
  code VARCHAR(10) NOT NULL COMMENT '验证码内容',
  type VARCHAR(30) NOT NULL COMMENT '验证码类型：REGISTER-注册，LOGIN-登录，RESET_PASSWORD-重置密码',
  used TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已使用：0-未使用，1-已使用',
  expires_at DATETIME NOT NULL COMMENT '验证码过期时间',
  ip_address VARCHAR(50) NULL COMMENT '发送验证码的IP地址',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_verification_codes_email (email) COMMENT '邮箱索引，用于查询邮箱验证码',
  KEY idx_verification_codes_phone (phone) COMMENT '手机号索引，用于查询手机验证码',
  KEY idx_verification_codes_expires_at (expires_at) COMMENT '过期时间索引，用于清理过期验证码'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='验证码表';;

-- ── 2.3 课程管理模块 ──

-- course_definitions（V28：课程库/稳定定义层）
CREATE TABLE course_definitions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '课程定义ID，主键自增',
  code VARCHAR(50) NOT NULL COMMENT '课程编号，跨学期稳定且唯一',
  name VARCHAR(255) NOT NULL COMMENT '课程名称',
  description TEXT NULL COMMENT '课程简介',
  credits DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '学分',
  hours INT NULL COMMENT '学时',
  nature VARCHAR(20) NOT NULL DEFAULT '选修' COMMENT '课程性质：必修/选修/公选',
  college_id BIGINT NULL COMMENT '所属学院ID，关联colleges表',
  category VARCHAR(50) NULL COMMENT '课程分类',
  difficulty VARCHAR(20) NULL COMMENT '课程难度',
  prerequisite VARCHAR(500) NULL COMMENT '先修要求',
  cover_image VARCHAR(500) NULL COMMENT '封面图片URL',
  syllabus_url VARCHAR(500) NULL COMMENT '课程大纲URL',
  tags JSON NULL COMMENT '课程标签，JSON数组',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE-可用，INACTIVE-停用',
  created_by BIGINT NULL COMMENT '创建人ID，关联users表',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_course_definitions_code (code) COMMENT '课程编号全库唯一',
  KEY idx_course_definitions_college (college_id) COMMENT '按学院查询课程库',
  KEY idx_course_definitions_status (status) COMMENT '按状态查询课程库',
  CONSTRAINT fk_course_definitions_college FOREIGN KEY (college_id) REFERENCES colleges(id) ON DELETE SET NULL,
  CONSTRAINT fk_course_definitions_creator FOREIGN KEY (created_by) REFERENCES users(id) ON DELETE SET NULL,
    visibility VARCHAR(16) NOT NULL DEFAULT 'COLLEGE'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程库：跨学期稳定的课程定义';;

-- courses（V28 起为开课任务/offering）
CREATE TABLE courses (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '课程ID，主键自增',
  name VARCHAR(255) NOT NULL COMMENT '课程名称',
  code VARCHAR(50) NOT NULL COMMENT '课程编号，唯一标识',
  description TEXT NULL COMMENT '课程详细描述',
  credits DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '课程学分',
  teacher_id BIGINT NOT NULL COMMENT '授课教师ID，关联users表',
  college_id BIGINT NULL COMMENT '课程所属学院ID，V13 按负责人学院回填（过渡期可空）',
  semester VARCHAR(50) NULL COMMENT '学期',
  year INT NULL COMMENT '学年',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '课程状态（大写）：ACTIVE-启用，INACTIVE-停用',
  approval_status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '审批状态：PENDING-待审批，APPROVED-已通过，REJECTED-已拒绝',
  approval_time DATETIME NULL COMMENT '审批时间',
  approved_by BIGINT NULL COMMENT '审批人ID，关联users表',
  approval_comment VARCHAR(500) NULL COMMENT '审批意见',
  enrollment_type VARCHAR(30) NOT NULL DEFAULT 'FREE' COMMENT '选课类型：FREE-自由选课，APPROVAL-需审批',
  max_students INT NOT NULL DEFAULT 100 COMMENT '最大选课人数',
  is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否有效：0-无效，1-有效',
  category VARCHAR(50) NULL COMMENT '课程分类',
  difficulty VARCHAR(20) NULL COMMENT '课程难度：入门-简单-中等-困难-专家',
  price DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '课程价格（付费课程）',
  tags JSON NULL COMMENT '课程标签，JSON数组格式',
  start_date DATETIME NULL COMMENT '课程开始日期',
  end_date DATETIME NULL COMMENT '课程结束日期',
  cover_image VARCHAR(500) NULL COMMENT '课程封面图片URL',
  syllabus_url VARCHAR(500) NULL COMMENT '课程大纲URL',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  semester_id BIGINT NOT NULL COMMENT '所属学期（4A）：创建时解析 ACTIVE 学期，编号学期内唯一（V17）',
  question_practice_enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '学生题库刷题开关：0-关闭 1-开放（V23）',
  definition_id BIGINT NULL COMMENT '课程库定义ID，关联course_definitions表（V28）',
  planned_sections INT NOT NULL DEFAULT 1 COMMENT '计划教学班数；审批通过后按此生成教学班占位（V28）',
  completed_at DATETIME NULL COMMENT '结课/归档时间（V28）',
  sequential_unlock TINYINT(1) NOT NULL DEFAULT 0 COMMENT '章节顺序解锁开关：0-关闭 1-开启（V64）',
  prerequisite_mode VARCHAR(16) NOT NULL DEFAULT 'WARN' COMMENT '图谱先修约束：OFF-关闭 WARN-仅提示 LOCK-未掌握禁止进入学习上下文（V71）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_courses_semester_definition (semester_id, definition_id) COMMENT '同一学期同一课程定义只允许一个开课任务（V28）',
  KEY idx_courses_teacher_id (teacher_id) COMMENT '教师ID索引，用于查询教师教授的课程',
  KEY idx_courses_status (status) COMMENT '课程状态索引',
  KEY idx_courses_approval_status (approval_status) COMMENT '审批状态索引',
  KEY idx_courses_college (college_id) COMMENT '课程学院索引（V13）',
  KEY idx_courses_definition (definition_id) COMMENT '课程库历史开课索引（V28）',
  CONSTRAINT fk_courses_teacher FOREIGN KEY (teacher_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT fk_courses_definition FOREIGN KEY (definition_id) REFERENCES course_definitions(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程表（V28 起为开课任务/offering）';;

-- course_approval_records（V13 / WP3 审批流水）
CREATE TABLE course_approval_records (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '流水ID，主键自增',
  course_id BIGINT NOT NULL COMMENT '课程ID，关联courses表',
  operator_id BIGINT NULL COMMENT '操作人ID，关联users表',
  action VARCHAR(16) NOT NULL COMMENT '动作：SUBMIT/APPROVE/REJECT/RESUBMIT',
  from_status VARCHAR(20) NULL COMMENT '变更前审批状态，首次提交为NULL',
  to_status VARCHAR(20) NOT NULL COMMENT '变更后审批状态',
  comment VARCHAR(500) NULL COMMENT '审批意见/驳回原因',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_course_approval_records_course (course_id, created_at) COMMENT '课程-时间索引，用于按课程查流水',
  KEY idx_course_approval_records_operator (operator_id) COMMENT '操作人索引',
  CONSTRAINT fk_course_approval_records_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_course_approval_records_operator FOREIGN KEY (operator_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程审批流水，只增不改';;

-- course_collaborators（V80，SC-09 课程协作：可编辑课程内容，不享有负责人治理权）
CREATE TABLE course_collaborators (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  course_id BIGINT NOT NULL COMMENT '课程ID',
  user_id BIGINT NOT NULL COMMENT '协作者用户ID（仅教师账号）',
  granted_by BIGINT NULL COMMENT '授予人（课程负责人/管理员）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '授权时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_course_collaborators_course_user (course_id, user_id) COMMENT '课程-协作者唯一',
  KEY idx_course_collaborators_user (user_id) COMMENT '按协作者反查课程',
  CONSTRAINT fk_course_collaborators_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_course_collaborators_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_course_collaborators_grantor FOREIGN KEY (granted_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程协作者（可编辑课程内容，不享有负责人治理权）';;

-- course_handover_records（V80，SC-09 负责人移交流水）
CREATE TABLE course_handover_records (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  course_id BIGINT NOT NULL COMMENT '课程ID',
  from_teacher_id BIGINT NOT NULL COMMENT '移交前负责人',
  to_teacher_id BIGINT NOT NULL COMMENT '移交后负责人',
  reason VARCHAR(500) NULL COMMENT '移交原因',
  transferred_classes INT NOT NULL DEFAULT 0 COMMENT '随移交给新负责人的教学班数量',
  operator_id BIGINT NULL COMMENT '操作人（负责人本人或管理员）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '移交时间',
  PRIMARY KEY (id),
  KEY idx_course_handover_course (course_id, created_at) COMMENT '按课程查移交历史',
  KEY idx_course_handover_to (to_teacher_id) COMMENT '按新负责人反查',
  CONSTRAINT fk_course_handover_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_course_handover_from FOREIGN KEY (from_teacher_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT fk_course_handover_to FOREIGN KEY (to_teacher_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT fk_course_handover_operator FOREIGN KEY (operator_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程负责人移交流水，只增不改';;

-- teaching_classes（V14 / WP4 教学班）
CREATE TABLE teaching_classes (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '教学班ID，主键自增',
  course_id BIGINT NOT NULL COMMENT '所属课程ID，关联courses表',
  name VARCHAR(120) NOT NULL COMMENT '教学班名称，如：Python程序设计 默认教学班',
  code VARCHAR(50) NULL COMMENT '教学班编号（可选）',
  lead_teacher_id BIGINT NOT NULL COMMENT '唯一主讲教师，关联users表',
  capacity INT NULL COMMENT '容量；NULL 表示不限制',
  invite_code VARCHAR(32) NULL COMMENT '教学班邀请码；NULL 表示未生成（V55）',
  invite_expires_at DATETIME NULL COMMENT '邀请码失效时间；NULL 表示未生成（V55）',
  invite_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '邀请码开关：1 启用，0 停用（V55）',
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ACTIVE/CLOSED',
  created_by BIGINT NULL COMMENT '创建人ID，关联users表',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_teaching_classes_course_name (course_id, name) COMMENT '课程-教学班名称唯一索引',
  UNIQUE KEY uk_teaching_classes_invite_code (invite_code) COMMENT '邀请码唯一（V55；NULL 可重复）',
  KEY idx_teaching_classes_course (course_id) COMMENT '课程索引',
  KEY idx_teaching_classes_lead (lead_teacher_id) COMMENT '主讲教师索引',
  KEY idx_teaching_classes_status (status) COMMENT '状态索引',
  CONSTRAINT fk_teaching_classes_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_teaching_classes_lead FOREIGN KEY (lead_teacher_id) REFERENCES users(id) ON DELETE RESTRICT,
  CONSTRAINT fk_teaching_classes_creator FOREIGN KEY (created_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学班：课程下的开课单元，一个主讲';;

-- teaching_class_admin_classes（V14 / WP4 教学班—行政班来源）
CREATE TABLE teaching_class_admin_classes (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  teaching_class_id BIGINT NOT NULL COMMENT '教学班ID，关联teaching_classes表',
  admin_class_id BIGINT NOT NULL COMMENT '来源行政班ID，关联admin_classes表',
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/REMOVED',
  imported_by BIGINT NULL COMMENT '导入人ID，关联users表',
  imported_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '导入时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_tc_admin_class (teaching_class_id, admin_class_id) COMMENT '教学班-行政班唯一索引',
  KEY idx_tc_admin_class_admin (admin_class_id) COMMENT '行政班索引',
  CONSTRAINT fk_tc_admin_class_tc FOREIGN KEY (teaching_class_id) REFERENCES teaching_classes(id) ON DELETE CASCADE,
  CONSTRAINT fk_tc_admin_class_admin FOREIGN KEY (admin_class_id) REFERENCES admin_classes(id) ON DELETE RESTRICT,
  CONSTRAINT fk_tc_admin_class_imported_by FOREIGN KEY (imported_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学班—行政班来源关系；一个教学班可来自多个行政班';;

-- teaching_class_invite_logs（V55：邀请码生成/停用/使用留痕）
CREATE TABLE teaching_class_invite_logs (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  teaching_class_id BIGINT NOT NULL COMMENT '教学班ID',
  invite_code VARCHAR(32) NOT NULL COMMENT '当次使用的邀请码',
  action VARCHAR(16) NOT NULL COMMENT '动作：GENERATE/REVOKE/JOIN',
  operator_id BIGINT NULL COMMENT '生成/停用的教师ID',
  student_id BIGINT NULL COMMENT '按码加入的学生ID',
  ip VARCHAR(64) NULL COMMENT '按码加入时的客户端IP',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
  PRIMARY KEY (id),
  KEY idx_tcil_class_time (teaching_class_id, created_at) COMMENT '教学班-时间索引',
  KEY idx_tcil_code (invite_code) COMMENT '邀请码索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学班邀请码操作与使用留痕';;

-- course_groups（V60）
CREATE TABLE course_groups (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    course_id BIGINT NOT NULL COMMENT '课程ID（courses.id）',
    name VARCHAR(80) NOT NULL COMMENT '分组名称',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '排序（越小越前）',
    created_by BIGINT NULL COMMENT '创建教师ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_course_groups_course_name (course_id, name) COMMENT '同课程内组名唯一',
    KEY idx_course_groups_course (course_id, sort_order) COMMENT '按课程取组',
    leader_id BIGINT NULL,
    teaching_class_id BIGINT NULL,
    max_members INT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程固定分组';;

-- course_group_members（V60）
CREATE TABLE course_group_members (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    group_id BIGINT NOT NULL COMMENT '分组ID（course_groups.id）',
    course_id BIGINT NOT NULL COMMENT '课程ID（冗余，用于同课程唯一约束）',
    student_id BIGINT NOT NULL COMMENT '学生用户ID（users.id）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_cgm_group_student (group_id, student_id) COMMENT '组内学生唯一',
    UNIQUE KEY uk_cgm_course_student (course_id, student_id) COMMENT '同课程一个学生只进一个组',
    KEY idx_cgm_group (group_id) COMMENT '按组取成员',
    KEY idx_cgm_course (course_id) COMMENT '按课程取成员'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程分组学生';;

-- group_tasks（V61）
CREATE TABLE group_tasks (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    course_id BIGINT NOT NULL COMMENT '课程ID（courses.id）',
    title VARCHAR(200) NOT NULL COMMENT '任务标题',
    description TEXT NULL COMMENT '任务说明',
    due_at DATETIME NULL COMMENT '截止时间（NULL=不设截止）',
    max_score DECIMAL(6,2) NOT NULL DEFAULT 100.00 COMMENT '满分',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/CLOSED',
    created_by BIGINT NULL COMMENT '创建教师ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_group_tasks_course (course_id, status, created_at) COMMENT '按课程取任务'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程分组任务';;

-- group_task_submissions（V61）
CREATE TABLE group_task_submissions (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_id BIGINT NOT NULL COMMENT '分组任务ID（group_tasks.id）',
    course_id BIGINT NOT NULL COMMENT '课程ID（冗余，便于权限与统计）',
    group_id BIGINT NOT NULL COMMENT '分组ID（course_groups.id）',
    content TEXT NULL COMMENT '组内协作成果（在线文本）',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SUBMITTED/GRADED',
    score DECIMAL(6,2) NULL COMMENT '组得分',
    feedback TEXT NULL COMMENT '教师评语',
    submitted_by BIGINT NULL COMMENT '最后提交人用户ID',
    submitted_at DATETIME NULL COMMENT '最后提交时间',
    graded_by BIGINT NULL COMMENT '评分教师ID',
    graded_at DATETIME NULL COMMENT '评分时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_gts_task_group (task_id, group_id) COMMENT '一个组每个任务一份提交',
    KEY idx_gts_task_status (task_id, status) COMMENT '按任务统计提交',
    KEY idx_gts_course_group (course_id, group_id) COMMENT '按课程/组取提交',
    attachment_urls JSON NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='分组任务提交';;

-- knowledge_point_resources（V62）
CREATE TABLE knowledge_point_resources (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    knowledge_point_id BIGINT NOT NULL COMMENT '知识点ID（knowledge_points.id）',
    resource_id BIGINT NOT NULL COMMENT '资源ID（resources.id）',
    created_by BIGINT NULL COMMENT '绑定教师ID（users.id）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_kpr_point_resource (knowledge_point_id, resource_id) COMMENT '同一点同一资源只挂一次',
    KEY idx_kpr_resource (resource_id) COMMENT '按资源反查挂接知识点'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识点资源挂接';;

-- course_chapters
CREATE TABLE course_chapters (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '章节ID，主键自增',
  course_id BIGINT NOT NULL COMMENT '课程ID，关联courses表',
  parent_id BIGINT NULL COMMENT '父章节ID，关联自身表（顶级章节为NULL）',
  title VARCHAR(255) NOT NULL COMMENT '章节标题',
  content TEXT NULL COMMENT '章节内容',
  order_index INT NOT NULL DEFAULT 0 COMMENT '排序序号',
  duration INT NULL COMMENT '预计学习时长（分钟）',
  is_published TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已发布：0-未发布，1-已发布',
  unlock_exempt TINYINT(1) NOT NULL DEFAULT 0 COMMENT '顺序解锁下本章是否免锁：0-否 1-是（V64）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_course_chapters_course_id (course_id) COMMENT '课程ID索引，用于查询课程所有章节',
  KEY idx_course_chapters_parent_id (parent_id) COMMENT '父章节ID索引，用于查询子章节',
  CONSTRAINT fk_course_chapters_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_course_chapters_parent FOREIGN KEY (parent_id) REFERENCES course_chapters(id) ON DELETE CASCADE,
    unlock_mode VARCHAR(16) NULL,
    unlock_threshold DECIMAL(5,2) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程章节表';;

-- course_enrollments
CREATE TABLE course_enrollments (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '选课ID，主键自增',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
  course_id BIGINT NOT NULL COMMENT '课程ID，关联courses表',
  teaching_class_id BIGINT NOT NULL COMMENT '教学班ID，关联teaching_classes表（V14 回填，V17 收紧 NOT NULL）',
  source VARCHAR(32) NULL COMMENT '来源：ADMIN_CLASS_IMPORT/SELF_ENROLL/LEGACY',
  source_admin_class_id BIGINT NULL COMMENT '来源行政班ID，关联admin_classes表',
  approval_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED' COMMENT '选课审批状态：PENDING-待审批，APPROVED-已通过，REJECTED-已拒绝',
  approval_time DATETIME NULL COMMENT '审批时间',
  approved_by BIGINT NULL COMMENT '审批人ID，关联users表',
  approval_comment VARCHAR(500) NULL COMMENT '审批意见',
  is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '选课是否有效：0-已退课，1-有效',
  final_score DECIMAL(5,2) NULL COMMENT '最终成绩',
  attendance_score DECIMAL(5,2) NULL COMMENT '平时成绩',
  assignment_score DECIMAL(5,2) NULL COMMENT '作业成绩',
  exam_score DECIMAL(5,2) NULL COMMENT '考试成绩',
  progress DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '学习进度（百分比）',
  total_study_time INT NOT NULL DEFAULT 0 COMMENT '总学习时长（秒）',
  enrolled_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '选课时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_course_enrollments_student_course (student_id, course_id) COMMENT '学生-课程唯一索引，防止重复选课',
  KEY idx_course_enrollments_course_id (course_id) COMMENT '课程ID索引，用于查询课程选课学生',
  KEY idx_enrollments_class_status (teaching_class_id, approval_status, is_active) COMMENT '教学班-审批状态索引（V14）',
  CONSTRAINT fk_course_enrollments_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_course_enrollments_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程选课表';;

-- resources
CREATE TABLE resources (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '资源ID，主键自增',
  file_name VARCHAR(255) NOT NULL COMMENT '文件名称',
  file_type VARCHAR(100) NULL COMMENT '文件类型：video-视频，document-文档，image-图片，other-其他（V20 扩容对齐 MIME 白名单）',
  url VARCHAR(500) NOT NULL COMMENT '资源访问URL',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  chapter_id BIGINT NULL COMMENT '章节ID，关联course_chapters表',
  teaching_class_id BIGINT NULL COMMENT '教学班ID：NULL-课程全体学生可见；非NULL-仅该教学班在册学生可见（V76）',
  uploader_id BIGINT NULL COMMENT '上传者ID，关联users表',
  upload_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  description TEXT NULL COMMENT '资源描述',
  visible_to_all TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否对所有学生可见：0-仅教师可见（默认），1-所有学生可见',
  moderation_status VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT '审核状态：NORMAL-正常；HIDDEN-已隐藏（读路径过滤，可恢复）',
  lifecycle_status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED' COMMENT '语料生命周期：PUBLISHED-已发布（进入候选集）；ARCHIVED-已归档；OFFLINE-已下线（归档/下线不参与检索）',
  moderation_reason VARCHAR(255) NULL COMMENT '审核原因（管理员填写）',
  moderated_at DATETIME NULL COMMENT '最近一次审核时间',
  moderated_by BIGINT NULL COMMENT '最近一次审核管理员ID',
  PRIMARY KEY (id),
  KEY idx_resources_course_id (course_id) COMMENT '课程ID索引，用于查询课程所有资源',
  KEY idx_resources_chapter_id (chapter_id) COMMENT '章节ID索引，用于查询章节所有资源',
  KEY idx_resources_teaching_class (teaching_class_id) COMMENT '教学班可见范围检索（V76 同步）',
  KEY idx_resources_moderation (moderation_status) COMMENT '内容审核名单检索（V11 同步）',
  KEY idx_resources_lifecycle (lifecycle_status) COMMENT '语料生命周期检索（V75 同步）',
  CONSTRAINT fk_resources_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_resources_chapter FOREIGN KEY (chapter_id) REFERENCES course_chapters(id) ON DELETE SET NULL,
  CONSTRAINT fk_resources_teaching_class FOREIGN KEY (teaching_class_id) REFERENCES teaching_classes(id) ON DELETE RESTRICT,
  CONSTRAINT fk_resources_uploader FOREIGN KEY (uploader_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学资源表';;

-- resource_versions
CREATE TABLE resource_versions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '版本ID，主键自增',
  resource_id BIGINT NOT NULL COMMENT '资源ID，关联resources表',
  version_number INT NOT NULL COMMENT '版本号（从1开始递增）',
  file_name VARCHAR(255) NOT NULL COMMENT '文件名称',
  file_type VARCHAR(100) NULL COMMENT '文件类型（V20 扩容对齐 MIME 白名单）',
  url VARCHAR(500) NOT NULL COMMENT '资源访问URL',
  description TEXT NULL COMMENT '版本更新说明',
  file_size BIGINT NULL COMMENT '文件大小（字节）',
  uploader_id BIGINT NULL COMMENT '上传者ID，关联users表',
  is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否为当前版本：0-历史版本，1-当前版本',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_resource_versions_resource_version (resource_id, version_number) COMMENT '资源-版本号唯一索引',
  CONSTRAINT fk_resource_versions_resource FOREIGN KEY (resource_id) REFERENCES resources(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='资源版本表';;

-- resource_access_logs（V52：课程资料访问留痕；只追加，不改 resources）
CREATE TABLE resource_access_logs (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  resource_id BIGINT NOT NULL COMMENT '资源ID',
  course_id BIGINT NULL COMMENT '课程ID（冗余，便于按课程聚合）',
  user_id BIGINT NULL COMMENT '访问人ID；匿名或系统任务为 NULL',
  action VARCHAR(16) NOT NULL COMMENT '动作：VIEW 预览 / DOWNLOAD 下载',
  created_at DATETIME NOT NULL COMMENT '发生时间',
  PRIMARY KEY (id),
  KEY idx_ral_course_action (course_id, action) COMMENT '课程-动作聚合索引',
  KEY idx_ral_resource (resource_id) COMMENT '资源索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程资料访问日志';;

-- ── 2.4 作业与任务模块 ──

-- tasks
CREATE TABLE tasks (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '任务ID，主键自增',
  title VARCHAR(255) NOT NULL COMMENT '任务标题',
  description TEXT NULL COMMENT '任务描述',
  task_type VARCHAR(50) NOT NULL COMMENT '任务类型：assignment-作业，quiz-测验，project-项目',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  creator_id BIGINT NULL COMMENT '创建者ID，关联users表',
  chapter_id BIGINT NULL COMMENT '关联章节ID，用于章节任务点绑定',
  due_date DATETIME NULL COMMENT '截止日期',
  max_score DECIMAL(5,2) NOT NULL DEFAULT 100 COMMENT '满分',
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '任务状态（大写）：DRAFT-草稿，PUBLISHED-已发布，CLOSED-已关闭',
  visibility VARCHAR(16) NOT NULL DEFAULT 'COURSE' COMMENT '可见范围：COURSE-课程全部教学班，CLASSES-仅目标教学班',
  is_published TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已发布：0-未发布，1-已发布',
  submission_format VARCHAR(100) NULL COMMENT '提交格式：text-文本，file-文件，both-两者均可',
  requirements TEXT NULL COMMENT '详细要求',
  attachment_url VARCHAR(500) NULL COMMENT '任务附件URL',
  start_date DATETIME NULL COMMENT '开始日期',
  late_penalty_per_day DECIMAL(5,2) NULL DEFAULT 10.00 COMMENT '逾期每天扣分比例(%)：可配逾期策略，替代硬编码10%/天；NULL表示用默认10%',
  allow_late TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否允许逾期提交：1-允许（默认），0-截止后拒收（V49）',
  score_visible_at DATETIME NULL COMMENT '分数公布时间；NULL=批改后立即可见（V57）',
  answer_visible_at DATETIME NULL COMMENT '答案与解析公布时间；NULL=提交后立即可见（V57）',
  pass_score DECIMAL(6,2) NULL COMMENT '及格分；NULL=不自动打回，低于该分自动退回（V58）',
  question_ids JSON NULL COMMENT '题目ID有序数组（与 chapter_items.question_ids 同构；空=纯文本作业，V56）',
  max_submissions INT NULL DEFAULT 0 COMMENT '最大提交次数：0或不设表示不限；>0时超过即禁止再提交',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_tasks_course_id (course_id) COMMENT '课程ID索引，用于查询课程所有任务',
  KEY idx_tasks_creator_id (creator_id) COMMENT '创建者ID索引',
  KEY idx_tasks_chapter_id (chapter_id) COMMENT '章节ID索引，用于查询章节下任务点',
  CONSTRAINT fk_tasks_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_tasks_creator FOREIGN KEY (creator_id) REFERENCES users(id) ON DELETE SET NULL,
  CONSTRAINT fk_tasks_chapter FOREIGN KEY (chapter_id) REFERENCES course_chapters(id) ON DELETE SET NULL,
    group_mode VARCHAR(16) NOT NULL DEFAULT 'INDIVIDUAL',
    group_id BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务表';;

-- task_teaching_classes（V15：visibility=CLASSES 时的目标教学班）
CREATE TABLE task_teaching_classes (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  task_id BIGINT NOT NULL COMMENT '任务ID，关联tasks表',
  teaching_class_id BIGINT NOT NULL COMMENT '目标教学班ID，关联teaching_classes表',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_task_teaching_class (task_id, teaching_class_id) COMMENT '任务-教学班唯一索引',
  KEY idx_task_teaching_class_tc (teaching_class_id) COMMENT '教学班索引',
  CONSTRAINT fk_task_teaching_class_task FOREIGN KEY (task_id) REFERENCES tasks(id) ON DELETE CASCADE,
  CONSTRAINT fk_task_teaching_class_tc FOREIGN KEY (teaching_class_id) REFERENCES teaching_classes(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务目标教学班：visibility=CLASSES 时的可见/可做范围';;

-- task_completions
CREATE TABLE task_completions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '完成记录ID，主键自增',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
  task_id BIGINT NOT NULL COMMENT '任务ID，关联tasks表',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  chapter_id BIGINT NULL COMMENT '章节ID，关联course_chapters表',
  task_type VARCHAR(32) NULL COMMENT '任务类型（与tasks.task_type对齐）',
  completion_type VARCHAR(32) NULL COMMENT '完成方式：VIDEO/DOC/READING/QUIZ/ASSIGNMENT',
  watched_duration INT NULL COMMENT '视频已观看时长（秒，累计）',
  last_position INT NULL COMMENT '视频最近播放位置（秒）',
  total_duration INT NULL COMMENT '视频总时长（秒）',
  score DECIMAL(10,2) NULL COMMENT '测验得分',
  completed TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已完成：0-否，1-是',
  completed_at DATETIME NULL COMMENT '完成时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  teaching_class_id BIGINT NULL COMMENT '教学班快照（WP7/V16）：写入时按成员关系解析，转班不漂移',
  PRIMARY KEY (id),
  UNIQUE KEY uk_task_completion (student_id, task_id) COMMENT '学生-任务唯一，避免重复记录',
  KEY idx_tc_course (course_id) COMMENT '课程索引',
  KEY idx_tc_chapter (chapter_id) COMMENT '章节索引',
  KEY idx_tc_student_course (student_id, course_id) COMMENT '学生-课程联合索引：课程进度聚合与学习中心查询'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务点完成记录表';;

-- submissions
CREATE TABLE submissions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '提交ID，主键自增',
  task_id BIGINT NOT NULL COMMENT '任务ID，关联tasks表',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
  content TEXT NULL COMMENT '提交的文本内容',
  file_urls JSON NULL COMMENT '提交的文件URL列表，JSON数组格式',
  submission_data JSON NULL COMMENT '提交的其他数据，JSON格式',
  status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED' COMMENT '提交状态：SUBMITTED-已提交，GRADED-已批改，RETURNED-已退回',
  submitted_at DATETIME NULL COMMENT '提交时间',
  graded_at DATETIME NULL COMMENT '批改时间',
  returned_at DATETIME NULL COMMENT '退回时间',
  score DECIMAL(5,2) NULL COMMENT '得分',
  feedback TEXT NULL COMMENT '教师反馈',
  ai_feedback TEXT NULL COMMENT 'AI自动反馈',
  grader_id BIGINT NULL COMMENT '批改人ID，关联users表',
  attempt_number INT NOT NULL DEFAULT 1 COMMENT '提交次数',
  is_late TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否迟交：0-按时，1-迟交',
  late_penalty DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '迟交扣分',
  time_spent INT NOT NULL DEFAULT 0 COMMENT '花费时间（秒）',
  view_count INT NOT NULL DEFAULT 0 COMMENT '查看次数',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  teaching_class_id BIGINT NULL COMMENT '教学班快照（WP7/V16）：写入时按成员关系解析，转班不漂移',
  PRIMARY KEY (id),
  KEY idx_submissions_task_id (task_id) COMMENT '任务ID索引，用于查询任务所有提交',
  KEY idx_submissions_student_id (student_id) COMMENT '学生ID索引，用于查询学生所有提交',
  UNIQUE KEY uk_submissions_task_student_attempt (task_id, student_id, attempt_number) COMMENT '任务-学生-尝试次数唯一：防止并发生成重复提交记录',
  CONSTRAINT fk_submissions_task FOREIGN KEY (task_id) REFERENCES tasks(id) ON DELETE CASCADE,
  CONSTRAINT fk_submissions_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_submissions_grader FOREIGN KEY (grader_id) REFERENCES users(id) ON DELETE SET NULL,
    group_id BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='提交记录表';;

-- ── 2.5 查重与催交模块 ──

-- plagiarism_checks
CREATE TABLE plagiarism_checks (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '查重ID，主键自增',
  task_id BIGINT NULL COMMENT '任务ID，关联tasks表',
  submission_id BIGINT NOT NULL COMMENT '提交ID，关联submissions表',
  student_id BIGINT NULL COMMENT '学生ID，关联users表',
  check_type VARCHAR(20) NOT NULL DEFAULT 'INTERNAL' COMMENT '查重类型：INTERNAL-内部库，EXTERNAL-外部库',
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '查重状态：PENDING-待处理，PROCESSING-处理中，COMPLETED-已完成，FAILED-失败',
  similarity_score DECIMAL(5,2) NULL COMMENT '相似度（百分比）',
  high_similarity_count INT NOT NULL DEFAULT 0 COMMENT '高相似度片段数量',
  result_summary TEXT NULL COMMENT '结果摘要',
  check_detail JSON NULL COMMENT '查重详细结果，JSON格式',
  checked_at DATETIME NULL COMMENT '查重完成时间',
  error_message TEXT NULL COMMENT '错误信息（查重失败时）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_plagiarism_checks_submission_id (submission_id) COMMENT '提交ID索引，用于查询提交的查重记录',
  CONSTRAINT fk_plagiarism_checks_submission FOREIGN KEY (submission_id) REFERENCES submissions(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='查重记录表';;

-- plagiarism_matches
CREATE TABLE plagiarism_matches (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '匹配ID，主键自增',
  plagiarism_check_id BIGINT NOT NULL COMMENT '查重ID，关联plagiarism_checks表',
  matched_submission_id BIGINT NULL COMMENT '匹配的提交ID（内部匹配时）',
  matched_source VARCHAR(500) NULL COMMENT '匹配的来源URL（外部匹配时）',
  similarity DECIMAL(5,2) NULL COMMENT '该片段相似度',
  original_text TEXT NULL COMMENT '原文片段',
  matched_text TEXT NULL COMMENT '匹配片段',
  match_type VARCHAR(20) NULL COMMENT '匹配类型：INTERNAL-内部匹配，EXTERNAL-外部匹配',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_plagiarism_matches_check_id (plagiarism_check_id) COMMENT '查重ID索引，用于查询查重的所有匹配',
  CONSTRAINT fk_plagiarism_matches_check FOREIGN KEY (plagiarism_check_id) REFERENCES plagiarism_checks(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='查重匹配表';;

-- reminders
CREATE TABLE reminders (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '提醒ID，主键自增',
  reminder_type VARCHAR(40) NOT NULL COMMENT '提醒类型：ASSIGNMENT_DUE-作业截止，EXAM_REMINDER-考试提醒',
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '提醒状态：PENDING-待发送，SENT-已发送，FAILED-发送失败',
  user_id BIGINT NOT NULL COMMENT '用户ID，关联users表',
  task_id BIGINT NULL COMMENT '任务ID，关联tasks表',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  title VARCHAR(200) NOT NULL COMMENT '提醒标题',
  message TEXT NULL COMMENT '提醒内容',
  due_date DATETIME NULL COMMENT '截止日期',
  trigger_day INT NULL COMMENT '提前几天提醒',
  scheduled_at DATETIME NULL COMMENT '计划发送时间',
  sent_at DATETIME NULL COMMENT '实际发送时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_reminders_user_id (user_id) COMMENT '用户ID索引，用于查询用户所有提醒',
  CONSTRAINT fk_reminders_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='催交提醒表';;

-- ── 2.6 考试管理模块 ──

-- exam_papers
CREATE TABLE exam_papers (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '试卷ID，主键自增',
  title VARCHAR(255) NOT NULL COMMENT '试卷标题',
  description TEXT NULL COMMENT '试卷描述',
  course_id BIGINT NOT NULL COMMENT '课程ID，关联courses表',
  creator_id BIGINT NOT NULL COMMENT '创建者ID，关联users表',
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '试卷状态（大写）：DRAFT-草稿，PUBLISHED-已发布，ARCHIVED-已归档',
  visibility VARCHAR(16) NOT NULL DEFAULT 'COURSE' COMMENT '可见范围：COURSE-课程全部教学班，CLASSES-仅目标教学班',
  instructions TEXT NULL COMMENT '考试说明',
  start_time DATETIME NULL COMMENT '考试开始时间',
  end_time DATETIME NULL COMMENT '考试结束时间',
  total_score DECIMAL(5,2) NULL COMMENT '总分',
  duration INT NULL COMMENT '考试时长（分钟）',
  question_count INT NULL COMMENT '题目数量',
  shuffle_questions TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否打乱题目顺序：0-否，1-是',
  shuffle_options TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否打乱选项顺序：0-否，1-是',
  show_score TINYINT(1) NOT NULL DEFAULT 0 COMMENT '考试结束后是否显示分数：0-否，1-是',
  show_correct_answer TINYINT(1) NOT NULL DEFAULT 0 COMMENT '考试结束后是否显示正确答案：0-否，1-是',
  max_attempts INT NOT NULL DEFAULT 1 COMMENT '最大考试次数',
  time_limit INT NULL COMMENT '时间限制（分钟）',
  allow_review TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否允许查看试卷：0-否，1-是',
  generation_rules JSON NULL COMMENT '自动组卷规则，JSON格式',
  is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否有效：0-无效，1-有效',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_exam_papers_course_id (course_id) COMMENT '课程ID索引，用于查询课程所有试卷',
  CONSTRAINT fk_exam_papers_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_exam_papers_creator FOREIGN KEY (creator_id) REFERENCES users(id) ON DELETE RESTRICT,
    entry_deadline_minutes INT NOT NULL DEFAULT 0,
    makeup_aggregate VARCHAR(16) NOT NULL DEFAULT 'BEST'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='试卷表';;

-- exam_teaching_classes（V15：visibility=CLASSES 时的目标教学班）
CREATE TABLE exam_teaching_classes (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  exam_paper_id BIGINT NOT NULL COMMENT '试卷ID，关联exam_papers表',
  teaching_class_id BIGINT NOT NULL COMMENT '目标教学班ID，关联teaching_classes表',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_exam_teaching_class (exam_paper_id, teaching_class_id) COMMENT '试卷-教学班唯一索引',
  KEY idx_exam_teaching_class_tc (teaching_class_id) COMMENT '教学班索引',
  CONSTRAINT fk_exam_teaching_class_paper FOREIGN KEY (exam_paper_id) REFERENCES exam_papers(id) ON DELETE CASCADE,
  CONSTRAINT fk_exam_teaching_class_tc FOREIGN KEY (teaching_class_id) REFERENCES teaching_classes(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='试卷目标教学班：visibility=CLASSES 时的可见/可做范围';;

-- questions
CREATE TABLE questions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '题目ID，主键自增',
  type VARCHAR(20) NOT NULL COMMENT '题目类型：single-单选题，multiple-多选题，true_false-判断题，fill_blank-填空题，essay-简答题',
  content TEXT NOT NULL COMMENT '题目内容',
  options JSON NULL COMMENT '选项，JSON数组格式',
  correct_answers JSON NULL COMMENT '正确答案，JSON数组格式',
  difficulty VARCHAR(20) NOT NULL DEFAULT 'medium' COMMENT '题目难度：easy-简单，medium-中等，hard-困难',
  score DECIMAL(5,2) NOT NULL DEFAULT 5 COMMENT '题目分值',
  knowledge_points JSON NULL COMMENT '关联知识点，JSON数组格式',
  explanation TEXT NULL COMMENT '答案解析',
  usage_count INT NOT NULL DEFAULT 0 COMMENT '使用次数',
  correct_rate DECIMAL(5,2) NULL COMMENT '正确率（百分比）',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表；新题必填，历史未归属题见 legacy_unassigned',
  legacy_unassigned TINYINT(1) NOT NULL DEFAULT 0 COMMENT '历史未归属题标记：1=迁移前遗留且 course_id 为空；0=新题或已归属题',
  created_by BIGINT NULL COMMENT '创建者ID，关联users表',
  is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否有效：0-无效，1-有效',
  review_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED' COMMENT '审核状态：DRAFT/PENDING/APPROVED/REJECTED',
  review_note VARCHAR(500) NULL COMMENT '审核意见',
  reviewed_by BIGINT NULL COMMENT '审核人 users.id',
  reviewed_at DATETIME NULL COMMENT '审核时间',
  source_question_id BIGINT NULL COMMENT '迁移来源题目ID（questions.id）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_questions_course_id (course_id) COMMENT '课程ID索引，用于查询课程所有题目',
  KEY idx_questions_created_by (created_by) COMMENT '创建者ID索引',
  KEY idx_questions_review_status (review_status),
  KEY idx_questions_source_question (source_question_id),
  CONSTRAINT fk_questions_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE RESTRICT,
  CONSTRAINT fk_questions_creator FOREIGN KEY (created_by) REFERENCES users(id) ON DELETE SET NULL,
  CONSTRAINT chk_questions_course_required CHECK (course_id IS NOT NULL OR legacy_unassigned = 1),
    discrimination DECIMAL(6,3) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题库表';;

-- exam_questions
CREATE TABLE exam_questions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT 'ID，主键自增',
  exam_paper_id BIGINT NOT NULL COMMENT '试卷ID，关联exam_papers表',
  question_id BIGINT NOT NULL COMMENT '题目ID，关联questions表',
  order_index INT NOT NULL DEFAULT 0 COMMENT '题目在试卷中的排序',
  points DECIMAL(5,2) NOT NULL COMMENT '该题在试卷中的分值',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_exam_questions_paper_question (exam_paper_id, question_id) COMMENT '试卷-题目唯一索引，防止重复添加',
  CONSTRAINT fk_exam_questions_paper FOREIGN KEY (exam_paper_id) REFERENCES exam_papers(id) ON DELETE CASCADE,
  CONSTRAINT fk_exam_questions_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='试卷题目表';;

-- exam_sessions
CREATE TABLE exam_sessions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '会话ID，主键自增',
  exam_paper_id BIGINT NOT NULL COMMENT '试卷ID，关联exam_papers表',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
  status VARCHAR(20) NOT NULL DEFAULT 'STARTED' COMMENT '考试状态：STARTED-已开始，SUBMITTED-已提交，GRADED-已批改',
  attempt_number INT NOT NULL DEFAULT 1 COMMENT '考试次数',
  start_time DATETIME NULL COMMENT '开始时间',
  submit_time DATETIME NULL COMMENT '提交时间',
  time_spent INT NULL COMMENT '花费时间（秒）',
  total_score DECIMAL(5,2) NULL COMMENT '总分',
  percentage DECIMAL(5,2) NULL COMMENT '得分百分比',
  answers JSON NULL COMMENT '学生答案，JSON格式',
  question_scores JSON NULL COMMENT '每题得分，JSON格式',
  question_comments JSON NULL COMMENT '人工阅卷评语，JSON格式：{questionId: comment}，与 question_scores 同键（V20）',
  ip_address VARCHAR(50) NULL COMMENT '考试IP地址',
  user_agent VARCHAR(500) NULL COMMENT 'User-Agent字符串',
  cheating_flags JSON NULL COMMENT '作弊检测结果JSON，独立于answers存储（detectedAt/flagCount/details/riskLevel）',
  question_order JSON NULL COMMENT '本场考试的题目乱序（按展示顺序排列的questionId数组，每位学生独立随机）',
  option_orders JSON NULL COMMENT '本场考试各题选项乱序映射，结构：{questionId:[原选项下标...]}，下标为展示位、值为原题选项下标',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  teaching_class_id BIGINT NULL COMMENT '教学班快照（WP7/V16）：写入时按成员关系解析，转班不漂移',
  PRIMARY KEY (id),
  KEY idx_exam_sessions_paper_id (exam_paper_id) COMMENT '试卷ID索引，用于查询试卷所有考试会话',
  KEY idx_exam_sessions_student_id (student_id) COMMENT '学生ID索引，用于查询学生所有考试会话',
  KEY idx_exam_sessions_student_paper (student_id, exam_paper_id) COMMENT '学生-试卷联合索引：查询学生某卷最新会话与成绩列表',
  UNIQUE KEY uk_exam_sessions_student_paper_attempt (student_id, exam_paper_id, attempt_number) COMMENT '学生-试卷-考试次数唯一：防止并发开考生成重复会话',
  CONSTRAINT fk_exam_sessions_paper FOREIGN KEY (exam_paper_id) REFERENCES exam_papers(id) ON DELETE CASCADE,
  CONSTRAINT fk_exam_sessions_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
    is_makeup TINYINT(1) NOT NULL DEFAULT 0,
    makeup_of_session_id BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='考试会话表';;

-- ── 2.7 知识点与学习路径模块 ──

-- knowledge_points
CREATE TABLE knowledge_points (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '知识点ID，主键自增',
  name VARCHAR(255) NOT NULL COMMENT '知识点名称',
  description TEXT NULL COMMENT '知识点描述',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  parent_id BIGINT NULL COMMENT '父知识点ID，关联自身表（顶级知识点为NULL）',
  difficulty_level VARCHAR(20) NULL COMMENT '难度等级',
  importance INT NOT NULL DEFAULT 5 COMMENT '重要程度（1-10）',
  estimated_time INT NULL COMMENT '预计学习时间（分钟）',
  point_type VARCHAR(30) NULL COMMENT '知识点类型：CHAPTER-章节，CONCEPT-概念，SKILL-技能，PRINCIPLE-原理，SUMMARY-小结；历史扩展 METHOD/FACT',
  order_index INT NOT NULL DEFAULT 0 COMMENT '排序序号',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_knowledge_points_course_id (course_id) COMMENT '课程ID索引，用于查询课程所有知识点',
  CONSTRAINT fk_knowledge_points_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
  CONSTRAINT fk_knowledge_points_parent FOREIGN KEY (parent_id) REFERENCES knowledge_points(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识点表';;

-- question_knowledge_points
CREATE TABLE question_knowledge_points (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  question_id BIGINT NOT NULL COMMENT '题目ID（questions.id）',
  knowledge_point_id BIGINT NOT NULL COMMENT '知识点ID（knowledge_points.id）',
  created_by BIGINT NULL COMMENT '显式绑定教师ID（users.id）；迁移回填为空',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_qkp_question_point (question_id, knowledge_point_id) COMMENT '同题同点只绑一次',
  KEY idx_qkp_point (knowledge_point_id) COMMENT '按知识点反查题目',
  CONSTRAINT fk_qkp_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE,
  CONSTRAINT fk_qkp_point FOREIGN KEY (knowledge_point_id) REFERENCES knowledge_points(id) ON DELETE CASCADE,
  CONSTRAINT fk_qkp_creator FOREIGN KEY (created_by) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题目知识点显式绑定';;

-- question_versions
CREATE TABLE question_versions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  question_id BIGINT NOT NULL COMMENT '题目ID（questions.id）',
  version_no INT NOT NULL COMMENT '版本号，同一题从 1 递增',
  snapshot LONGTEXT NOT NULL COMMENT '题目快照 JSON',
  created_by BIGINT NULL COMMENT '写入人（users.id）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '写入时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_question_version (question_id, version_no) COMMENT '同题同版本号只写一次',
  KEY idx_question_versions_question (question_id) COMMENT '按题反查历史版本',
  CONSTRAINT fk_question_versions_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题目版本快照';;

-- intervention_records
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

-- knowledge_point_relations
CREATE TABLE knowledge_point_relations (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '关系ID，主键自增',
  source_id BIGINT NOT NULL COMMENT '源知识点ID，关联knowledge_points表',
  target_id BIGINT NOT NULL COMMENT '目标知识点ID，关联knowledge_points表',
  relation_type VARCHAR(30) NOT NULL COMMENT '关系类型：PREREQUISITE-前置知识，RELATED-相关知识，FOLLOW_UP-后续知识，CONTAINS-包含，CONTAINS_CHAPTER-包含章节，BELONGS_TO-属于',
  raw_relation_type VARCHAR(30) NULL COMMENT '原始谓语留痕（归一前为非六值时的取值，V35）',
  is_quarantined TINYINT(1) NOT NULL DEFAULT 0 COMMENT '1=上游抽取错位隔离边，默认图谱查询与Neo4j同步排除（V35）',
  strength DECIMAL(3,2) NOT NULL DEFAULT 1.00 COMMENT '关系强度（0-1）',
  description VARCHAR(500) NULL COMMENT '关系描述',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_knowledge_relations_source_target_type (source_id, target_id, relation_type) COMMENT '源-目标-类型唯一索引，防止重复关系',
  CONSTRAINT fk_knowledge_relations_source FOREIGN KEY (source_id) REFERENCES knowledge_points(id) ON DELETE CASCADE,
  CONSTRAINT fk_knowledge_relations_target FOREIGN KEY (target_id) REFERENCES knowledge_points(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识点关系表';;

-- chapter_knowledge_points
CREATE TABLE chapter_knowledge_points (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT 'ID，主键自增',
  chapter_id BIGINT NOT NULL COMMENT '章节ID，关联course_chapters表',
  knowledge_point_id BIGINT NOT NULL COMMENT '知识点ID，关联knowledge_points表',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_chapter_knowledge_points (chapter_id, knowledge_point_id) COMMENT '章节-知识点唯一索引，防止重复关联',
  CONSTRAINT fk_chapter_knowledge_chapter FOREIGN KEY (chapter_id) REFERENCES course_chapters(id) ON DELETE CASCADE,
  CONSTRAINT fk_chapter_knowledge_point FOREIGN KEY (knowledge_point_id) REFERENCES knowledge_points(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节知识点关联表';;

-- chapter_items（V46：章节任务点——图文 / 视频 / 文档 / 章节测验 / 作业）
CREATE TABLE chapter_items (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '任务点ID',
  chapter_id BIGINT NOT NULL COMMENT '所属章节ID，关联course_chapters',
  course_id BIGINT NOT NULL COMMENT '课程ID（冗余：权限校验与按课程聚合）',
  item_type VARCHAR(20) NOT NULL COMMENT 'PAGE-图文；VIDEO-视频；DOCUMENT-文档；QUIZ-章节测验；ASSIGNMENT-作业',
  title VARCHAR(255) NULL COMMENT '任务点标题',
  content MEDIUMTEXT NULL COMMENT '图文正文 HTML（仅 PAGE）',
  resource_id BIGINT NULL COMMENT '资源ID（VIDEO / DOCUMENT）；一个资源最多挂一个任务点',
  task_id BIGINT NULL COMMENT '作业ID（ASSIGNMENT）；一份作业最多挂一个任务点',
  question_ids JSON NULL COMMENT 'QUIZ 题目ID有序数组',
  question_scores JSON NULL COMMENT 'QUIZ 每题分值 {questionId: score}',
  max_attempts INT NOT NULL DEFAULT 0 COMMENT 'QUIZ 最多次数；0 表示不限',
  time_limit INT NOT NULL DEFAULT 0 COMMENT 'QUIZ 限时（分钟）；0 表示不限时（V50）',
  is_task_point TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否计入任务点',
  required_value INT NULL COMMENT '完成阈值：VIDEO 为观看百分比（默认 90）；PAGE/DOCUMENT 为停留秒数（默认 60）',
  order_index INT NOT NULL DEFAULT 0 COMMENT '章节内排序',
  is_published TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否发布；未发布对学生隐藏',
  from_legacy_content TINYINT(1) NOT NULL DEFAULT 0 COMMENT '由章节旧正文一次性迁入',
  created_by BIGINT NULL COMMENT '创建教师ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_chapter_items_chapter (chapter_id, order_index) COMMENT '章节内按序取任务点',
  KEY idx_chapter_items_course (course_id) COMMENT '按课程取任务点（对账与统计）',
  UNIQUE KEY uk_chapter_items_resource (resource_id) COMMENT '同一资源只挂一个任务点（并发对账幂等）',
  UNIQUE KEY uk_chapter_items_task (task_id) COMMENT '同一作业只挂一个任务点（并发对账幂等）',
  CONSTRAINT fk_chapter_items_chapter FOREIGN KEY (chapter_id) REFERENCES course_chapters(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节任务点';;

-- chapter_item_progress（V46：学生每个任务点的学习进度与完成态）
CREATE TABLE chapter_item_progress (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '进度ID',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users',
  course_id BIGINT NOT NULL COMMENT '课程ID',
  chapter_id BIGINT NOT NULL COMMENT '章节ID',
  item_id BIGINT NOT NULL COMMENT '任务点ID，关联chapter_items',
  watched_seconds INT NOT NULL DEFAULT 0 COMMENT '视频有效观看秒数',
  last_position INT NOT NULL DEFAULT 0 COMMENT '上次播放 / 阅读位置（秒）',
  total_duration INT NOT NULL DEFAULT 0 COMMENT '媒体总时长（秒）',
  dwell_seconds INT NOT NULL DEFAULT 0 COMMENT '图文 / 文档有效停留秒数（服务端按真实经过时长累计）',
  dwell_anchor DATETIME NULL COMMENT '停留计时锚点：累计停留不得超过自该时刻起的真实秒数加容差',
  completed TINYINT(1) NOT NULL DEFAULT 0 COMMENT '任务点是否完成：0-否，1-是',
  completed_at DATETIME NULL COMMENT '完成时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_chapter_item_progress (student_id, item_id) COMMENT '每个学生对每个任务点一行',
  KEY idx_chapter_item_progress_course (student_id, course_id, completed) COMMENT '课程任务点完成度汇总',
  KEY idx_chapter_item_progress_item (item_id, completed) COMMENT '教师侧按任务点统计完成人数',
  CONSTRAINT fk_chapter_item_progress_item FOREIGN KEY (item_id) REFERENCES chapter_items(id) ON DELETE CASCADE,
  CONSTRAINT fk_chapter_item_progress_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节任务点学习进度';;

-- chapter_quiz_attempts（V46：章节测验作答，每次作答一行）
CREATE TABLE chapter_quiz_attempts (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '作答ID',
  item_id BIGINT NOT NULL COMMENT '章节测验任务点ID，关联chapter_items',
  course_id BIGINT NOT NULL COMMENT '课程ID',
  chapter_id BIGINT NOT NULL COMMENT '章节ID',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users',
  attempt_no INT NOT NULL DEFAULT 1 COMMENT '第几次作答',
  answers JSON NULL COMMENT '学生答案 {questionId: "A" | "A,B"}',
  result JSON NULL COMMENT '判分明细 [{questionId, studentAnswer, correctAnswer, correct, score}]',
  total_score DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '本次得分',
  full_score DECIMAL(6,2) NOT NULL DEFAULT 0 COMMENT '满分',
  correct_count INT NOT NULL DEFAULT 0 COMMENT '答对题数',
  question_count INT NOT NULL DEFAULT 0 COMMENT '题目总数',
  time_spent INT NOT NULL DEFAULT 0 COMMENT '作答用时（秒）',
  submitted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_chapter_quiz_attempt (student_id, item_id, attempt_no) COMMENT '每次作答序号唯一',
  KEY idx_chapter_quiz_attempts_item (item_id, student_id) COMMENT '按任务点与学生取作答历史',
  CONSTRAINT fk_chapter_quiz_attempts_item FOREIGN KEY (item_id) REFERENCES chapter_items(id) ON DELETE CASCADE,
  CONSTRAINT fk_chapter_quiz_attempts_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节测验作答';;

-- chapter_annotations（V46：学生在图文任务点上的标注）
CREATE TABLE chapter_annotations (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '标注ID',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users',
  course_id BIGINT NOT NULL COMMENT '课程ID',
  chapter_id BIGINT NOT NULL COMMENT '章节ID',
  item_id BIGINT NOT NULL COMMENT '标注所在任务点，关联chapter_items',
  quote TEXT NOT NULL COMMENT '被标注的原文',
  prefix VARCHAR(40) NULL COMMENT '原文前文片段（定位辅助）',
  suffix VARCHAR(40) NULL COMMENT '原文后文片段（定位辅助）',
  note VARCHAR(1000) NULL COMMENT '标注批注',
  color VARCHAR(16) NOT NULL DEFAULT 'yellow' COMMENT 'yellow / green / blue / pink',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_chapter_annotations_chapter (student_id, chapter_id) COMMENT '章节学习页右栏取标注',
  KEY idx_chapter_annotations_item (item_id, student_id) COMMENT '按任务点取标注',
  CONSTRAINT fk_chapter_annotations_item FOREIGN KEY (item_id) REFERENCES chapter_items(id) ON DELETE CASCADE,
  CONSTRAINT fk_chapter_annotations_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节图文标注';;

-- wrong_questions
CREATE TABLE wrong_questions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '错题ID，主键自增',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
  question_id BIGINT NOT NULL COMMENT '题目ID，关联questions表',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  wrong_answer TEXT NULL COMMENT '错误答案',
  reason TEXT NULL COMMENT '错误原因',
  ai_analysis TEXT NULL COMMENT 'AI 错因分析（错题产生时由 AI 自动生成，支撑"错题→AI分析→推送练习"闭环）',
  mastered TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已掌握：0-未掌握，1-已掌握',
  source_type VARCHAR(50) NULL COMMENT '来源类型：exam-考试，quiz-测验，practice-练习',
  practice_count INT NOT NULL DEFAULT 0 COMMENT '练习次数',
  last_practiced_at DATETIME NULL COMMENT '最后练习时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_wrong_questions_student_question (student_id, question_id) COMMENT '学生-题目唯一索引，防止重复记录',
  CONSTRAINT fk_wrong_questions_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_wrong_questions_question FOREIGN KEY (question_id) REFERENCES questions(id) ON DELETE CASCADE,
  CONSTRAINT fk_wrong_questions_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='错题表';;

-- learning_paths
CREATE TABLE learning_paths (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '学习路径ID，主键自增',
  student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  path_name VARCHAR(255) NOT NULL COMMENT '学习路径名称',
  description TEXT NULL COMMENT '学习路径描述',
  stages JSON NULL COMMENT '学习阶段，JSON数组格式',
  plan_detail JSON NULL COMMENT '详细计划，JSON格式',
  daily_tasks JSON NULL COMMENT '每日任务，JSON格式',
  learning_goal VARCHAR(500) NULL COMMENT '学习目标',
  current_stage INT NOT NULL DEFAULT 0 COMMENT '当前阶段',
  total_stages INT NOT NULL DEFAULT 0 COMMENT '总阶段数',
  completion_rate DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '完成率（百分比）',
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '状态：DRAFT-草稿，IN_PROGRESS-进行中，COMPLETED-已完成',
  estimated_completion_date DATETIME NULL COMMENT '预计完成日期',
  actual_completion_date DATETIME NULL COMMENT '实际完成日期',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_learning_paths_student_id (student_id) COMMENT '学生ID索引，用于查询学生所有学习路径',
  CONSTRAINT fk_learning_paths_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_learning_paths_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE SET NULL,
    available_minutes_per_day INT NULL,
    target_knowledge_point_id BIGINT NULL,
    mode VARCHAR(16) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习路径表';;

-- learning_path_nodes
CREATE TABLE learning_path_nodes (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '节点ID，主键自增',
  learning_path_id BIGINT NOT NULL COMMENT '学习路径ID，关联learning_paths表',
  knowledge_point_id BIGINT NULL COMMENT '关联知识点ID，关联knowledge_points表',
  task_id BIGINT NULL COMMENT '关联真实任务点ID，关联tasks表（修复 P1-4 挂载真实任务点）',
  chapter_id BIGINT NULL COMMENT '关联章节ID，关联course_chapters表',
  title VARCHAR(255) NOT NULL COMMENT '节点标题',
  description TEXT NULL COMMENT '节点描述',
  node_type VARCHAR(30) NOT NULL DEFAULT 'study' COMMENT '节点类型：study-学习，practice-练习，exam-考试',
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING-待完成，IN_PROGRESS-进行中，COMPLETED-已完成',
  order_index INT NOT NULL DEFAULT 0 COMMENT '排序序号',
  estimated_time INT NULL COMMENT '预计时间（分钟）',
  actual_time INT NOT NULL DEFAULT 0 COMMENT '实际时间（分钟）',
  score DECIMAL(5,2) NULL COMMENT '得分',
  completed_at DATETIME NULL COMMENT '完成时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  CONSTRAINT fk_learning_path_nodes_path FOREIGN KEY (learning_path_id) REFERENCES learning_paths(id) ON DELETE CASCADE,
  CONSTRAINT fk_learning_path_nodes_knowledge FOREIGN KEY (knowledge_point_id) REFERENCES knowledge_points(id) ON DELETE SET NULL,
    target_type VARCHAR(16) NULL,
    target_id BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习路径节点表';;

-- ── 2.8 学习记录模块 ──

-- learning_records
CREATE TABLE learning_records (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录ID，主键自增',
  user_id BIGINT NOT NULL COMMENT '用户ID，关联users表',
  resource_id BIGINT NULL COMMENT '资源ID，关联resources表',
  chapter_id BIGINT NULL COMMENT '章节ID，关联course_chapters表',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  action_type VARCHAR(30) NOT NULL COMMENT '操作类型：view-查看，download-下载，complete-完成',
  duration INT NOT NULL DEFAULT 0 COMMENT '持续时间（秒）',
  progress DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '进度（百分比）',
  metadata JSON NULL COMMENT '其他元数据，JSON格式',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_learning_records_user_id (user_id) COMMENT '用户ID索引，用于查询用户所有学习记录',
  KEY idx_learning_records_course_id (course_id) COMMENT '课程ID索引，用于查询课程学习记录',
  KEY idx_learning_records_created_at (created_at) COMMENT '时间索引：活跃度统计与时间范围查询（记录增长快，避免全表扫描）',
  CONSTRAINT fk_learning_records_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习记录表';;

-- notes（笔记与收藏）
CREATE TABLE notes (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '笔记ID，主键自增',
  user_id BIGINT NOT NULL COMMENT '用户ID，关联users表',
  course_id BIGINT NULL COMMENT '课程ID，关联courses表',
  chapter_id BIGINT NULL COMMENT '章节ID，关联course_chapters表',
  item_id BIGINT NULL COMMENT '笔记挂靠的章节任务点（V46，可空）',
  knowledge_point_id BIGINT NULL COMMENT '知识点ID，关联knowledge_points表',
  title VARCHAR(255) NULL COMMENT '笔记标题',
  content TEXT NOT NULL COMMENT '笔记正文（Markdown 文本）',
  is_favorite TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否收藏：0-否，1-是',
  created_at DATETIME NULL COMMENT '创建时间',
  updated_at DATETIME NULL COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_notes_user_id (user_id) COMMENT '用户ID索引，用于查询用户所有笔记',
  KEY idx_notes_item_id (item_id) COMMENT '任务点索引，章节学习页右栏按任务点取笔记',
  KEY idx_notes_knowledge_point_id (knowledge_point_id) COMMENT '知识点ID索引，用于查询知识点相关笔记'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户笔记与收藏表';

-- video_learning_records
CREATE TABLE video_learning_records (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录ID，主键自增',
  user_id BIGINT NOT NULL COMMENT '用户ID，关联users表',
  resource_id BIGINT NOT NULL COMMENT '视频资源ID，关联resources表',
  course_id BIGINT NULL COMMENT '课程ID，由resource_id关联resources解析，用于按课程统计视频完播',
  watch_duration INT NOT NULL DEFAULT 0 COMMENT '观看时长（秒）',
  progress DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '观看进度（百分比）',
  last_position INT NOT NULL DEFAULT 0 COMMENT '上次观看位置（秒）',
  complete_count INT NOT NULL DEFAULT 0 COMMENT '完成观看次数',
  last_watched_at DATETIME NULL COMMENT '上次观看时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_video_learning_user_resource (user_id, resource_id) COMMENT '用户-资源唯一索引，每个用户每个视频只有一条记录',
  CONSTRAINT fk_video_learning_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_video_learning_resource FOREIGN KEY (resource_id) REFERENCES resources(id) ON DELETE CASCADE,
  CONSTRAINT fk_video_learning_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='视频学习记录表';;

-- video_watch_sessions
CREATE TABLE video_watch_sessions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '会话ID，主键自增',
  user_id BIGINT NOT NULL COMMENT '用户ID，关联users表',
  resource_id BIGINT NOT NULL COMMENT '视频资源ID，关联resources表',
  start_position INT NOT NULL DEFAULT 0 COMMENT '开始位置（秒）',
  end_position INT NOT NULL DEFAULT 0 COMMENT '结束位置（秒）',
  duration INT NOT NULL DEFAULT 0 COMMENT '本次观看时长（秒）',
  started_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
  ended_at DATETIME NULL COMMENT '结束时间',
  PRIMARY KEY (id),
  KEY idx_video_watch_sessions_user_id (user_id) COMMENT '用户ID索引，用于查询用户所有观看会话',
  CONSTRAINT fk_video_watch_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_video_watch_resource FOREIGN KEY (resource_id) REFERENCES resources(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='视频观看会话表';;

-- ── 2.9 系统通用模块 ──

-- notifications
CREATE TABLE notifications (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '通知ID，主键自增',
  user_id BIGINT NOT NULL COMMENT '用户ID，关联users表',
  title VARCHAR(255) NOT NULL COMMENT '通知标题',
  content TEXT NULL COMMENT '通知内容',
  category VARCHAR(50) NOT NULL DEFAULT 'system' COMMENT '通知分类：system-系统通知，course-课程通知，assignment-作业通知',
  type VARCHAR(50) NOT NULL DEFAULT 'SYSTEM' COMMENT '通知类型',
  is_read TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已读：0-未读，1-已读',
  priority VARCHAR(20) NOT NULL DEFAULT 'normal' COMMENT '优先级：low-低，normal-中，high-高',
  action_url VARCHAR(500) NULL COMMENT '点击跳转URL',
  data JSON NULL COMMENT '附加数据，JSON格式',
  related_id BIGINT NULL COMMENT '关联ID',
  related_type VARCHAR(50) NULL COMMENT '关联类型',
  dedupe_key VARCHAR(160) NULL COMMENT '幂等键：业务类型:对象ID（按 user_id 唯一）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  read_at DATETIME NULL COMMENT '阅读时间',
  PRIMARY KEY (id),
  KEY idx_notifications_user_read (user_id, is_read) COMMENT '用户-已读联合索引，用于查询用户未读通知',
  KEY idx_notifications_created_at (created_at) COMMENT '归档保留策略扫描索引',
  UNIQUE KEY uk_notifications_user_dedupe (user_id, dedupe_key) COMMENT '幂等键：同一事件同一接收人唯一',
  CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知表';;

-- notification_preferences（阶段 2-⑦：课程/公告/作业分类免打扰，缺行视为全开）
CREATE TABLE notification_preferences (
  user_id BIGINT NOT NULL COMMENT '用户ID',
  assignment_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '作业类通知',
  course_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '课程类通知',
  announcement_enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '公告类通知',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (user_id),
  CONSTRAINT fk_notification_preferences_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知分类免打扰偏好';;

-- notification_event_outbox（阶段 3-①：业务事务入队、后台投递、退避重试与死信）
CREATE TABLE notification_event_outbox (
  id BIGINT NOT NULL AUTO_INCREMENT,
  event_type VARCHAR(64) NOT NULL COMMENT '事件类型',
  payload TEXT NOT NULL COMMENT '事件载荷 JSON',
  dedupe_key VARCHAR(128) NULL COMMENT '幂等键',
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PROCESSING/SENT/DEAD',
  attempts INT NOT NULL DEFAULT 0 COMMENT '已尝试次数',
  next_attempt_at DATETIME NULL COMMENT '下次投递时间',
  last_error VARCHAR(1000) NULL COMMENT '最近失败原因',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_outbox_type_dedupe (event_type, dedupe_key),
  KEY idx_outbox_status_next (status, next_attempt_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知事件 outbox';;

-- notification_unread_state（阶段 3-③：未读计数与增量游标）
CREATE TABLE notification_unread_state (
  user_id BIGINT NOT NULL COMMENT '用户ID',
  unread_count BIGINT NOT NULL DEFAULT 0 COMMENT '未读数量',
  last_notification_id BIGINT NOT NULL DEFAULT 0 COMMENT '已见最大通知ID',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id),
  CONSTRAINT fk_notification_unread_state_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户通知未读计数与游标';;

-- notifications_archive（阶段 3-③：90天前通知归档）
CREATE TABLE notifications_archive (
  id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  title VARCHAR(255) NOT NULL,
  content TEXT NULL,
  category VARCHAR(50) NOT NULL,
  type VARCHAR(50) NOT NULL,
  is_read TINYINT(1) NOT NULL,
  priority VARCHAR(20) NOT NULL,
  action_url VARCHAR(500) NULL,
  data JSON NULL,
  related_id BIGINT NULL,
  related_type VARCHAR(50) NULL,
  dedupe_key VARCHAR(160) NULL,
  created_at DATETIME NOT NULL,
  read_at DATETIME NULL,
  archived_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_archive_user_time (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知归档表';;

-- role_permissions
CREATE TABLE role_permissions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '权限ID，主键自增',
  role VARCHAR(50) NOT NULL COMMENT '角色标识',
  permission_key VARCHAR(100) NOT NULL COMMENT '权限标识',
  scope VARCHAR(16) NOT NULL DEFAULT 'ALL' COMMENT '适用作用域 ALL/SCHOOL/COLLEGE（V12）',
  permission_name VARCHAR(100) NOT NULL COMMENT '权限名称',
  permission_type VARCHAR(20) NOT NULL DEFAULT 'MENU' COMMENT '权限类型：MENU-菜单权限，BUTTON-按钮权限',
  resource_path VARCHAR(255) NULL COMMENT '资源路径',
  parent_id BIGINT NULL COMMENT '父权限ID',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '排序序号',
  is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否有效：0-无效，1-有效',
  description VARCHAR(255) NULL COMMENT '权限描述',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_role_permissions_role_scope_key (role, scope, permission_key) COMMENT '角色-作用域-权限唯一索引，防止重复授权（V12）'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='角色权限表';;

-- system_configs
CREATE TABLE system_configs (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '配置ID，主键自增',
  config_key VARCHAR(128) NOT NULL COMMENT '配置键',
  config_value TEXT NULL COMMENT '配置值',
  config_group VARCHAR(64) NULL COMMENT '配置分组',
  config_type VARCHAR(20) NOT NULL DEFAULT 'STRING' COMMENT '配置类型：STRING-字符串，NUMBER-数字，BOOLEAN-布尔，JSON-JSON',
  description VARCHAR(512) NULL COMMENT '配置描述',
  is_public TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否公开：0-不公开，1-公开',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '排序序号',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_system_configs_key (config_key) COMMENT '配置键唯一索引',
  KEY idx_system_configs_group (config_group) COMMENT '配置分组索引，用于按分组查询'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统配置表';;

-- file_upload_sessions
CREATE TABLE file_upload_sessions (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '会话ID，主键自增',
  filename VARCHAR(255) NOT NULL COMMENT '文件名',
  file_size BIGINT NULL COMMENT '文件大小（字节）',
  total_chunks INT NULL COMMENT '总分片数',
  uploaded_chunks INT NOT NULL DEFAULT 0 COMMENT '已上传分片数',
  upload_path VARCHAR(500) NULL COMMENT '上传路径',
  status VARCHAR(20) NOT NULL DEFAULT 'UPLOADING' COMMENT '上传状态：UPLOADING-上传中，COMPLETED-已完成，FAILED-失败',
  uploader_id BIGINT NULL COMMENT '上传者ID，关联users表',
  expires_at DATETIME NULL COMMENT '会话过期时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_file_upload_sessions_uploader (uploader_id) COMMENT '上传者ID索引',
  KEY idx_file_upload_sessions_status (status) COMMENT '上传状态索引',
  CONSTRAINT fk_file_upload_sessions_uploader FOREIGN KEY (uploader_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='文件上传会话表';;

-- operation_logs
CREATE TABLE operation_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT,
    username VARCHAR(64),
    module VARCHAR(64) COMMENT '模块名',
    action VARCHAR(32) COMMENT 'CREATE/UPDATE/DELETE/STATE_CHANGE/IMPORT/EXPORT/EXECUTE/SEND',
    target VARCHAR(255) COMMENT '目标描述',
    target_id VARCHAR(64),
    ip VARCHAR(64),
    user_agent VARCHAR(512),
    method VARCHAR(10) COMMENT 'HTTP方法',
    params TEXT COMMENT '请求参数JSON截断',
    duration_ms BIGINT COMMENT '执行耗时ms',
    status VARCHAR(16) DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED',
    error_msg VARCHAR(512),
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_user_id (user_id),
    INDEX idx_module (module),
    INDEX idx_action (action),
    INDEX idx_status (status),
    INDEX idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作日志表';;

-- ── 2.10 AI 与课堂互动模块 ──

-- ai_chat_sessions
CREATE TABLE ai_chat_sessions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id VARCHAR(64) NOT NULL COMMENT '业务会话ID(UUID)',
    user_id BIGINT NOT NULL COMMENT '所属用户ID',
    course_id BIGINT NULL COMMENT '关联课程ID，NULL 表示未绑定课程（通识问答）',
    title VARCHAR(255) DEFAULT '' COMMENT '会话标题',
    message_count INT DEFAULT 0 COMMENT '消息条数',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除:0-未删,1-已删',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_session_id (session_id),
    INDEX idx_user_id (user_id),
    INDEX idx_course_id (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI对话会话表';;

-- course_corpus_versions（SC-04b：课程语料版本指纹）
CREATE TABLE course_corpus_versions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL COMMENT '课程ID',
    version VARCHAR(32) NOT NULL COMMENT '候选文档内容指纹（SHA-256 前16位）',
    doc_count INT NOT NULL DEFAULT 0 COMMENT '构建时纳入的文档数',
    built_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近一次成功构建时间',
    UNIQUE KEY uk_corpus_version_course (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程语料版本（知识库构建指纹）';

-- ai_chat_messages
CREATE TABLE ai_chat_messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id VARCHAR(64) NOT NULL COMMENT '所属会话ID',
    role VARCHAR(16) NOT NULL COMMENT '角色:user/assistant',
    content TEXT COMMENT '消息内容',
    trace_id VARCHAR(64) NULL COMMENT '对应 AI 交互追溯ID；用户消息为空',
    sources_json TEXT NULL COMMENT '助手消息的 RAG 来源快照（JSON 数组）；无来源为空',
    corpus_version VARCHAR(32) NULL COMMENT '回答时的课程语料版本；未绑定课程/历史数据为空',
    deleted TINYINT(1) NOT NULL DEFAULT 0 COMMENT '逻辑删除:0-未删,1-已删',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    INDEX idx_session_id (session_id),
    INDEX idx_ai_chat_messages_trace_id (trace_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI对话消息表';;

-- sign_ins
CREATE TABLE sign_ins (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '签到ID，主键自增',
    course_id BIGINT NULL COMMENT '课程ID，关联courses表',
    chapter_id BIGINT NULL COMMENT '章节ID，关联course_chapters表，空表示整课签到',
    title VARCHAR(255) NOT NULL COMMENT '签到标题',
    type VARCHAR(20) NOT NULL COMMENT '签到类型：NORMAL/GESTURE/LOCATION/QR/CODE',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING/ONGOING/CLOSED',
    duration_minutes INT NULL COMMENT '签到窗口时长(分钟)',
    gesture VARCHAR(50) NULL COMMENT '手势签到手势码(GESTURE类型使用)',
    sign_code VARCHAR(64) NULL COMMENT '二维码/签到码(QR/CODE类型使用)',
    location_latitude DOUBLE NULL COMMENT '定位签到中心点纬度（V59）',
    location_longitude DOUBLE NULL COMMENT '定位签到中心点经度（V59）',
    location_radius_meters INT NULL COMMENT '定位签到允许半径（米，10-5000；V59）',
    creator_id BIGINT NULL COMMENT '发起教师ID，关联users表',
    started_at DATETIME NULL COMMENT '开始时间',
    closed_at DATETIME NULL COMMENT '结束时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_sign_ins_course_id (course_id) COMMENT '课程ID索引',
    KEY idx_sign_ins_chapter_id (chapter_id) COMMENT '章节ID索引',
    KEY idx_sign_ins_creator_id (creator_id) COMMENT '发起教师索引',
    KEY idx_sign_ins_status (status) COMMENT '状态索引',
    CONSTRAINT fk_sign_ins_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    CONSTRAINT fk_sign_ins_chapter FOREIGN KEY (chapter_id) REFERENCES course_chapters(id) ON DELETE SET NULL,
    CONSTRAINT fk_sign_ins_creator FOREIGN KEY (creator_id) REFERENCES users(id) ON DELETE SET NULL,
    teaching_class_id BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课堂签到表';;

-- sign_in_records
CREATE TABLE sign_in_records (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录ID，主键自增',
    sign_in_id BIGINT NOT NULL COMMENT '关联签到活动ID，关联sign_ins表',
    student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
    status VARCHAR(20) NOT NULL DEFAULT 'ABSENT' COMMENT '签到结果：SIGNED/LATE/ABSENT/LEAVE',
    sign_time DATETIME NULL COMMENT '签到时间',
    ip VARCHAR(64) NULL COMMENT '签到IP',
    user_agent VARCHAR(512) NULL COMMENT '用户代理(UA)',
    photo_url VARCHAR(500) NULL COMMENT '拍照核验地址(人脸/普通签到使用)',
    latitude DOUBLE NULL COMMENT '纬度(LOCATION类型使用)',
    longitude DOUBLE NULL COMMENT '经度(LOCATION类型使用)',
    submitted_code VARCHAR(64) NULL COMMENT '学生提交的签到码/二维码(CODE/QR类型校验用，P1-2)',
    submitted_gesture VARCHAR(64) NULL COMMENT '学生提交的手势(GESTURE类型校验用，P1-2)',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_sign_in_student (sign_in_id, student_id) COMMENT '同一签到每位学生仅一条记录',
    KEY idx_sign_in_records_student_id (student_id) COMMENT '学生ID索引',
    KEY idx_sign_in_records_status (status) COMMENT '状态索引',
    CONSTRAINT fk_sign_in_records_sign_in FOREIGN KEY (sign_in_id) REFERENCES sign_ins(id) ON DELETE CASCADE,
    CONSTRAINT fk_sign_in_records_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='签到记录表';;

-- votes
CREATE TABLE votes (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '投票ID，主键自增',
    course_id BIGINT NULL COMMENT '课程ID，关联courses表',
    chapter_id BIGINT NULL COMMENT '章节ID，关联course_chapters表，空表示整课投票',
    title VARCHAR(255) NOT NULL COMMENT '投票标题',
    description TEXT NULL COMMENT '投票描述',
    vote_mode VARCHAR(20) NOT NULL COMMENT '投票模式：SINGLE_CHOICE/MULTIPLE_CHOICE/TEXT',
    options TEXT NULL COMMENT '选项JSON数组：[{"id":"a","text":"..."}]',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING/ONGOING/CLOSED',
    creator_id BIGINT NULL COMMENT '发起教师ID，关联users表',
    started_at DATETIME NULL COMMENT '开始时间',
    closed_at DATETIME NULL COMMENT '结束时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_votes_course_id (course_id) COMMENT '课程ID索引',
    KEY idx_votes_chapter_id (chapter_id) COMMENT '章节ID索引',
    KEY idx_votes_creator_id (creator_id) COMMENT '发起教师索引',
    KEY idx_votes_status (status) COMMENT '状态索引',
    CONSTRAINT fk_votes_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    CONSTRAINT fk_votes_chapter FOREIGN KEY (chapter_id) REFERENCES course_chapters(id) ON DELETE SET NULL,
    CONSTRAINT fk_votes_creator FOREIGN KEY (creator_id) REFERENCES users(id) ON DELETE SET NULL,
    teaching_class_id BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课堂投票问卷表';;

-- vote_records
CREATE TABLE vote_records (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '记录ID，主键自增',
    vote_id BIGINT NOT NULL COMMENT '关联投票ID，关联votes表',
    student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
    choice TEXT NULL COMMENT '选择项JSON：单选择字符串，多选择数组',
    text_answer TEXT NULL COMMENT '文本回答(TEXT模式使用)',
    ip VARCHAR(64) NULL COMMENT '投票IP',
    user_agent VARCHAR(512) NULL COMMENT '用户代理(UA)',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_vote_student (vote_id, student_id) COMMENT '同一投票每位学生仅一条记录',
    KEY idx_vote_records_student_id (student_id) COMMENT '学生ID索引',
    CONSTRAINT fk_vote_records_vote FOREIGN KEY (vote_id) REFERENCES votes(id) ON DELETE CASCADE,
    CONSTRAINT fk_vote_records_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='投票记录表';;

-- classroom_rush_activities（V54：课堂抢答；只记活动与首个抢答成功的学生）
CREATE TABLE classroom_rush_activities (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    course_id BIGINT NOT NULL COMMENT '课程ID',
    creator_id BIGINT NULL COMMENT '发起教师ID',
    question VARCHAR(500) NOT NULL COMMENT '抢答题目',
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
    winner_id BIGINT NULL COMMENT '抢答成功的学生ID；NULL 表示尚无人抢到',
    winner_at DATETIME NULL COMMENT '抢答成功时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发起时间',
    closed_at DATETIME NULL COMMENT '结束时间',
    PRIMARY KEY (id),
    KEY idx_cra_course_time (course_id, created_at) COMMENT '课程-时间索引',
    teaching_class_id BIGINT NULL,
    score_rule JSON NULL,
    round INT NOT NULL DEFAULT 1,
    parent_id BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课堂抢答活动';;

-- discussion_topics
CREATE TABLE discussion_topics (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '话题ID，主键自增',
    course_id BIGINT NULL COMMENT '课程ID，关联courses表，空表示全站公共讨论',
    chapter_id BIGINT NULL COMMENT '章节ID，关联course_chapters表，空表示整课讨论',
    title VARCHAR(255) NOT NULL COMMENT '话题标题',
    content TEXT NULL COMMENT '话题内容',
    type VARCHAR(20) NOT NULL DEFAULT 'NORMAL' COMMENT '类型：NORMAL/QA',
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
    creator_id BIGINT NOT NULL COMMENT '发起者ID，关联users表',
    creator_role VARCHAR(20) NOT NULL COMMENT '发起者角色：TEACHER/STUDENT/ADMIN',
    is_pinned TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否置顶：0-否，1-是',
    is_essence TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否精华：0-否，1-是（对标超星精华帖，教师/管理员标记）',
    reply_count INT NOT NULL DEFAULT 0 COMMENT '回复数',
    last_reply_at DATETIME NULL COMMENT '最后回复时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    teaching_class_id BIGINT NULL COMMENT '教学班快照（WP7/V16）：写入时按成员关系解析，转班不漂移',
    anonymous TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否匿名：0-否，1-是（学生侧隐藏发起人）',
    view_count INT NOT NULL DEFAULT 0 COMMENT '浏览数',
    PRIMARY KEY (id),
    KEY idx_discussion_topics_course_id (course_id) COMMENT '课程ID索引',
    KEY idx_discussion_topics_chapter_id (chapter_id) COMMENT '章节ID索引',
    KEY idx_discussion_topics_status (status) COMMENT '状态索引',
    KEY idx_discussion_topics_creator (creator_id) COMMENT '发起者索引',
    CONSTRAINT fk_discussion_topics_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    CONSTRAINT fk_discussion_topics_chapter FOREIGN KEY (chapter_id) REFERENCES course_chapters(id) ON DELETE SET NULL,
    CONSTRAINT fk_discussion_topics_creator FOREIGN KEY (creator_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程讨论话题表';;

-- discussion_posts
CREATE TABLE discussion_posts (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '回复ID，主键自增',
    topic_id BIGINT NOT NULL COMMENT '所属话题ID，关联discussion_topics表',
    parent_id BIGINT NULL COMMENT '父回复ID，楼中楼，顶层为NULL',
    author_id BIGINT NOT NULL COMMENT '作者ID，关联users表',
    author_role VARCHAR(20) NOT NULL COMMENT '作者角色：TEACHER/STUDENT/ADMIN',
    content TEXT NOT NULL COMMENT '回复内容',
    like_count INT NOT NULL DEFAULT 0 COMMENT '点赞数',
    score DECIMAL(5,2) NULL COMMENT '教师评分（0-100）；NULL 表示未评分（V51）',
    scored_by BIGINT NULL COMMENT '评分人ID（V51）',
    scored_at DATETIME NULL COMMENT '评分时间（V51）',
    floor INT NULL COMMENT '楼层号，按话题内回复顺序递增（顶层与楼中楼统一编号）',
    mentions VARCHAR(500) NULL COMMENT '被@提及的用户ID列表，逗号分隔（对标超星@提醒）',
    moderation_status VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT '审核状态：NORMAL-正常；HIDDEN-已隐藏（读路径过滤，可恢复）',
    moderation_reason VARCHAR(255) NULL COMMENT '审核原因（管理员填写）',
    moderated_at DATETIME NULL COMMENT '最近一次审核时间',
    moderated_by BIGINT NULL COMMENT '最近一次审核管理员ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    KEY idx_discussion_posts_topic_id (topic_id) COMMENT '话题ID索引',
    UNIQUE KEY uk_discussion_posts_topic_floor (topic_id, floor) COMMENT '话题内楼层唯一，防并发重号',
    KEY idx_discussion_posts_author_id (author_id) COMMENT '作者ID索引',
    KEY idx_discussion_posts_parent_id (parent_id) COMMENT '父回复ID索引',
    KEY idx_discussion_posts_moderation (moderation_status) COMMENT '内容审核名单检索（V11 同步）',
    CONSTRAINT fk_discussion_posts_topic FOREIGN KEY (topic_id) REFERENCES discussion_topics(id) ON DELETE CASCADE,
    CONSTRAINT fk_discussion_posts_parent FOREIGN KEY (parent_id) REFERENCES discussion_posts(id) ON DELETE CASCADE,
    CONSTRAINT fk_discussion_posts_author FOREIGN KEY (author_id) REFERENCES users(id) ON DELETE CASCADE,
    is_accepted TINYINT(1) NOT NULL DEFAULT 0,
    accepted_by BIGINT NULL,
    accepted_at DATETIME NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程讨论回复表';;

-- discussion_reports
CREATE TABLE discussion_reports (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '举报ID',
    post_id BIGINT NOT NULL COMMENT '被举报回复ID',
    topic_id BIGINT NULL COMMENT '所属话题ID（冗余便于展示）',
    reporter_id BIGINT NOT NULL COMMENT '举报人ID',
    reason VARCHAR(500) NULL COMMENT '举报理由',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING-待处理；RESOLVED-已处置；DISMISSED-已忽略',
    handled_by BIGINT NULL COMMENT '处理管理员ID',
    handled_at DATETIME NULL COMMENT '处理时间',
    resolution VARCHAR(16) NULL COMMENT '处置结果：HIDE/RESTORE/DISMISS',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '举报时间',
    PRIMARY KEY (id),
    KEY idx_discussion_reports_status (status, created_at) COMMENT '审核队列按状态与时间',
    KEY idx_discussion_reports_post (post_id) COMMENT '同帖举报聚合',
    CONSTRAINT fk_discussion_reports_post FOREIGN KEY (post_id) REFERENCES discussion_posts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='讨论举报表';;

-- discussion_post_likes
CREATE TABLE discussion_post_likes (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '点赞记录ID，主键自增',
    post_id BIGINT NOT NULL COMMENT '回复ID，关联discussion_posts表',
    user_id BIGINT NOT NULL COMMENT '点赞用户ID，关联users表',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_post_user (post_id, user_id) COMMENT '同一用户对同一回复仅可点赞一次',
    KEY idx_discussion_post_likes_post_id (post_id) COMMENT '回复ID索引',
    KEY idx_discussion_post_likes_user_id (user_id) COMMENT '用户ID索引',
    CONSTRAINT fk_discussion_post_likes_post FOREIGN KEY (post_id) REFERENCES discussion_posts(id) ON DELETE CASCADE,
    CONSTRAINT fk_discussion_post_likes_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程讨论回复点赞记录表';;

-- ── 2.11 在线监考模块 ──

-- proctor_sessions
CREATE TABLE proctor_sessions (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '监考会话ID，主键自增',
    exam_session_id BIGINT NOT NULL COMMENT '考试会话ID，关联exam_sessions表',
    student_id BIGINT NOT NULL COMMENT '考生ID，关联users表',
    status VARCHAR(20) NOT NULL DEFAULT 'IN_PROGRESS' COMMENT '状态：IN_PROGRESS/ENDED/FLAGGED',
    started_at DATETIME NULL COMMENT '开始时间',
    ended_at DATETIME NULL COMMENT '结束时间',
    risk_score INT NOT NULL DEFAULT 0 COMMENT '风险评分（事件严重度累加）',
    risk_level VARCHAR(20) NOT NULL DEFAULT 'LOW' COMMENT '风险等级：LOW/MEDIUM/HIGH',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_proctor_exam_student (exam_session_id, student_id) COMMENT '同一考试同一考生仅一个会话',
    KEY idx_proctor_sessions_student_id (student_id) COMMENT '考生ID索引',
    KEY idx_proctor_sessions_status (status) COMMENT '状态索引',
    CONSTRAINT fk_proctor_sessions_exam FOREIGN KEY (exam_session_id) REFERENCES exam_sessions(id) ON DELETE CASCADE,
    CONSTRAINT fk_proctor_sessions_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='在线监考会话表';;

-- proctor_events
CREATE TABLE proctor_events (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '事件ID，主键自增',
    proctor_session_id BIGINT NOT NULL COMMENT '监考会话ID，关联proctor_sessions表',
    type VARCHAR(30) NOT NULL COMMENT '事件类型：TAB_SWITCH/FACE_MISSING/MULTIPLE_FACE/MOBILE_DETECTED/COPY_PASTE/FULLSCREEN_EXIT/UNKNOWN',
    severity VARCHAR(20) NOT NULL DEFAULT 'LOW' COMMENT '严重度：LOW/MEDIUM/HIGH',
    detail TEXT NULL COMMENT '事件详情',
    evidence_url VARCHAR(500) NULL COMMENT '证据截图/录屏地址',
    captured_at DATETIME NULL COMMENT '事件捕获时间',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '复核状态：PENDING/REVIEWED/EXEMPTED',
    review_note VARCHAR(500) NULL COMMENT '复核结论备注',
    reviewed_at DATETIME NULL COMMENT '复核时间',
    reviewer_id BIGINT NULL COMMENT '复核人ID（教师/管理员）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_proctor_events_session_id (proctor_session_id) COMMENT '会话ID索引',
    KEY idx_proctor_events_type (type) COMMENT '类型索引',
    CONSTRAINT fk_proctor_events_session FOREIGN KEY (proctor_session_id) REFERENCES proctor_sessions(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='监考风险事件表';;

-- ── 2.12 成绩方案模块 ──

-- grade_policies
CREATE TABLE grade_policies (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '方案ID，主键自增',
    course_id BIGINT NOT NULL COMMENT '课程ID，关联courses表',
    name VARCHAR(255) NOT NULL COMMENT '方案名称',
    components TEXT NULL COMMENT '维度权重JSON：[{"key","name","weight","source"}]',
    creator_id BIGINT NULL COMMENT '创建者ID，关联users表',
    is_default TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否课程默认方案：0-否，1-是',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_grade_policy_course (course_id) COMMENT '每门课程一套默认方案',
    KEY idx_grade_policies_creator (creator_id) COMMENT '创建者索引',
    CONSTRAINT fk_grade_policies_course FOREIGN KEY (course_id) REFERENCES courses(id) ON DELETE CASCADE,
    CONSTRAINT fk_grade_policies_creator FOREIGN KEY (creator_id) REFERENCES users(id) ON DELETE SET NULL,
    publish_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    published_at DATETIME NULL,
    freeze_at DATETIME NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='成绩方案表';;

-- grade_items
CREATE TABLE grade_items (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '明细ID，主键自增',
    policy_id BIGINT NOT NULL COMMENT '成绩方案ID，关联grade_policies表',
    student_id BIGINT NOT NULL COMMENT '学生ID，关联users表',
    component_key VARCHAR(50) NOT NULL COMMENT '维度键（与方案components[].key对应）',
    score DECIMAL(5,2) NULL COMMENT '归一化得分（0-100）',
    raw_score DECIMAL(8,2) NULL COMMENT '原始分',
    source_id BIGINT NULL COMMENT '数据来源ID（submission/exam/sign_in等）',
    remark VARCHAR(255) NULL COMMENT '备注',
    grader_id BIGINT NULL COMMENT '录入者ID，关联users表',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    teaching_class_id BIGINT NULL COMMENT '教学班快照（WP7/V16）：写入时按成员关系解析，转班不漂移',
    PRIMARY KEY (id),
    UNIQUE KEY uk_grade_item (policy_id, student_id, component_key) COMMENT '同一方案同一学生同一维度唯一',
    KEY idx_grade_items_student_id (student_id) COMMENT '学生ID索引',
    KEY idx_grade_items_policy_id (policy_id) COMMENT '方案ID索引',
    CONSTRAINT fk_grade_items_policy FOREIGN KEY (policy_id) REFERENCES grade_policies(id) ON DELETE CASCADE,
    CONSTRAINT fk_grade_items_student FOREIGN KEY (student_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_grade_items_grader FOREIGN KEY (grader_id) REFERENCES users(id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='成绩明细项表';;

-- grade_item_changes（V53：成绩手动调整留痕；只追加，不改 grade_items）
CREATE TABLE grade_item_changes (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    item_id BIGINT NULL COMMENT '成绩项ID；首次录入时为新插入行ID',
    policy_id BIGINT NOT NULL COMMENT '成绩方案ID',
    course_id BIGINT NOT NULL COMMENT '课程ID（冗余，便于按课程查调整记录）',
    student_id BIGINT NOT NULL COMMENT '学生ID',
    component_key VARCHAR(64) NOT NULL COMMENT '成绩维度键',
    old_score DECIMAL(5,2) NULL COMMENT '调整前分数；首次录入为 NULL',
    new_score DECIMAL(5,2) NULL COMMENT '调整后分数',
    operator_id BIGINT NULL COMMENT '操作人ID',
    reason VARCHAR(500) NULL COMMENT '调整原因（取录入备注）',
    created_at DATETIME NOT NULL COMMENT '发生时间',
    PRIMARY KEY (id),
    KEY idx_gic_course_time (course_id, created_at) COMMENT '课程-时间索引',
    KEY idx_gic_item (item_id) COMMENT '成绩项索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='成绩手动调整留痕';;

-- ── 2.12 迁移回补表（V8 / V9 / V10，2026-10-17 同步）──
-- 这三张表由 V8/V9/V10 新建，本脚本此前未收录：任何走 index.sql 建库的环境
-- （开发全量初始化、CI eval-nightly）都不会有它们，而实体与查询已按迁移后的列写。
-- 与 db/migration 保持同源 DDL，差异仅限本脚本的语句收尾风格。

-- semesters（V9）
CREATE TABLE semesters (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    name VARCHAR(64) NOT NULL COMMENT '学期名称，如 2026-2027-1',
    start_date DATE NOT NULL COMMENT '开始日期',
    end_date DATE NOT NULL COMMENT '结束日期',
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE-在册；ARCHIVED-已归档',
    archived_at DATETIME NULL COMMENT '归档时间（未归档为空）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_semesters_name (name) COMMENT '学期名唯一，防重名注册',
    KEY idx_semesters_status_end (status, end_date) COMMENT '归档过期学期的扫描索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学期注册表（2026-10-13 新增，角色矩阵①②）';;

-- ai_call_logs（V8）
CREATE TABLE ai_call_logs (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id BIGINT NULL COMMENT '调用者用户ID；未认证为空',
    course_id BIGINT NULL COMMENT '关联课程ID；NULL 表示未绑定课程（通识问答/作文批改等）',
    scene VARCHAR(32) NOT NULL COMMENT '业务场景：QA_ASK/QA_CONTINUE/ESSAY_CORRECT/ESSAY_POLISH/QUESTION_RECOMMEND/LEARNING_RECOMMEND/WEAK_POINTS/LEARNING_ADVICE/LEARNING_PATH/PERSONALIZED_PATH/GRAPH_EXTRACT/QUESTION_GENERATE',
    trace_id VARCHAR(64) NULL COMMENT '一次 AI 交互的追溯ID；同一次问答的多次模型调用共用',
    provider VARCHAR(32) NULL COMMENT 'LLM 供应商：deepseek/openai/qwen；未配置任何 Key 时为空',
    model VARCHAR(100) NULL COMMENT '实际使用的模型名；同一供应商可切换模型，未配置为空',
    fallback_used TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否触发主供应商回落本机 Ollama（0/1）',
    fallback_reason VARCHAR(255) NULL COMMENT '回落原因（失败类别+上游摘要，截断255）',
    retrieval_mode VARCHAR(32) NULL COMMENT '检索模式：ENGINE / LOCAL / NONE；非检索场景为空',
    source_count INT NULL COMMENT '本次检索命中的来源数（含文档片段与图谱知识点）；非检索场景为空',
    source_ids_json VARCHAR(1024) NULL COMMENT '来源 ID 列表 JSON（最多 20 个，截断 1024 字符）',
    prompt_key VARCHAR(64) NULL COMMENT '提示词登记键（对应 prompts/prompt-registry.json）',
    prompt_version VARCHAR(32) NULL COMMENT '提示词语义版本（如 1.0.0）',
    prompt_tokens INT NOT NULL DEFAULT 0 COMMENT '输入 token 估算（1 token≈1.5 字符，与 AiQuotaService 同口径）',
    completion_tokens INT NOT NULL DEFAULT 0 COMMENT '输出 token 估算',
    duration_ms INT NULL COMMENT 'AI 调用耗时(ms)；未计时为空',
    success TINYINT(1) NOT NULL DEFAULT 1 COMMENT '1-成功；0-失败或降级为兜底文案',
    error_msg VARCHAR(255) NULL COMMENT '失败原因（截断 255 字符）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '调用时间',
    PRIMARY KEY (id),
    KEY idx_course_created (course_id, created_at) COMMENT '按课程聚合 AI 用量的主查询索引',
    KEY idx_user_created (user_id, created_at) COMMENT '按用户聚合',
    KEY idx_created_at (created_at) COMMENT '按时间窗过滤',
    KEY idx_scene (scene) COMMENT '按场景下钻',
    KEY idx_ai_call_logs_trace_id (trace_id) COMMENT '按答案追溯ID反查调用链'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 调用日志表（跨课程 AI 统计唯一数据源，自 2026-10-13 起埋点，历史不可回填）';;

-- ai_model_prices（V78，SC-07 成本看板）
CREATE TABLE ai_model_prices (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    model VARCHAR(128) NOT NULL COMMENT '模型名（与 ai_call_logs.model 对齐，唯一）',
    provider VARCHAR(64) NULL COMMENT '供应商；仅用于展示，价格按模型唯一',
    input_per_1k DECIMAL(12,6) NOT NULL DEFAULT 0 COMMENT '输入单价：元/千 token',
    output_per_1k DECIMAL(12,6) NOT NULL DEFAULT 0 COMMENT '输出单价：元/千 token',
    currency VARCHAR(8) NOT NULL DEFAULT 'CNY' COMMENT '币种（当前仅 CNY）',
    updated_by BIGINT NULL COMMENT '最后修改人',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_model_prices_model (model) COMMENT '模型唯一'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 模型单价（成本看板按实际 token 现算）';;

-- ai_generation_restrictions（V10）
CREATE TABLE ai_generation_restrictions (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id BIGINT NOT NULL COMMENT '被限制的教师用户ID（users.id）',
    reason VARCHAR(255) NULL COMMENT '限制原因（管理员填写，展示给被限制者）',
    restricted_by BIGINT NULL COMMENT '操作管理员ID（留痕）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入名单时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_generation_restrictions_user (user_id) COMMENT '同一教师只保留一条名单记录',
    KEY idx_ai_generation_restrictions_created (created_at) COMMENT '按加入时间排序'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教师 AI 出题限制名单（2026-10-13 新增，角色矩阵④修订）';;

-- ====================================================================
-- V85 知识图谱候选隔离区、审核批次与发布版本（X-01 Phase B）
-- ====================================================================
CREATE TABLE knowledge_graph_candidate_batches (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    batch_key VARCHAR(128) NOT NULL,
    input_manifest_json JSON NOT NULL,
    extractor VARCHAR(32) NOT NULL,
    model_name VARCHAR(128) NULL,
    prompt_version VARCHAR(128) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'CREATED',
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_kg_candidate_batch_course_key (course_id, batch_key),
    KEY idx_kg_candidate_batch_course_status (course_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识图谱候选导入批次（隔离区，不写生产图）';

CREATE TABLE knowledge_graph_candidates (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    batch_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    entity_type VARCHAR(16) NOT NULL,
    candidate_key VARCHAR(255) NOT NULL,
    payload_json JSON NOT NULL,
    source_refs_json JSON NOT NULL,
    extractor VARCHAR(32) NOT NULL,
    model_name VARCHAR(128) NULL,
    prompt_version VARCHAR(128) NULL,
    confidence DECIMAL(5,4) NULL,
    dedup_key VARCHAR(255) NOT NULL,
    merge_of BIGINT NULL,
    review_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME NULL,
    review_note VARCHAR(512) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_kg_candidate_batch_key (batch_id, candidate_key),
    KEY idx_kg_candidate_course_status (course_id, review_status),
    KEY idx_kg_candidate_dedup (batch_id, dedup_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识图谱候选知识点/关系（隔离区，审核通过后才可发布）';

CREATE TABLE knowledge_graph_versions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    version_no INT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    source_batch_id BIGINT NULL,
    manifest_json JSON NOT NULL,
    node_count INT NOT NULL DEFAULT 0,
    relation_count INT NOT NULL DEFAULT 0,
    created_by BIGINT NULL,
    published_at DATETIME NULL,
    rolled_back_from BIGINT NULL,
    note VARCHAR(512) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_kg_version_course_no (course_id, version_no),
    KEY idx_kg_version_course_status (course_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识图谱发布版本（含节点/关系完整快照，支持回滚）';

-- ====================================================================
-- V89 AI 场景质量/成本阈值（X-06-5）
-- ====================================================================
CREATE TABLE ai_scene_thresholds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    scene VARCHAR(32) NOT NULL,
    min_success_rate DECIMAL(5,4) NULL COMMENT '成功率下限（0~1）',
    max_avg_duration_ms INT NULL COMMENT '平均耗时上限（毫秒）',
    max_fallback_rate DECIMAL(5,4) NULL COMMENT '回落率上限（0~1）',
    max_daily_cost DECIMAL(12,4) NULL COMMENT '日均成本上限（按当前模型单价估算）',
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    updated_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_ai_scene_thresholds_scene (scene)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 场景质量/成本阈值（X-06-5）';

INSERT INTO ai_scene_thresholds (scene, min_success_rate, max_avg_duration_ms, max_fallback_rate, max_daily_cost, enabled) VALUES
('QA_ASK', 0.9000, 20000, 0.3000, 10.0000, 1),
('QA_STREAM', 0.9000, 30000, 0.3000, 10.0000, 1),
('QA_GLOBAL', 0.9000, 20000, 0.3000, 10.0000, 1),
('QUESTION_GENERATE', 0.9000, 30000, 0.3000, 10.0000, 1),
('ESSAY_CORRECT', 0.9000, 15000, 0.3000, 10.0000, 1),
('LEARNING_ADVICE', 0.9000, 30000, 0.3000, 10.0000, 1),
('WEAK_POINTS', 0.9000, 30000, 0.3000, 10.0000, 1);

-- ====================================================================
-- V90 AI 分层提示日志（X-05）
-- ====================================================================
CREATE TABLE ai_hint_logs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NULL COMMENT '请求学生ID',
    course_id BIGINT NULL COMMENT '归属课程ID',
    question VARCHAR(500) NOT NULL COMMENT '学生原始问题',
    level TINYINT NOT NULL COMMENT '提示层级：1=思路 2=关键步骤 3=完整解析',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_ai_hint_logs_user_time (user_id, created_at),
    KEY idx_ai_hint_logs_course_time (course_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 分层提示使用日志（X-05）';

INSERT INTO ai_scene_thresholds (scene, min_success_rate, max_avg_duration_ms, max_fallback_rate, max_daily_cost, enabled) VALUES
('HINT_L1', 0.9000, 30000, 0.3000, 10.0000, 1),
('HINT_L2', 0.9000, 30000, 0.3000, 10.0000, 1),
('HINT_L3', 0.9000, 30000, 0.3000, 10.0000, 1);

-- ====================================================================
-- V91 学习数据飞轮推荐事件（X-04）
-- ====================================================================
CREATE TABLE learning_recommendation_events (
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

-- ====================================================================
-- Phase 3: 交叉外键约束（表创建完成后补充）
-- ====================================================================

ALTER TABLE users ADD CONSTRAINT fk_users_admin_class FOREIGN KEY (admin_class_id) REFERENCES admin_classes(id) ON DELETE SET NULL;

-- ====================================================================
-- Phase 4: 初始化种子数据
-- ====================================================================
-- ⚠️ 安全警告：以下种子用户密码均为 "123456"（BCrypt 加密），
--    仅适用于本地开发环境。生产部署前必须：
--    1) 在数据库直接执行 UPDATE 修改密码哈希
--    2) 或通过系统提供的接口重置密码
--    3) 或添加首次登录强制修改密码逻辑
-- ====================================================================
-- ====================================================================

-- 初始化数据
-- ============================================================

-- 1. 用户数据
-- ============================================================
-- 【安全警告 ⚠】以下演示账号密码（123456）仅供开发/测试环境使用！
-- 生产环境部署前必须执行以下操作：
--   1. 删除或注释掉以下演示用户 INSERT 语句
--   2. 通过系统注册页面或管理后台重新创建管理员账号（使用强密码）
--   3. 确保所有用户密码符合复杂度要求（≥8位，含大小写字母、数字、特殊字符）
-- 使用弱密码或演示账号上生产将导致严重的安全风险！
-- ============================================================
-- 所有用户默认密码：123456（BCrypt加密）
INSERT INTO users (id, email, username, password, full_name, role, is_active, is_verified, phone, student_id, major, grade, department, title) VALUES
(1, 'admin@aicourse.com', 'admin', '$2a$10$JiGc4/6C64A/jcAODg4JpOwB6z3KbNxAJnRsYLJAl/BHNBfsuU4tq', '系统管理员', 'ADMIN', 1, 1, '13800000001', NULL, NULL, NULL, NULL, NULL),
(2, 'teacher@aicourse.com', 'teacher', '$2a$10$JiGc4/6C64A/jcAODg4JpOwB6z3KbNxAJnRsYLJAl/BHNBfsuU4tq', '张教授', 'TEACHER', 1, 1, '13800000002', NULL, NULL, NULL, '计算机学院', '教授'),
(3, 'teacher2@aicourse.com', 'teacher2', '$2a$10$JiGc4/6C64A/jcAODg4JpOwB6z3KbNxAJnRsYLJAl/BHNBfsuU4tq', '李副教授', 'TEACHER', 1, 1, '13800000003', NULL, NULL, NULL, '数学学院', '副教授'),
(4, 'student@aicourse.com', 'student', '$2a$10$JiGc4/6C64A/jcAODg4JpOwB6z3KbNxAJnRsYLJAl/BHNBfsuU4tq', '王同学', 'STUDENT', 1, 1, '13800000004', '2024001', '计算机科学', '大一', NULL, NULL),
(5, 'student2@aicourse.com', 'student2', '$2a$10$JiGc4/6C64A/jcAODg4JpOwB6z3KbNxAJnRsYLJAl/BHNBfsuU4tq', '赵同学', 'STUDENT', 1, 1, '13800000005', '2024002', '计算机科学', '大一', NULL, NULL),
(6, 'student3@aicourse.com', 'student3', '$2a$10$JiGc4/6C64A/jcAODg4JpOwB6z3KbNxAJnRsYLJAl/BHNBfsuU4tq', '刘同学', 'STUDENT', 1, 1, '13800000006', '2024003', '软件工程', '大一', NULL, NULL),
(7, 'student4@aicourse.com', 'student4', '$2a$10$JiGc4/6C64A/jcAODg4JpOwB6z3KbNxAJnRsYLJAl/BHNBfsuU4tq', '陈同学', 'STUDENT', 1, 1, '13800000007', '2024004', '软件工程', '大一', NULL, NULL),
(8, 'student5@aicourse.com', 'student5', '$2a$10$JiGc4/6C64A/jcAODg4JpOwB6z3KbNxAJnRsYLJAl/BHNBfsuU4tq', '杨同学', 'STUDENT', 1, 1, '13800000008', '2024005', '人工智能', '大一', NULL, NULL);

-- 1.1 组织根（V12）：单校部署恰一行；仅作组织容器，不代表旧自由文本映射结果
INSERT INTO schools (id, code, name, status) VALUES (1, 'DEFAULT', '默认学校', 'ACTIVE');

-- 1.2 管理员作用域回填（V12）：存量 ADMIN 默认校级，行为与改造前一致
UPDATE users SET admin_scope = 'SCHOOL', school_id = 1 WHERE role = 'ADMIN';

-- 2. 行政班数据（V14 迁移内已含 colleges/majors/admin_classes 种子；此处不再维护旧 classrooms）
-- 学生归属统一写入 users.admin_class_id，见 V14 / V29。

-- 3. 课程数据
INSERT INTO courses (id, name, code, description, credits, teacher_id, status, approval_status, enrollment_type, category, difficulty) VALUES
(1, 'Python程序设计', 'CS101', 'Python编程语言基础课程，适合零基础学生', 3.00, 2, 'active', 'APPROVED', 'FREE', '计算机', '入门'),
(2, '数据结构与算法', 'CS201', '数据结构与算法核心课程，涵盖常见数据结构和算法设计', 4.00, 2, 'active', 'APPROVED', 'APPROVAL', '计算机', '困难'),
(3, '机器学习基础', 'CS301', '机器学习入门课程，介绍基本概念和常用算法', 3.00, 2, 'active', 'APPROVED', 'APPROVAL', '计算机', '中等'),
(4, '高等数学A', 'MATH101', '高等数学基础课程，包含微积分、线性代数等内容', 5.00, 3, 'active', 'APPROVED', 'FREE', '数学', '中等'),
(5, 'Web前端开发', 'CS102', 'Web前端开发技术课程，涵盖HTML/CSS/JavaScript', 3.00, 2, 'active', 'APPROVED', 'FREE', '计算机', '中等'),
(6, '数据库原理与应用', 'CS202', '数据库系统原理及SQL实践课程', 3.00, 2, 'active', 'APPROVED', 'FREE', '计算机', '中等');

-- 4. 选课数据
INSERT INTO course_enrollments (student_id, course_id, approval_status) VALUES
-- student (id=4) 选了Python、数据结构、机器学习
(4, 1, 'APPROVED'),
(4, 2, 'APPROVED'),
(4, 3, 'APPROVED'),
-- student2 (id=5) 选了Python、数据结构
(5, 1, 'APPROVED'),
(5, 2, 'APPROVED'),
-- student3 (id=6) 选了机器学习、Web前端
(6, 3, 'APPROVED'),
(6, 5, 'APPROVED'),
-- student4 (id=7) 选了数据库、高等数学
(7, 6, 'APPROVED'),
(7, 4, 'APPROVED'),
-- student5 (id=8) 选了Python、机器学习
(8, 1, 'APPROVED'),
(8, 3, 'APPROVED');

-- 5. 角色权限数据
-- ADMIN角色权限
INSERT INTO role_permissions (role, permission_key, permission_name, permission_type, sort_order) VALUES
('ADMIN', 'user:manage', '用户管理', 'MENU', 1),
('ADMIN', 'course:manage', '课程管理', 'MENU', 2),
('ADMIN', 'course:approve', '课程审批', 'MENU', 3),
('ADMIN', 'exam:manage', '考试管理', 'MENU', 4),
('ADMIN', 'question:manage', '题库管理', 'MENU', 5),
('ADMIN', 'system:config', '系统配置', 'MENU', 6),
('ADMIN', 'system:log', '系统日志', 'MENU', 7),
('ADMIN', 'system:backup', '系统备份', 'MENU', 8),
('ADMIN', 'analytics:view', '数据分析', 'MENU', 9),
('ADMIN', 'notification:manage', '通知管理', 'MENU', 10),
('ADMIN', 'permission:manage', '权限管理', 'MENU', 11);

-- TEACHER角色权限
INSERT INTO role_permissions (role, permission_key, permission_name, permission_type, sort_order) VALUES
('TEACHER', 'course:own', '我的课程', 'MENU', 1),
('TEACHER', 'course:view', '课程查看', 'MENU', 2),
('TEACHER', 'exam:own', '我的考试', 'MENU', 3),
('TEACHER', 'question:own', '我的题库', 'MENU', 4),
('TEACHER', 'knowledge:manage', '知识点管理', 'MENU', 5),
('TEACHER', 'task:manage', '任务管理', 'MENU', 6),
('TEACHER', 'submission:grade', '作业批改', 'MENU', 7),
('TEACHER', 'analytics:view', '数据分析', 'MENU', 8),
('TEACHER', 'ai:use', 'AI功能', 'MENU', 9);

-- STUDENT角色权限
INSERT INTO role_permissions (role, permission_key, permission_name, permission_type, sort_order) VALUES
('STUDENT', 'course:view', '课程查看', 'MENU', 1),
('STUDENT', 'course:enroll', '课程选课', 'MENU', 2),
('STUDENT', 'exam:take', '参加考试', 'MENU', 3),
('STUDENT', 'task:submit', '提交作业', 'MENU', 4),
('STUDENT', 'learning:view', '学习记录', 'MENU', 5),
('STUDENT', 'wrong-question:own', '我的错题', 'MENU', 6),
('STUDENT', 'ai:use', 'AI功能', 'MENU', 7),
('STUDENT', 'notification:view', '通知查看', 'MENU', 8);

-- 6. 系统配置数据
INSERT INTO system_configs (config_key, config_value, config_group, config_type, description, is_public, sort_order) VALUES
('site_name', 'AI智能课程平台', 'basic', 'STRING', '站点名称', 1, 1),
('site_description', '基于AI的智能在线教育平台', 'basic', 'STRING', '站点描述', 1, 2),
('ai_model', 'deepseek-chat', 'ai', 'STRING', 'AI模型名称', 0, 1),
('ai_api_key', '', 'ai', 'STRING', 'AI API密钥', 0, 2),
('ai.provider', 'deepseek', 'ai', 'STRING', '当前启用的LLM供应商（运行时热切换：deepseek/openai/qwen）', 0, 0),
('max_upload_size', '100', 'system', 'NUMBER', '最大上传文件大小(MB)', 0, 1),
-- 在线监考（考试防作弊）动态阈值配置：管理员可在治理页调控
('proctor.threshold.high', '6', 'proctor', 'NUMBER', '风险评分达到该值判定为高风险(HIGH)', 0, 1),
('proctor.threshold.medium', '3', 'proctor', 'NUMBER', '风险评分达到该值判定为中风险(MEDIUM)', 0, 2),
('proctor.weight.low', '1', 'proctor', 'NUMBER', 'LOW级事件计入风险评分的权重', 0, 3),
('proctor.weight.medium', '2', 'proctor', 'NUMBER', 'MEDIUM级事件计入风险评分的权重', 0, 4),
('proctor.weight.high', '3', 'proctor', 'NUMBER', 'HIGH级事件计入风险评分的权重', 0, 5),
('ai.service.enabled', 'true', 'ai', 'BOOLEAN', 'AI 服务总开关：false 时问答/生成统一返回 503（运行时生效，无需重启）', 0, 10),
('ai.safety.enabled', 'true', 'ai', 'BOOLEAN', 'AI 提问内容策略开关：false 时不做词表拦截', 0, 11),
('ai.safety.blocked-terms', '', 'ai', 'STRING', 'AI 提问拦截词（英文逗号/换行分隔，不区分大小写；为空不拦截）', 0, 12);

-- 7. 通知数据 - 给每个学生创建欢迎通知
INSERT INTO notifications (user_id, title, content, category, type, is_read, priority) VALUES
(4, '欢迎加入AI智能课程平台', '王同学，欢迎加入AI智能课程平台！在这里你可以选课、学习、参加考试，体验AI辅助学习的乐趣。', 'system', 'SYSTEM', 0, 'normal'),
(5, '欢迎加入AI智能课程平台', '赵同学，欢迎加入AI智能课程平台！在这里你可以选课、学习、参加考试，体验AI辅助学习的乐趣。', 'system', 'SYSTEM', 0, 'normal'),
(6, '欢迎加入AI智能课程平台', '刘同学，欢迎加入AI智能课程平台！在这里你可以选课、学习、参加考试，体验AI辅助学习的乐趣。', 'system', 'SYSTEM', 0, 'normal'),
(7, '欢迎加入AI智能课程平台', '陈同学，欢迎加入AI智能课程平台！在这里你可以选课、学习、参加考试，体验AI辅助学习的乐趣。', 'system', 'SYSTEM', 0, 'normal'),
(8, '欢迎加入AI智能课程平台', '杨同学，欢迎加入AI智能课程平台！在这里你可以选课、学习、参加考试，体验AI辅助学习的乐趣。', 'system', 'SYSTEM', 0, 'normal');

-- ====================================================================
-- Phase 3: 性能索引优化（高频查询加速）
-- ====================================================================
-- users表：username + full_name + email 全文搜索索引（解决 LIKE '%keyword%' 全表扫描）
ALTER TABLE users ADD FULLTEXT INDEX ft_users_search (username, full_name, email);

-- courses表：category + status 复合索引（按分类和状态筛选课程）
ALTER TABLE courses ADD INDEX idx_courses_category_status (category, status);

-- submissions表：task_id + student_id 复合索引（按任务和学生查提交记录）
ALTER TABLE submissions ADD INDEX idx_submissions_task_student (task_id, student_id);

-- questions表：course_id + type 复合索引（按课程和题型查询题目）
ALTER TABLE questions ADD INDEX idx_questions_course_type (course_id, type);

-- announcements（WP8/V16：公告表，扇出到 notifications）
DROP TABLE IF EXISTS announcement_reads;
DROP TABLE IF EXISTS announcement_attachments;
DROP TABLE IF EXISTS announcements;
CREATE TABLE announcements (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '公告ID，主键自增',
  course_id BIGINT NULL COMMENT '课程目标（与教学班/行政班目标互斥）',
  teaching_class_id BIGINT NULL COMMENT '教学班目标（与课程/行政班目标互斥）',
  admin_class_id BIGINT NULL COMMENT '行政班目标（与课程/教学班目标互斥，班主任发布）',
  related_type VARCHAR(32) NULL COMMENT '关联业务类型：TASK/EXAM/RESOURCE',
  related_id BIGINT NULL COMMENT '关联业务ID',
  title VARCHAR(200) NOT NULL COMMENT '公告标题',
  content TEXT NOT NULL COMMENT '公告正文',
  publisher_id BIGINT NOT NULL COMMENT '发布人ID',
  publisher_role VARCHAR(16) NOT NULL COMMENT '发布人角色：TEACHER/ADVISOR/ADMIN',
  status VARCHAR(16) NOT NULL DEFAULT 'PUBLISHED' COMMENT '发布状态：PUBLISHED/SCHEDULED/WITHDRAWN',
  pinned TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否置顶',
  publish_at DATETIME NULL COMMENT '生效发布时间',
  updated_by BIGINT NULL COMMENT '最近编辑人',
  withdrawn_at DATETIME NULL COMMENT '撤回时间',
  withdrawn_by BIGINT NULL COMMENT '撤回操作人',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_ann_course (course_id) COMMENT '课程维度列表',
  KEY idx_ann_tc (teaching_class_id) COMMENT '教学班维度列表',
  KEY idx_ann_ac (admin_class_id) COMMENT '行政班维度列表',
  KEY idx_announcements_related (related_type, related_id) COMMENT '公告关联业务反查',
  KEY idx_announcements_status_publish_at (status, publish_at) COMMENT '定时发布与状态过滤',
  KEY idx_announcements_pinned_created (pinned, created_at) COMMENT '置顶排序'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='公告表（WP8，扇出到 notifications）';

CREATE TABLE announcement_attachments (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  announcement_id BIGINT NOT NULL COMMENT '公告ID',
  file_name VARCHAR(255) NOT NULL COMMENT '展示文件名',
  file_url VARCHAR(500) NOT NULL COMMENT '下载地址（/uploads/**）',
  file_size BIGINT NOT NULL DEFAULT 0 COMMENT '文件字节数',
  sort_order INT NOT NULL DEFAULT 0 COMMENT '展示顺序',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_announcement_attachments_announcement (announcement_id, sort_order) COMMENT '按公告取附件',
  CONSTRAINT fk_announcement_attachments_announcement FOREIGN KEY (announcement_id) REFERENCES announcements (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='公告附件';

CREATE TABLE announcement_reads (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  announcement_id BIGINT NOT NULL COMMENT '公告ID',
  user_id BIGINT NOT NULL COMMENT '阅读人',
  read_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次阅读时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_announcement_read (announcement_id, user_id) COMMENT '同一用户同一公告只记一次',
  KEY idx_announcement_reads_user (user_id, read_at) COMMENT '用户已读列表',
  CONSTRAINT fk_announcement_reads_announcement FOREIGN KEY (announcement_id) REFERENCES announcements (id) ON DELETE CASCADE,
  CONSTRAINT fk_announcement_reads_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='公告独立已读记录';
-- ====================================================================
-- V47（2026-12-05）：完成态统一到 chapter_item_progress —— 历史完成态回填
-- ====================================================================
-- 与 db/migration/V47__unify_completion_state.sql 同源（幂等，重复执行不报错、不重复插入）。
-- 旧表 task_completions / learning_records 保留为只读历史，不再参与完成判定；
-- 迁移之后才对账出任务点的课程，由 LegacyCompletionBackfillComponent 在对账时补搬。

-- 回填 A：旧完成表 task_completions（completed = 1）→ 作业型任务点
INSERT INTO chapter_item_progress
    (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
     dwell_seconds, completed, completed_at, created_at, updated_at)
SELECT tc.student_id,
       ci.course_id,
       ci.chapter_id,
       ci.id,
       COALESCE(tc.watched_duration, 0),
       COALESCE(tc.last_position, 0),
       COALESCE(tc.total_duration, 0),
       0,
       1,
       COALESCE(tc.completed_at, tc.updated_at, tc.created_at, CURRENT_TIMESTAMP),
       COALESCE(tc.created_at, CURRENT_TIMESTAMP),
       COALESCE(tc.updated_at, CURRENT_TIMESTAMP)
FROM task_completions tc
JOIN users u ON u.id = tc.student_id
JOIN chapter_items ci ON ci.task_id = tc.task_id
WHERE tc.completed = 1
ON DUPLICATE KEY UPDATE
    chapter_item_progress.completed = 1,
    chapter_item_progress.completed_at =
        COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
    chapter_item_progress.watched_seconds =
        GREATEST(chapter_item_progress.watched_seconds, VALUES(watched_seconds)),
    chapter_item_progress.last_position =
        GREATEST(chapter_item_progress.last_position, VALUES(last_position)),
    chapter_item_progress.total_duration =
        GREATEST(chapter_item_progress.total_duration, VALUES(total_duration)),
    chapter_item_progress.updated_at = VALUES(updated_at);

-- 回填 B：learning_records 的 complete 行为 → 该章节的 PAGE 型任务点
INSERT INTO chapter_item_progress
    (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
     dwell_seconds, completed, completed_at, created_at, updated_at)
SELECT lr.user_id,
       ci.course_id,
       ci.chapter_id,
       ci.id,
       0,
       0,
       0,
       COALESCE(lr.duration, 0),
       1,
       COALESCE(lr.created_at, CURRENT_TIMESTAMP),
       COALESCE(lr.created_at, CURRENT_TIMESTAMP),
       COALESCE(lr.created_at, CURRENT_TIMESTAMP)
FROM learning_records lr
JOIN users u ON u.id = lr.user_id
JOIN chapter_items ci
  ON ci.chapter_id = lr.chapter_id
 AND ci.item_type = 'PAGE'
 AND ci.is_published = 1
WHERE lr.action_type = 'complete'
  AND lr.chapter_id IS NOT NULL
ON DUPLICATE KEY UPDATE
    chapter_item_progress.completed = 1,
    chapter_item_progress.completed_at =
        COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
    chapter_item_progress.dwell_seconds =
        GREATEST(chapter_item_progress.dwell_seconds, VALUES(dwell_seconds)),
    chapter_item_progress.updated_at = VALUES(updated_at);

-- 任务评分量规分项（V65）
DROP TABLE IF EXISTS task_rubric_criteria;
CREATE TABLE IF NOT EXISTS task_rubric_criteria (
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

-- AI 助手配置（V66）：唯一默认助手 + 用户个人助手
DROP TABLE IF EXISTS ai_assistants;
CREATE TABLE IF NOT EXISTS ai_assistants (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    name VARCHAR(60) NOT NULL COMMENT '助手名称',
    scope VARCHAR(16) NOT NULL DEFAULT 'PERSONAL' COMMENT 'DEFAULT-管理员默认；PERSONAL-用户自建',
    is_default TINYINT(1) NULL DEFAULT NULL COMMENT '1-唯一默认助手；NULL-非默认',
    owner_user_id BIGINT NULL COMMENT '个人助手创建者；默认助手为空',
    avatar_url VARCHAR(255) NULL COMMENT '头像地址；为空时统一使用平台 Logo',
    persona VARCHAR(1000) NULL COMMENT '人设',
    system_prompt VARCHAR(4000) NULL COMMENT '系统提示词',
    api_provider VARCHAR(32) NOT NULL DEFAULT 'inherit' COMMENT 'inherit/deepseek/openai/qwen/ollama',
    api_base_url VARCHAR(255) NULL COMMENT 'API Base URL；空表示继承服务端配置',
    api_model VARCHAR(80) NULL COMMENT '模型名；空表示继承服务端配置',
    api_key_cipher VARCHAR(512) NULL COMMENT 'API Key 密文（AES-GCM）；接口不回传明文',
    temperature DECIMAL(3,2) NOT NULL DEFAULT 0.70 COMMENT '采样温度 0.00-2.00',
    max_tokens INT NOT NULL DEFAULT 2048 COMMENT '单次最大输出 token',
    history_limit INT NOT NULL DEFAULT 20 COMMENT '随请求携带的历史消息条数 0-40',
    enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '1-启用；0-停用',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_assistant_default (is_default),
    KEY idx_ai_assistant_owner (owner_user_id, enabled, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = 'AI 助手配置（默认助手全局一致，个人助手仅创建者可见）';

INSERT INTO ai_assistants
    (name, scope, is_default, owner_user_id, avatar_url, persona, system_prompt,
     api_provider, api_base_url, api_model, api_key_cipher,
     temperature, max_tokens, history_limit, enabled)
SELECT 'AI 助教', 'DEFAULT', 1, NULL, NULL,
       '耐心、严谨的课程学习助手，先讲清概念再给例子。',
       '你是课程 AI 助教。回答必须准确、简洁，优先依据课程资料与知识图谱；资料不足时明确说明，不编造事实。',
       'inherit', NULL, NULL, NULL, 0.70, 2048, 20, 1
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM ai_assistants WHERE scope = 'DEFAULT' AND is_default = 1
);

-- 回填 C：作业提交记录 submissions（非草稿）→ 作业型任务点INSERT INTO chapter_item_progress
    (student_id, course_id, chapter_id, item_id, watched_seconds, last_position, total_duration,
     dwell_seconds, completed, completed_at, created_at, updated_at)
SELECT s.student_id,
       ci.course_id,
       ci.chapter_id,
       ci.id,
       0,
       0,
       0,
       0,
       1,
       COALESCE(s.submitted_at, s.created_at, CURRENT_TIMESTAMP),
       COALESCE(s.created_at, CURRENT_TIMESTAMP),
       COALESCE(s.updated_at, s.created_at, CURRENT_TIMESTAMP)
FROM submissions s
JOIN users u ON u.id = s.student_id
JOIN chapter_items ci ON ci.task_id = s.task_id
WHERE s.status <> 'DRAFT'
ON DUPLICATE KEY UPDATE
    chapter_item_progress.completed = 1,
    chapter_item_progress.completed_at =
        COALESCE(chapter_item_progress.completed_at, VALUES(completed_at)),
    chapter_item_progress.updated_at = VALUES(updated_at);


-- ====================================================================
-- V70__classroom_quiz.sql（随堂练习，L1-05）
-- ====================================================================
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
  KEY idx_classroom_quiz_course (course_id, status, started_at) COMMENT '课程列表与成绩聚合',
    teaching_class_id BIGINT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='随堂练习活动（L1-05）';;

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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='随堂练习作答（L1-05）';;

-- V72（2026-12-12）：作业自评/互评（L0-05）
DROP TABLE IF EXISTS peer_review_flags;
DROP TABLE IF EXISTS peer_review_assignments;
DROP TABLE IF EXISTS peer_review_configs;
CREATE TABLE peer_review_configs (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  task_id BIGINT NOT NULL COMMENT '任务ID（tasks.id）',
  enabled TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否启用：0-关闭 1-启用（默认关闭）',
  self_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '自评权重（百分比）',
  peer_weight DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '互评权重（百分比）',
  reviewer_count INT NOT NULL DEFAULT 2 COMMENT '每份提交分配的互评人数（1-5）',
  anonymous TINYINT(1) NOT NULL DEFAULT 1 COMMENT '互评是否匿名（当前恒为1）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_peer_review_config_task (task_id) COMMENT '一个任务一份配置',
    group_weight DECIMAL(5,2) NOT NULL DEFAULT 0,
    intergroup_weight DECIMAL(5,2) NOT NULL DEFAULT 0,
    teacher_weight DECIMAL(5,2) NOT NULL DEFAULT 90
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务自评/互评配置（L0-05）';;

CREATE TABLE peer_review_assignments (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  task_id BIGINT NOT NULL COMMENT '任务ID（tasks.id）',
  submission_id BIGINT NOT NULL COMMENT '被评提交ID（submissions.id）',
  reviewer_id BIGINT NOT NULL COMMENT '评价人ID（users.id；自评时为提交人本人）',
  submitter_id BIGINT NOT NULL COMMENT '提交人ID（仅教师侧可见）',
  is_self TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否自评',
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUBMITTED/VOIDED',
  score DECIMAL(6,2) NULL COMMENT '评价总分',
  comment VARCHAR(1000) NULL COMMENT '评语',
  time_spent_seconds INT NULL COMMENT '评价耗时（秒）',
  submitted_at DATETIME NULL COMMENT '提交时间',
  void_reason VARCHAR(255) NULL COMMENT '作废原因',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_peer_review_assignment (task_id, submission_id, reviewer_id) COMMENT '同一份提交同一评价人唯一',
  KEY idx_peer_review_reviewer (task_id, reviewer_id, status) COMMENT '学生我的评价',
  KEY idx_peer_review_submission (task_id, submission_id, status) COMMENT '作与汇总'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务自评/互评分派与评价记录（L0-05）';;

CREATE TABLE peer_review_flags (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  assignment_id BIGINT NOT NULL COMMENT '分派ID（peer_review_assignments.id）',
  flag_type VARCHAR(16) NOT NULL COMMENT 'DEVIATION/TOO_SHORT/TOO_FAST/OUTLIER',
  detail VARCHAR(255) NULL COMMENT '说明',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_peer_review_flag (assignment_id, flag_type) COMMENT '同一评价同类异常只记一次'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='互评质量异常标记（L0-05）';;
-- D-06 开放 API / Webhook / 多租户扩展点
-- 仅新增表带 tenant_id（默认 1=default），不回改既有业务表；单校主链保持 default 租户。
CREATE TABLE tenants (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(64) NOT NULL COMMENT '租户编码',
    name VARCHAR(128) NOT NULL COMMENT '租户名称',
    is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    UNIQUE KEY uk_tenants_code (code),
    max_courses INT NOT NULL DEFAULT 100,
    max_users INT NOT NULL DEFAULT 1000
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '租户（多租户扩展点）';

INSERT INTO tenants (id, code, name, is_active) VALUES (1, 'default', '默认租户', 1);

CREATE TABLE open_api_keys (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '租户ID（tenants.id）',
    name VARCHAR(128) NOT NULL COMMENT '密钥名称/用途',
    key_prefix VARCHAR(24) NOT NULL COMMENT '密钥前缀（仅用于展示）',
    key_hash CHAR(64) NOT NULL COMMENT '密钥 SHA-256 摘要（不存明文）',
    scopes VARCHAR(255) NOT NULL DEFAULT 'read' COMMENT '权限范围，逗号分隔',
    owner_user_id BIGINT NULL COMMENT '创建人 users.id',
    is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否有效',
    expires_at DATETIME NULL COMMENT '过期时间，空为长期',
    last_used_at DATETIME NULL COMMENT '最近使用时间',
    revoked_at DATETIME NULL COMMENT '撤销时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    UNIQUE KEY uk_open_api_keys_hash (key_hash),
    KEY idx_open_api_keys_tenant (tenant_id),
    CONSTRAINT fk_open_api_keys_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '开放 API 密钥（只读开放接口鉴权）';

CREATE TABLE open_api_webhooks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '租户ID（tenants.id）',
    name VARCHAR(128) NOT NULL COMMENT '订阅名称',
    url VARCHAR(1024) NOT NULL COMMENT '回调地址（http/https）',
    event_types VARCHAR(500) NOT NULL COMMENT '订阅事件类型，逗号分隔；* 表示全部',
    secret_cipher VARCHAR(512) NOT NULL COMMENT '签名密钥密文',
    is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
    created_by BIGINT NULL COMMENT '创建人 users.id',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    KEY idx_open_api_webhooks_tenant (tenant_id, is_active),
    CONSTRAINT fk_open_api_webhooks_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '开放 API Webhook 订阅';

CREATE TABLE open_api_webhook_deliveries (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '租户ID',
    webhook_id BIGINT NOT NULL COMMENT '订阅ID（open_api_webhooks.id）',
    event_type VARCHAR(100) NOT NULL COMMENT '事件类型',
    payload LONGTEXT NOT NULL COMMENT '事件 JSON 载荷',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/DEAD',
    attempts INT NOT NULL DEFAULT 0 COMMENT '已尝试次数',
    next_retry_at DATETIME NULL COMMENT '下次重试时间',
    last_status_code INT NULL COMMENT '最近 HTTP 状态码',
    last_error VARCHAR(500) NULL COMMENT '最近失败原因',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    KEY idx_open_api_delivery_pending (status, next_retry_at),
    KEY idx_open_api_delivery_webhook (webhook_id),
    CONSTRAINT fk_open_api_delivery_webhook FOREIGN KEY (webhook_id) REFERENCES open_api_webhooks(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '开放 API Webhook 投递记录（重试/死信）';

DROP TABLE IF EXISTS grade_final_snapshots;
CREATE TABLE grade_final_snapshots (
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
DROP TABLE IF EXISTS grade_appeals;
CREATE TABLE grade_appeals (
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
DROP TABLE IF EXISTS exam_attendance;
CREATE TABLE exam_attendance (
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
DROP TABLE IF EXISTS chapter_quiz_sessions;
CREATE TABLE chapter_quiz_sessions (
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
DROP TABLE IF EXISTS chapter_unlock_exemptions;
CREATE TABLE chapter_unlock_exemptions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    chapter_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    reason VARCHAR(255) NULL,
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_chapter_unlock_exemption (chapter_id, student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TABLE IF EXISTS question_grading_suggestions;
CREATE TABLE question_grading_suggestions (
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
DROP TABLE IF EXISTS question_variants;
CREATE TABLE question_variants (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    source_question_id BIGINT NOT NULL,
    variant_question_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    knowledge_point VARCHAR(255) NULL,
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_question_variant (source_question_id, variant_question_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TABLE IF EXISTS student_mastery;
CREATE TABLE student_mastery (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    student_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    knowledge_point_id BIGINT NOT NULL,
    consecutive_correct INT NOT NULL DEFAULT 0,
    status VARCHAR(16) NOT NULL DEFAULT 'TO_CONSOLIDATE',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_student_mastery (student_id, course_id, knowledge_point_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TABLE IF EXISTS resource_recommendation_clicks;
CREATE TABLE resource_recommendation_clicks (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    resource_id BIGINT NOT NULL,
    knowledge_point_id BIGINT NULL,
    clicked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_rrc_student_course (student_id, course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TABLE IF EXISTS discussion_rules;
CREATE TABLE discussion_rules (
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
DROP TABLE IF EXISTS classroom_rush_participants;
CREATE TABLE classroom_rush_participants (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    activity_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    round INT NOT NULL DEFAULT 1,
    rank_no INT NOT NULL,
    score DECIMAL(8,2) NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_rush_participant (activity_id, student_id, round)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TABLE IF EXISTS random_student_picks;
CREATE TABLE random_student_picks (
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
DROP TABLE IF EXISTS course_operation_reports;
CREATE TABLE course_operation_reports (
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
DROP TABLE IF EXISTS course_risk_thresholds;
CREATE TABLE course_risk_thresholds (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    dimension VARCHAR(64) NOT NULL,
    warn_value DECIMAL(8,2) NOT NULL,
    critical_value DECIMAL(8,2) NOT NULL,
    updated_by BIGINT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_risk_threshold (course_id, dimension)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TABLE IF EXISTS course_join_applications;
CREATE TABLE course_join_applications (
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
DROP TABLE IF EXISTS push_subscriptions;
CREATE TABLE push_subscriptions (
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
DROP TABLE IF EXISTS scorm_records;
CREATE TABLE scorm_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    item_id VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'COMPLETED',
    completion_score DECIMAL(8,2) NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_scorm_record (course_id, student_id, item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TABLE IF EXISTS integration_sync_jobs;
CREATE TABLE integration_sync_jobs (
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
DROP TABLE IF EXISTS lti_score_returns;
CREATE TABLE lti_score_returns (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    score DECIMAL(8,2) NOT NULL,
    max_score DECIMAL(8,2) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'QUEUED',
    payload JSON NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
