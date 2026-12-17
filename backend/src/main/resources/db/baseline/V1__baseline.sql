-- MySQL dump 10.13  Distrib 8.4.6, for Win64 (x86_64)
--
-- Host: localhost    Database: ai_course_platform
-- ------------------------------------------------------
-- Server version	8.4.6

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `admin_classes`
--

DROP TABLE IF EXISTS `admin_classes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admin_classes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '行政班ID，主键自增',
  `school_id` bigint NOT NULL COMMENT '所属学校ID，关联schools表',
  `college_id` bigint NOT NULL COMMENT '所属学院ID，关联colleges表',
  `major_id` bigint NOT NULL COMMENT '所属专业ID，关联majors表',
  `name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '行政班名称，如：计科 2301',
  `code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '行政班编号',
  `grade_year` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '年级，如 2023',
  `advisor_teacher_id` bigint DEFAULT NULL COMMENT '班主任（教师职责，不是登录角色），关联users表',
  `student_count` int NOT NULL DEFAULT '0' COMMENT '当前学生人数',
  `max_students` int DEFAULT NULL COMMENT '最大容纳人数',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE-启用，ARCHIVED-归档（归档不删学生历史）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_admin_classes_school_code` (`school_id`,`code`) COMMENT '学校-行政班编号唯一索引',
  KEY `idx_admin_classes_college` (`college_id`) COMMENT '学院索引',
  KEY `idx_admin_classes_major` (`major_id`) COMMENT '专业索引',
  KEY `idx_admin_classes_advisor` (`advisor_teacher_id`) COMMENT '班主任索引',
  CONSTRAINT `fk_admin_classes_advisor` FOREIGN KEY (`advisor_teacher_id`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_admin_classes_college` FOREIGN KEY (`college_id`) REFERENCES `colleges` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_admin_classes_major` FOREIGN KEY (`major_id`) REFERENCES `majors` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_admin_classes_school` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB AUTO_INCREMENT=25 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='行政班：学生归属与班主任工作对象，不绑定课程';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `ai_assistants`
--

DROP TABLE IF EXISTS `ai_assistants`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_assistants` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(60) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '助手名称',
  `scope` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PERSONAL' COMMENT 'DEFAULT-管理员默认；PERSONAL-用户自建',
  `is_default` tinyint(1) DEFAULT NULL COMMENT '1-唯一默认助手；NULL-非默认',
  `owner_user_id` bigint DEFAULT NULL COMMENT '个人助手创建者；默认助手为空',
  `avatar_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '头像地址；为空时统一使用平台 Logo',
  `persona` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '人设',
  `system_prompt` varchar(4000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '系统提示词',
  `api_provider` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'inherit' COMMENT 'inherit/deepseek/openai/qwen/ollama',
  `api_base_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'API Base URL；空表示继承服务端配置',
  `api_model` varchar(80) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '模型名；空表示继承服务端配置',
  `api_key_cipher` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'API Key 密文（AES-GCM）；接口不回传明文',
  `temperature` decimal(3,2) NOT NULL DEFAULT '0.70' COMMENT '采样温度 0.00-2.00',
  `max_tokens` int NOT NULL DEFAULT '2048' COMMENT '单次最大输出 token',
  `history_limit` int NOT NULL DEFAULT '20' COMMENT '随请求携带的历史消息条数 0-40',
  `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '1-启用；0-停用',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_assistant_default` (`is_default`),
  KEY `idx_ai_assistant_owner` (`owner_user_id`,`enabled`,`updated_at`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='AI 助手配置（默认助手全局一致，个人助手仅创建者可见）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `ai_call_logs`
--

DROP TABLE IF EXISTS `ai_call_logs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_call_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint DEFAULT NULL COMMENT '调用者用户ID；未认证为空',
  `course_id` bigint DEFAULT NULL COMMENT '关联课程ID；NULL 表示未绑定课程（通识问答/作文批改等）',
  `scene` varchar(32) NOT NULL COMMENT '业务场景：QA_ASK/QA_CONTINUE/ESSAY_CORRECT/ESSAY_POLISH/QUESTION_RECOMMEND/LEARNING_RECOMMEND/WEAK_POINTS/LEARNING_ADVICE/LEARNING_PATH/PERSONALIZED_PATH/GRAPH_EXTRACT/QUESTION_GENERATE',
  `trace_id` varchar(64) DEFAULT NULL COMMENT '一次 AI 交互的追溯ID；同一次问答的多次模型调用共用',
  `provider` varchar(32) DEFAULT NULL COMMENT 'LLM 供应商：deepseek/openai/qwen；未配置任何 Key 时为空',
  `model` varchar(100) DEFAULT NULL COMMENT '实际使用的模型名；同一供应商可切换模型，未配置为空',
  `prompt_tokens` int NOT NULL DEFAULT '0' COMMENT '输入 token 估算（1 token≈1.5 字符，与 AiQuotaService 同口径）',
  `completion_tokens` int NOT NULL DEFAULT '0' COMMENT '输出 token 估算',
  `duration_ms` int DEFAULT NULL COMMENT 'AI 调用耗时(ms)；未计时为空',
  `success` tinyint(1) NOT NULL DEFAULT '1' COMMENT '1-成功；0-失败或降级为兜底文案',
  `error_msg` varchar(255) DEFAULT NULL COMMENT '失败原因（截断 255 字符）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '调用时间',
  PRIMARY KEY (`id`),
  KEY `idx_course_created` (`course_id`,`created_at`) COMMENT '按课程聚合 AI 用量的主查询索引',
  KEY `idx_user_created` (`user_id`,`created_at`) COMMENT '按用户聚合',
  KEY `idx_created_at` (`created_at`) COMMENT '按时间窗过滤',
  KEY `idx_scene` (`scene`) COMMENT '按场景下钻',
  KEY `idx_ai_call_logs_trace_id` (`trace_id`)
) ENGINE=InnoDB AUTO_INCREMENT=543 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 调用日志表（跨课程 AI 统计唯一数据源，自 2026-10-13 起埋点，历史不可回填）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `ai_chat_messages`
--

DROP TABLE IF EXISTS `ai_chat_messages`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_chat_messages` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `session_id` varchar(64) NOT NULL COMMENT '所属会话ID',
  `role` varchar(16) NOT NULL COMMENT '角色:user/assistant',
  `content` text COMMENT '消息内容',
  `trace_id` varchar(64) DEFAULT NULL COMMENT '对应 AI 交互追溯ID；用户消息为空',
  `sources_json` text COMMENT '助手消息的 RAG 来源快照（JSON 数组）；无来源为空',
  `corpus_version` varchar(32) DEFAULT NULL COMMENT '回答时的课程语料版本；未绑定课程/历史数据为空',
  `deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除:0-未删,1-已删',
  `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_session_id` (`session_id`),
  KEY `idx_ai_chat_messages_trace_id` (`trace_id`)
) ENGINE=InnoDB AUTO_INCREMENT=7025318 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI对话消息表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `ai_chat_sessions`
--

DROP TABLE IF EXISTS `ai_chat_sessions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_chat_sessions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `session_id` varchar(64) NOT NULL COMMENT '业务会话ID(UUID)',
  `user_id` bigint NOT NULL COMMENT '所属用户ID',
  `course_id` bigint DEFAULT NULL COMMENT '关联课程ID，NULL 表示未绑定课程（通识问答）',
  `title` varchar(255) DEFAULT '' COMMENT '会话标题',
  `message_count` int DEFAULT '0' COMMENT '消息条数',
  `deleted` tinyint(1) NOT NULL DEFAULT '0' COMMENT '逻辑删除:0-未删,1-已删',
  `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_session_id` (`session_id`),
  KEY `idx_user_id` (`user_id`),
  KEY `idx_course_id` (`course_id`)
) ENGINE=InnoDB AUTO_INCREMENT=7024138 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI对话会话表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `ai_generation_restrictions`
--

DROP TABLE IF EXISTS `ai_generation_restrictions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_generation_restrictions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '被限制的教师用户ID（users.id）',
  `reason` varchar(255) DEFAULT NULL COMMENT '限制原因（管理员填写，展示给被限制者）',
  `restricted_by` bigint DEFAULT NULL COMMENT '操作管理员ID（留痕）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入名单时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_generation_restrictions_user` (`user_id`) COMMENT '同一教师只保留一条名单记录',
  KEY `idx_ai_generation_restrictions_created` (`created_at`) COMMENT '按加入时间排序'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='教师 AI 出题限制名单（2026-10-13 新增，角色矩阵④修订）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `ai_model_prices`
--

DROP TABLE IF EXISTS `ai_model_prices`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `ai_model_prices` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `model` varchar(128) NOT NULL COMMENT '模型名（与 ai_call_logs.model 对齐，唯一）',
  `provider` varchar(64) DEFAULT NULL COMMENT '供应商；仅用于展示，价格按模型唯一',
  `input_per_1k` decimal(12,6) NOT NULL DEFAULT '0.000000' COMMENT '输入单价：元/千 token',
  `output_per_1k` decimal(12,6) NOT NULL DEFAULT '0.000000' COMMENT '输出单价：元/千 token',
  `currency` varchar(8) NOT NULL DEFAULT 'CNY' COMMENT '币种（当前仅 CNY）',
  `updated_by` bigint DEFAULT NULL COMMENT '最后修改人',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ai_model_prices_model` (`model`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI 模型单价（成本看板按实际 token 现算）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `announcement_attachments`
--

DROP TABLE IF EXISTS `announcement_attachments`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `announcement_attachments` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `announcement_id` bigint NOT NULL COMMENT '公告ID',
  `file_name` varchar(255) NOT NULL COMMENT '展示文件名',
  `file_url` varchar(500) NOT NULL COMMENT '下载地址（/uploads/**）',
  `file_size` bigint NOT NULL DEFAULT '0' COMMENT '文件字节数',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '展示顺序',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_announcement_attachments_announcement` (`announcement_id`,`sort_order`),
  CONSTRAINT `fk_announcement_attachments_announcement` FOREIGN KEY (`announcement_id`) REFERENCES `announcements` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7210004 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='公告附件';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `announcement_reads`
--

DROP TABLE IF EXISTS `announcement_reads`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `announcement_reads` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `announcement_id` bigint NOT NULL COMMENT '公告ID',
  `user_id` bigint NOT NULL COMMENT '阅读人',
  `read_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次阅读时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_announcement_read` (`announcement_id`,`user_id`),
  KEY `idx_announcement_reads_user` (`user_id`,`read_at`),
  CONSTRAINT `fk_announcement_reads_announcement` FOREIGN KEY (`announcement_id`) REFERENCES `announcements` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_announcement_reads_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7227024 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='公告独立已读记录';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `announcements`
--

DROP TABLE IF EXISTS `announcements`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `announcements` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '公告ID，主键自增',
  `course_id` bigint DEFAULT NULL COMMENT '课程目标（与教学班/行政班目标互斥）',
  `teaching_class_id` bigint DEFAULT NULL COMMENT '教学班目标（与课程/行政班目标互斥）',
  `admin_class_id` bigint DEFAULT NULL COMMENT '行政班目标（与课程/教学班目标互斥，班主任发布）',
  `related_type` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关联业务类型：TASK/EXAM/RESOURCE',
  `related_id` bigint DEFAULT NULL COMMENT '关联业务ID',
  `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '公告标题',
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '公告正文',
  `publisher_id` bigint NOT NULL COMMENT '发布人ID',
  `publisher_role` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发布人角色：TEACHER/ADVISOR/ADMIN',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PUBLISHED',
  `pinned` tinyint(1) NOT NULL DEFAULT '0',
  `publish_at` datetime DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  `withdrawn_at` datetime DEFAULT NULL,
  `withdrawn_by` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_ann_course` (`course_id`) COMMENT '课程维度列表',
  KEY `idx_ann_tc` (`teaching_class_id`) COMMENT '教学班维度列表',
  KEY `idx_ann_ac` (`admin_class_id`) COMMENT '行政班维度列表',
  KEY `idx_announcements_status_publish_at` (`status`,`publish_at`),
  KEY `idx_announcements_pinned_created` (`pinned`,`created_at`),
  KEY `idx_announcements_related` (`related_type`,`related_id`)
) ENGINE=InnoDB AUTO_INCREMENT=7209009 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='公告表（WP8，扇出到 notifications）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chapter_annotations`
--

DROP TABLE IF EXISTS `chapter_annotations`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chapter_annotations` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '标注ID',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users',
  `course_id` bigint NOT NULL COMMENT '课程ID',
  `chapter_id` bigint NOT NULL COMMENT '章节ID',
  `item_id` bigint NOT NULL COMMENT '标注所在任务点，关联chapter_items',
  `quote` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '被标注的原文',
  `prefix` varchar(40) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '原文前文片段（定位辅助）',
  `suffix` varchar(40) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '原文后文片段（定位辅助）',
  `note` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '标注批注',
  `color` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'yellow' COMMENT 'yellow / green / blue / pink',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_chapter_annotations_chapter` (`student_id`,`chapter_id`) COMMENT '章节学习页右栏取标注',
  KEY `idx_chapter_annotations_item` (`item_id`,`student_id`) COMMENT '按任务点取标注',
  CONSTRAINT `fk_chapter_annotations_item` FOREIGN KEY (`item_id`) REFERENCES `chapter_items` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chapter_annotations_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7219021 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节图文标注';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chapter_item_progress`
--

DROP TABLE IF EXISTS `chapter_item_progress`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chapter_item_progress` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '进度ID',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users',
  `course_id` bigint NOT NULL COMMENT '课程ID',
  `chapter_id` bigint NOT NULL COMMENT '章节ID',
  `item_id` bigint NOT NULL COMMENT '任务点ID，关联chapter_items',
  `watched_seconds` int NOT NULL DEFAULT '0' COMMENT '视频有效观看秒数',
  `last_position` int NOT NULL DEFAULT '0' COMMENT '上次播放 / 阅读位置（秒）',
  `total_duration` int NOT NULL DEFAULT '0' COMMENT '媒体总时长（秒）',
  `dwell_seconds` int NOT NULL DEFAULT '0' COMMENT '图文 / 文档有效停留秒数（服务端按真实经过时长累计）',
  `dwell_anchor` datetime DEFAULT NULL COMMENT '停留计时锚点：累计停留不得超过自该时刻起的真实秒数加容差',
  `completed` tinyint(1) NOT NULL DEFAULT '0' COMMENT '任务点是否完成：0-否，1-是',
  `completed_at` datetime DEFAULT NULL COMMENT '完成时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chapter_item_progress` (`student_id`,`item_id`) COMMENT '每个学生对每个任务点一行',
  KEY `idx_chapter_item_progress_course` (`student_id`,`course_id`,`completed`) COMMENT '课程任务点完成度汇总',
  KEY `idx_chapter_item_progress_item` (`item_id`,`completed`) COMMENT '教师侧按任务点统计完成人数',
  CONSTRAINT `fk_chapter_item_progress_item` FOREIGN KEY (`item_id`) REFERENCES `chapter_items` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chapter_item_progress_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7217855 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节任务点学习进度';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chapter_items`
--

DROP TABLE IF EXISTS `chapter_items`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chapter_items` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '任务点ID',
  `chapter_id` bigint NOT NULL COMMENT '所属章节ID，关联course_chapters',
  `course_id` bigint NOT NULL COMMENT '课程ID（冗余：权限校验与按课程聚合）',
  `item_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'PAGE-图文；VIDEO-视频；DOCUMENT-文档；QUIZ-章节测验；ASSIGNMENT-作业',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '任务点标题',
  `content` mediumtext COLLATE utf8mb4_unicode_ci COMMENT '图文正文 HTML（仅 PAGE）',
  `resource_id` bigint DEFAULT NULL COMMENT '资源ID（VIDEO / DOCUMENT）；一个资源最多挂一个任务点',
  `task_id` bigint DEFAULT NULL COMMENT '作业ID（ASSIGNMENT）；一份作业最多挂一个任务点',
  `question_ids` json DEFAULT NULL COMMENT 'QUIZ 题目ID有序数组',
  `question_scores` json DEFAULT NULL COMMENT 'QUIZ 每题分值 {questionId: score}',
  `max_attempts` int NOT NULL DEFAULT '0' COMMENT 'QUIZ 最多次数；0 表示不限',
  `is_task_point` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否计入任务点',
  `required_value` int DEFAULT NULL COMMENT '完成阈值：VIDEO 为观看百分比（默认 90）；PAGE/DOCUMENT 为停留秒数（默认 60）',
  `order_index` int NOT NULL DEFAULT '0' COMMENT '章节内排序',
  `is_published` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否发布；未发布对学生隐藏',
  `from_legacy_content` tinyint(1) NOT NULL DEFAULT '0' COMMENT '由章节旧正文一次性迁入',
  `created_by` bigint DEFAULT NULL COMMENT '创建教师ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `time_limit` int NOT NULL DEFAULT '0' COMMENT 'QUIZ 限时（分钟）；0 表示不限时',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chapter_items_resource` (`resource_id`) COMMENT '同一资源只挂一个任务点（并发对账幂等）',
  UNIQUE KEY `uk_chapter_items_task` (`task_id`) COMMENT '同一作业只挂一个任务点（并发对账幂等）',
  KEY `idx_chapter_items_chapter` (`chapter_id`,`order_index`) COMMENT '章节内按序取任务点',
  KEY `idx_chapter_items_course` (`course_id`) COMMENT '按课程取任务点（对账与统计）',
  CONSTRAINT `fk_chapter_items_chapter` FOREIGN KEY (`chapter_id`) REFERENCES `course_chapters` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7204471 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节任务点';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chapter_knowledge_points`
--

DROP TABLE IF EXISTS `chapter_knowledge_points`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chapter_knowledge_points` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID，主键自增',
  `chapter_id` bigint NOT NULL COMMENT '章节ID，关联course_chapters表',
  `knowledge_point_id` bigint NOT NULL COMMENT '知识点ID，关联knowledge_points表',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chapter_knowledge_points` (`chapter_id`,`knowledge_point_id`) COMMENT '章节-知识点唯一索引，防止重复关联',
  KEY `fk_chapter_knowledge_point` (`knowledge_point_id`),
  CONSTRAINT `fk_chapter_knowledge_chapter` FOREIGN KEY (`chapter_id`) REFERENCES `course_chapters` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chapter_knowledge_point` FOREIGN KEY (`knowledge_point_id`) REFERENCES `knowledge_points` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7005568 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节知识点关联表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chapter_quiz_attempts`
--

DROP TABLE IF EXISTS `chapter_quiz_attempts`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chapter_quiz_attempts` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '作答ID',
  `item_id` bigint NOT NULL COMMENT '章节测验任务点ID，关联chapter_items',
  `course_id` bigint NOT NULL COMMENT '课程ID',
  `chapter_id` bigint NOT NULL COMMENT '章节ID',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users',
  `attempt_no` int NOT NULL DEFAULT '1' COMMENT '第几次作答',
  `answers` json DEFAULT NULL COMMENT '学生答案 {questionId: "A" | "A,B"}',
  `result` json DEFAULT NULL COMMENT '判分明细 [{questionId, studentAnswer, correctAnswer, correct, score}]',
  `total_score` decimal(6,2) NOT NULL DEFAULT '0.00' COMMENT '本次得分',
  `full_score` decimal(6,2) NOT NULL DEFAULT '0.00' COMMENT '满分',
  `correct_count` int NOT NULL DEFAULT '0' COMMENT '答对题数',
  `question_count` int NOT NULL DEFAULT '0' COMMENT '题目总数',
  `time_spent` int NOT NULL DEFAULT '0' COMMENT '作答用时（秒）',
  `submitted_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chapter_quiz_attempt` (`student_id`,`item_id`,`attempt_no`) COMMENT '每次作答序号唯一',
  KEY `idx_chapter_quiz_attempts_item` (`item_id`,`student_id`) COMMENT '按任务点与学生取作答历史',
  CONSTRAINT `fk_chapter_quiz_attempts_item` FOREIGN KEY (`item_id`) REFERENCES `chapter_items` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_chapter_quiz_attempts_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7218061 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节测验作答';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chapter_quiz_sessions`
--

DROP TABLE IF EXISTS `chapter_quiz_sessions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chapter_quiz_sessions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `item_id` bigint NOT NULL,
  `course_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `attempt_no` int NOT NULL DEFAULT '1',
  `started_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `deadline_at` datetime NOT NULL,
  `submitted_at` datetime DEFAULT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'IN_PROGRESS',
  `question_order` json DEFAULT NULL,
  `option_orders` json DEFAULT NULL,
  `answers` json DEFAULT NULL,
  `result` json DEFAULT NULL,
  `total_score` decimal(8,2) DEFAULT NULL,
  `full_score` decimal(8,2) DEFAULT NULL,
  `correct_count` int DEFAULT NULL,
  `question_count` int DEFAULT NULL,
  `time_spent` int DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chapter_quiz_session` (`item_id`,`student_id`,`attempt_no`),
  KEY `idx_chapter_quiz_session_course` (`course_id`,`item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `chapter_unlock_exemptions`
--

DROP TABLE IF EXISTS `chapter_unlock_exemptions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `chapter_unlock_exemptions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `chapter_id` bigint NOT NULL,
  `course_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `reason` varchar(255) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_chapter_unlock_exemption` (`chapter_id`,`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `classroom_quiz_activities`
--

DROP TABLE IF EXISTS `classroom_quiz_activities`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `classroom_quiz_activities` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `course_id` bigint NOT NULL COMMENT '课程ID（courses.id）',
  `teacher_id` bigint NOT NULL COMMENT '发起教师ID（users.id）',
  `title` varchar(120) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '活动标题',
  `question_ids` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '题目ID JSON 数组，顺序即展示顺序',
  `time_limit_seconds` int NOT NULL DEFAULT '300' COMMENT '限时（秒），学生进入后开始计时',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
  `started_at` datetime NOT NULL COMMENT '开始时间',
  `closed_at` datetime DEFAULT NULL COMMENT '关闭时间；关闭后才进入成绩方案',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `teaching_class_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_classroom_quiz_course` (`course_id`,`status`,`started_at`) COMMENT '课程列表与成绩聚合'
) ENGINE=InnoDB AUTO_INCREMENT=31 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='随堂练习活动（L1-05）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `classroom_quiz_answers`
--

DROP TABLE IF EXISTS `classroom_quiz_answers`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `classroom_quiz_answers` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `activity_id` bigint NOT NULL COMMENT '活动ID（classroom_quiz_activities.id）',
  `student_id` bigint NOT NULL COMMENT '学生ID（users.id）',
  `answers` longtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '作答 JSON：questionId -> answer',
  `result` longtext COLLATE utf8mb4_unicode_ci COMMENT '逐题判分结果 JSON，供关闭后回看',
  `score` decimal(8,2) NOT NULL DEFAULT '0.00' COMMENT '得分（按题目分值合计）',
  `full_score` decimal(8,2) NOT NULL DEFAULT '0.00' COMMENT '满分',
  `correct_count` int NOT NULL DEFAULT '0' COMMENT '答对题数',
  `question_count` int NOT NULL DEFAULT '0' COMMENT '题目总数',
  `submitted_at` datetime NOT NULL COMMENT '提交时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_classroom_quiz_answer` (`activity_id`,`student_id`) COMMENT '同一活动每人只记一次作答',
  KEY `idx_classroom_quiz_answer_student` (`student_id`,`activity_id`) COMMENT '学生本人成绩聚合',
  CONSTRAINT `fk_classroom_quiz_answer_activity` FOREIGN KEY (`activity_id`) REFERENCES `classroom_quiz_activities` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=29 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='随堂练习作答（L1-05）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `classroom_rush_activities`
--

DROP TABLE IF EXISTS `classroom_rush_activities`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `classroom_rush_activities` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `course_id` bigint NOT NULL COMMENT '课程ID',
  `creator_id` bigint DEFAULT NULL COMMENT '发起教师ID',
  `question` varchar(500) NOT NULL COMMENT '抢答题目',
  `status` varchar(20) NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
  `winner_id` bigint DEFAULT NULL COMMENT '抢答成功的学生ID；NULL 表示尚无人抢到',
  `winner_at` datetime DEFAULT NULL COMMENT '抢答成功时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发起时间',
  `closed_at` datetime DEFAULT NULL COMMENT '结束时间',
  `teaching_class_id` bigint DEFAULT NULL,
  `score_rule` json DEFAULT NULL,
  `round` int NOT NULL DEFAULT '1',
  `parent_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_cra_course_time` (`course_id`,`created_at`)
) ENGINE=InnoDB AUTO_INCREMENT=7214007 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='课堂抢答活动';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `classroom_rush_participants`
--

DROP TABLE IF EXISTS `classroom_rush_participants`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `classroom_rush_participants` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `activity_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `round` int NOT NULL DEFAULT '1',
  `rank_no` int NOT NULL,
  `score` decimal(8,2) NOT NULL DEFAULT '0.00',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rush_participant` (`activity_id`,`student_id`,`round`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `colleges`
--

DROP TABLE IF EXISTS `colleges`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `colleges` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '学院ID，主键自增',
  `school_id` bigint NOT NULL COMMENT '所属学校ID，关联schools表',
  `code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '学院编码（校内唯一）',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '学院名称',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE-启用，ARCHIVED-归档',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_colleges_school_code` (`school_id`,`code`) COMMENT '学校-学院编码唯一索引',
  KEY `idx_colleges_school` (`school_id`) COMMENT '学校索引',
  CONSTRAINT `fk_colleges_school` FOREIGN KEY (`school_id`) REFERENCES `schools` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学院';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_approval_records`
--

DROP TABLE IF EXISTS `course_approval_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_approval_records` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '流水ID，主键自增',
  `course_id` bigint NOT NULL COMMENT '课程ID，关联courses表',
  `operator_id` bigint DEFAULT NULL COMMENT '操作人ID，关联users表',
  `action` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '动作：SUBMIT/APPROVE/REJECT/RESUBMIT',
  `from_status` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '变更前审批状态，首次提交为NULL',
  `to_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '变更后审批状态',
  `comment` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '审批意见/驳回原因',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_course_approval_records_course` (`course_id`,`created_at`) COMMENT '课程-时间索引，用于按课程查流水',
  KEY `idx_course_approval_records_operator` (`operator_id`) COMMENT '操作人索引',
  CONSTRAINT `fk_course_approval_records_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_course_approval_records_operator` FOREIGN KEY (`operator_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=324 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程审批流水，只增不改';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_chapters`
--

DROP TABLE IF EXISTS `course_chapters`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_chapters` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '章节ID，主键自增',
  `course_id` bigint NOT NULL COMMENT '课程ID，关联courses表',
  `parent_id` bigint DEFAULT NULL COMMENT '父章节ID，关联自身表（顶级章节为NULL）',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '章节标题',
  `content` text COLLATE utf8mb4_unicode_ci COMMENT '章节内容',
  `order_index` int NOT NULL DEFAULT '0' COMMENT '排序序号',
  `duration` int DEFAULT NULL COMMENT '预计学习时长（分钟）',
  `is_published` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已发布：0-未发布，1-已发布',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `unlock_exempt` tinyint(1) NOT NULL DEFAULT '0' COMMENT '顺序解锁下本章是否免锁（0-否，1-是）',
  `unlock_mode` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `unlock_threshold` decimal(5,2) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_course_chapters_course_id` (`course_id`) COMMENT '课程ID索引，用于查询课程所有章节',
  KEY `idx_course_chapters_parent_id` (`parent_id`) COMMENT '父章节ID索引，用于查询子章节',
  CONSTRAINT `fk_course_chapters_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_course_chapters_parent` FOREIGN KEY (`parent_id`) REFERENCES `course_chapters` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=8200040 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程章节表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_collaborators`
--

DROP TABLE IF EXISTS `course_collaborators`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_collaborators` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL COMMENT '课程ID',
  `user_id` bigint NOT NULL COMMENT '协作者用户ID（仅教师账号）',
  `granted_by` bigint DEFAULT NULL COMMENT '授予人（课程负责人/管理员）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '授权时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_course_collaborators_course_user` (`course_id`,`user_id`),
  KEY `idx_course_collaborators_user` (`user_id`),
  KEY `fk_course_collaborators_grantor` (`granted_by`),
  CONSTRAINT `fk_course_collaborators_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_course_collaborators_grantor` FOREIGN KEY (`granted_by`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_course_collaborators_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='课程协作者（可编辑课程内容，不享有负责人治理权）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_corpus_versions`
--

DROP TABLE IF EXISTS `course_corpus_versions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_corpus_versions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL COMMENT '课程ID',
  `version` varchar(32) NOT NULL COMMENT '候选文档内容指纹（SHA-256 前16位）',
  `doc_count` int NOT NULL DEFAULT '0' COMMENT '构建时纳入的文档数',
  `built_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近一次成功构建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_corpus_version_course` (`course_id`)
) ENGINE=InnoDB AUTO_INCREMENT=21 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='课程语料版本（知识库构建指纹）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_definitions`
--

DROP TABLE IF EXISTS `course_definitions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_definitions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '课程定义ID，主键自增',
  `code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '课程编号，跨学期稳定且唯一',
  `name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '课程名称',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '课程简介',
  `credits` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '学分',
  `hours` int DEFAULT NULL COMMENT '学时',
  `nature` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '选修' COMMENT '课程性质：必修/选修/公选',
  `college_id` bigint DEFAULT NULL COMMENT '所属学院ID，关联colleges表',
  `category` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '课程分类',
  `difficulty` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '课程难度',
  `prerequisite` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '先修要求',
  `cover_image` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '封面图片URL',
  `syllabus_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '课程大纲URL',
  `tags` json DEFAULT NULL COMMENT '课程标签，JSON数组',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE-可用，INACTIVE-停用',
  `created_by` bigint DEFAULT NULL COMMENT '创建人ID，关联users表',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `visibility` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'COLLEGE',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_course_definitions_code` (`code`) COMMENT '课程编号全库唯一',
  KEY `idx_course_definitions_college` (`college_id`) COMMENT '按学院查询课程库',
  KEY `idx_course_definitions_status` (`status`) COMMENT '按状态查询课程库',
  KEY `fk_course_definitions_creator` (`created_by`),
  CONSTRAINT `fk_course_definitions_college` FOREIGN KEY (`college_id`) REFERENCES `colleges` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_course_definitions_creator` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=130 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程库：跨学期稳定的课程定义';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_enrollments`
--

DROP TABLE IF EXISTS `course_enrollments`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_enrollments` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '选课ID，主键自增',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `course_id` bigint NOT NULL COMMENT '课程ID，关联courses表',
  `approval_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'APPROVED' COMMENT '选课审批状态：PENDING-待审批，APPROVED-已通过，REJECTED-已拒绝',
  `approval_time` datetime DEFAULT NULL COMMENT '审批时间',
  `approved_by` bigint DEFAULT NULL COMMENT '审批人ID，关联users表',
  `approval_comment` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '审批意见',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '选课是否有效：0-已退课，1-有效',
  `final_score` decimal(5,2) DEFAULT NULL COMMENT '最终成绩',
  `attendance_score` decimal(5,2) DEFAULT NULL COMMENT '平时成绩',
  `assignment_score` decimal(5,2) DEFAULT NULL COMMENT '作业成绩',
  `exam_score` decimal(5,2) DEFAULT NULL COMMENT '考试成绩',
  `progress` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '学习进度（百分比）',
  `total_study_time` int NOT NULL DEFAULT '0' COMMENT '总学习时长（秒）',
  `enrolled_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '选课时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `teaching_class_id` bigint NOT NULL COMMENT '选课归属教学班（WP5 起选课链路必解析；V17 收紧）',
  `source` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '来源：ADMIN_CLASS_IMPORT/SELF_ENROLL/LEGACY',
  `source_admin_class_id` bigint DEFAULT NULL COMMENT '来源行政班ID，关联admin_classes表',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_course_enrollments_student_course` (`student_id`,`course_id`) COMMENT '学生-课程唯一索引，防止重复选课',
  KEY `idx_course_enrollments_course_id` (`course_id`) COMMENT '课程ID索引，用于查询课程选课学生',
  KEY `idx_enrollments_class_status` (`teaching_class_id`,`approval_status`,`is_active`),
  CONSTRAINT `fk_course_enrollments_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_course_enrollments_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7026765 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程选课表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_group_members`
--

DROP TABLE IF EXISTS `course_group_members`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_group_members` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `group_id` bigint NOT NULL COMMENT '分组ID（course_groups.id）',
  `course_id` bigint NOT NULL COMMENT '课程ID（冗余，用于同课程唯一约束）',
  `student_id` bigint NOT NULL COMMENT '学生用户ID（users.id）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cgm_group_student` (`group_id`,`student_id`) COMMENT '组内学生唯一',
  UNIQUE KEY `uk_cgm_course_student` (`course_id`,`student_id`) COMMENT '同课程一个学生只进一个组',
  KEY `idx_cgm_group` (`group_id`) COMMENT '按组取成员',
  KEY `idx_cgm_course` (`course_id`) COMMENT '按课程取成员'
) ENGINE=InnoDB AUTO_INCREMENT=7200161 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程分组学生';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_groups`
--

DROP TABLE IF EXISTS `course_groups`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_groups` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `course_id` bigint NOT NULL COMMENT '课程ID（courses.id）',
  `name` varchar(80) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '分组名称',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序（越小越前）',
  `created_by` bigint DEFAULT NULL COMMENT '创建教师ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `leader_id` bigint DEFAULT NULL,
  `teaching_class_id` bigint DEFAULT NULL,
  `max_members` int DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_course_groups_course_name` (`course_id`,`name`) COMMENT '同课程内组名唯一',
  KEY `idx_course_groups_course` (`course_id`,`sort_order`) COMMENT '按课程取组'
) ENGINE=InnoDB AUTO_INCREMENT=7200011 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程固定分组';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_handover_records`
--

DROP TABLE IF EXISTS `course_handover_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_handover_records` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL COMMENT '课程ID',
  `from_teacher_id` bigint NOT NULL COMMENT '移交前负责人',
  `to_teacher_id` bigint NOT NULL COMMENT '移交后负责人',
  `reason` varchar(500) DEFAULT NULL COMMENT '移交原因',
  `transferred_classes` int NOT NULL DEFAULT '0' COMMENT '随移交给新负责人的教学班数量',
  `operator_id` bigint DEFAULT NULL COMMENT '操作人（负责人本人或管理员）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '移交时间',
  PRIMARY KEY (`id`),
  KEY `idx_course_handover_course` (`course_id`,`created_at`),
  KEY `idx_course_handover_to` (`to_teacher_id`),
  KEY `fk_course_handover_from` (`from_teacher_id`),
  KEY `fk_course_handover_operator` (`operator_id`),
  CONSTRAINT `fk_course_handover_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_course_handover_from` FOREIGN KEY (`from_teacher_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_course_handover_operator` FOREIGN KEY (`operator_id`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_course_handover_to` FOREIGN KEY (`to_teacher_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='课程负责人移交流水，只增不改';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_join_applications`
--

DROP TABLE IF EXISTS `course_join_applications`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_join_applications` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `reason` varchar(1000) DEFAULT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PENDING',
  `reviewer_id` bigint DEFAULT NULL,
  `review_note` varchar(500) DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `reviewed_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_join_application_course` (`course_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_operation_reports`
--

DROP TABLE IF EXISTS `course_operation_reports`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_operation_reports` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `period_type` varchar(16) NOT NULL,
  `period_start` date NOT NULL,
  `period_end` date NOT NULL,
  `payload` json NOT NULL,
  `generated_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_course_report` (`course_id`,`period_type`,`period_start`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `course_risk_thresholds`
--

DROP TABLE IF EXISTS `course_risk_thresholds`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `course_risk_thresholds` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `dimension` varchar(64) NOT NULL,
  `warn_value` decimal(8,2) NOT NULL,
  `critical_value` decimal(8,2) NOT NULL,
  `updated_by` bigint DEFAULT NULL,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_risk_threshold` (`course_id`,`dimension`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `courses`
--

DROP TABLE IF EXISTS `courses`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `courses` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '课程ID，主键自增',
  `name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '课程名称',
  `code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '课程编号，唯一标识',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '课程详细描述',
  `credits` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '课程学分',
  `teacher_id` bigint NOT NULL COMMENT '授课教师ID，关联users表',
  `semester` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学期',
  `year` int DEFAULT NULL COMMENT '学年',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '课程状态（大写）：ACTIVE-启用，INACTIVE-停用',
  `approval_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '审批状态：PENDING-待审批，APPROVED-已通过，REJECTED-已拒绝',
  `approval_time` datetime DEFAULT NULL COMMENT '审批时间',
  `approved_by` bigint DEFAULT NULL COMMENT '审批人ID，关联users表',
  `approval_comment` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '审批意见',
  `enrollment_type` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'FREE' COMMENT '选课类型：FREE-自由选课，APPROVAL-需审批',
  `max_students` int NOT NULL DEFAULT '100' COMMENT '最大选课人数',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否有效：0-无效，1-有效',
  `category` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '课程分类',
  `difficulty` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '课程难度：入门-简单-中等-困难-专家',
  `price` decimal(10,2) NOT NULL DEFAULT '0.00' COMMENT '课程价格（付费课程）',
  `tags` json DEFAULT NULL COMMENT '课程标签，JSON数组格式',
  `start_date` datetime DEFAULT NULL COMMENT '课程开始日期',
  `end_date` datetime DEFAULT NULL COMMENT '课程结束日期',
  `cover_image` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '课程封面图片URL',
  `syllabus_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '课程大纲URL',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `college_id` bigint DEFAULT NULL COMMENT '课程所属学院ID，V13 按负责人学院回填',
  `semester_id` bigint NOT NULL COMMENT '所属学期（4A）：创建时解析 ACTIVE 学期，编号学期内唯一',
  `question_practice_enabled` tinyint(1) NOT NULL DEFAULT '0' COMMENT '学生题库刷题开关：0-关闭 1-开放（教师可在课程设置中切换）',
  `definition_id` bigint DEFAULT NULL COMMENT '课程库定义ID，关联course_definitions表（V28）',
  `planned_sections` int NOT NULL DEFAULT '1' COMMENT '计划教学班数；审批通过后按此生成教学班占位（V28）',
  `completed_at` datetime DEFAULT NULL COMMENT '结课/归档时间（V28）',
  `sequential_unlock` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否按章节顺序解锁（0-否，1-是）',
  `prerequisite_mode` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'WARN' COMMENT '图谱先修约束：OFF-关闭 WARN-仅提示（默认） LOCK-未掌握禁止进入学习上下文',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_courses_semester_definition` (`semester_id`,`definition_id`) COMMENT '同一学期同一课程定义只允许一个开课任务（V28）',
  KEY `idx_courses_teacher_id` (`teacher_id`) COMMENT '教师ID索引，用于查询教师教授的课程',
  KEY `idx_courses_status` (`status`) COMMENT '课程状态索引',
  KEY `idx_courses_approval_status` (`approval_status`) COMMENT '审批状态索引',
  KEY `idx_courses_category_status` (`category`,`status`),
  KEY `idx_courses_college` (`college_id`),
  KEY `idx_courses_definition` (`definition_id`),
  CONSTRAINT `fk_courses_definition` FOREIGN KEY (`definition_id`) REFERENCES `course_definitions` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_courses_teacher` FOREIGN KEY (`teacher_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB AUTO_INCREMENT=4344 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `discussion_post_likes`
--

DROP TABLE IF EXISTS `discussion_post_likes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `discussion_post_likes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '点赞记录ID，主键自增',
  `post_id` bigint NOT NULL COMMENT '回复ID，关联discussion_posts表',
  `user_id` bigint NOT NULL COMMENT '点赞用户ID，关联users表',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_post_user` (`post_id`,`user_id`) COMMENT '同一用户对同一回复仅可点赞一次',
  KEY `idx_discussion_post_likes_post_id` (`post_id`) COMMENT '回复ID索引',
  KEY `idx_discussion_post_likes_user_id` (`user_id`) COMMENT '用户ID索引',
  CONSTRAINT `fk_discussion_post_likes_post` FOREIGN KEY (`post_id`) REFERENCES `discussion_posts` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_discussion_post_likes_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7018131 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程讨论回复点赞记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `discussion_posts`
--

DROP TABLE IF EXISTS `discussion_posts`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `discussion_posts` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '回复ID，主键自增',
  `topic_id` bigint NOT NULL COMMENT '所属话题ID，关联discussion_topics表',
  `parent_id` bigint DEFAULT NULL COMMENT '父回复ID，楼中楼，顶层为NULL',
  `author_id` bigint NOT NULL COMMENT '作者ID，关联users表',
  `author_role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '作者角色：TEACHER/STUDENT/ADMIN',
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '回复内容',
  `like_count` int NOT NULL DEFAULT '0' COMMENT '点赞数',
  `floor` int DEFAULT NULL COMMENT '楼层号，按话题内回复顺序递增（顶层与楼中楼统一编号）',
  `mentions` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '被@提及的用户ID列表，逗号分隔（对标超星@提醒）',
  `moderation_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'NORMAL' COMMENT '审核状态：NORMAL-正常；HIDDEN-已隐藏（读路径过滤，可恢复）',
  `moderation_reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '审核原因（管理员填写）',
  `moderated_at` datetime DEFAULT NULL COMMENT '最近一次审核时间',
  `moderated_by` bigint DEFAULT NULL COMMENT '最近一次审核管理员ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `score` decimal(5,2) DEFAULT NULL COMMENT '教师评分（0-100）；NULL 表示未评分',
  `scored_by` bigint DEFAULT NULL COMMENT '评分人ID',
  `scored_at` datetime DEFAULT NULL COMMENT '评分时间',
  `is_accepted` tinyint(1) NOT NULL DEFAULT '0',
  `accepted_by` bigint DEFAULT NULL,
  `accepted_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_discussion_posts_topic_floor` (`topic_id`,`floor`),
  KEY `idx_discussion_posts_topic_id` (`topic_id`) COMMENT '话题ID索引',
  KEY `idx_discussion_posts_author_id` (`author_id`) COMMENT '作者ID索引',
  KEY `idx_discussion_posts_parent_id` (`parent_id`) COMMENT '父回复ID索引',
  KEY `idx_discussion_posts_moderation` (`moderation_status`),
  CONSTRAINT `fk_discussion_posts_author` FOREIGN KEY (`author_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_discussion_posts_parent` FOREIGN KEY (`parent_id`) REFERENCES `discussion_posts` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_discussion_posts_topic` FOREIGN KEY (`topic_id`) REFERENCES `discussion_topics` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7017289 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程讨论回复表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `discussion_reports`
--

DROP TABLE IF EXISTS `discussion_reports`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `discussion_reports` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '举报ID',
  `post_id` bigint NOT NULL COMMENT '被举报回复ID',
  `topic_id` bigint DEFAULT NULL COMMENT '所属话题ID（冗余便于展示）',
  `reporter_id` bigint NOT NULL COMMENT '举报人ID',
  `reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '举报理由',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING-待处理；RESOLVED-已处置；DISMISSED-已忽略',
  `handled_by` bigint DEFAULT NULL COMMENT '处理管理员ID',
  `handled_at` datetime DEFAULT NULL COMMENT '处理时间',
  `resolution` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '处置结果：HIDE/RESTORE/DISMISS',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '举报时间',
  PRIMARY KEY (`id`),
  KEY `idx_discussion_reports_status` (`status`,`created_at`) COMMENT '审核队列按状态与时间',
  KEY `idx_discussion_reports_post` (`post_id`) COMMENT '同帖举报聚合',
  CONSTRAINT `fk_discussion_reports_post` FOREIGN KEY (`post_id`) REFERENCES `discussion_posts` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7211003 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='讨论举报表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `discussion_rules`
--

DROP TABLE IF EXISTS `discussion_rules`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `discussion_rules` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `min_chars` int NOT NULL DEFAULT '2',
  `max_chars` int NOT NULL DEFAULT '2000',
  `daily_post_limit` int NOT NULL DEFAULT '20',
  `duplicate_threshold` decimal(5,2) NOT NULL DEFAULT '0.90',
  `updated_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_discussion_rules_course` (`course_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `discussion_topics`
--

DROP TABLE IF EXISTS `discussion_topics`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `discussion_topics` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '话题ID，主键自增',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表，空表示全站公共讨论',
  `chapter_id` bigint DEFAULT NULL COMMENT '章节ID，关联course_chapters表，空表示整课讨论',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '话题标题',
  `content` text COLLATE utf8mb4_unicode_ci COMMENT '话题内容',
  `type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'NORMAL' COMMENT '类型：NORMAL/QA',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
  `creator_id` bigint NOT NULL COMMENT '发起者ID，关联users表',
  `creator_role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发起者角色：TEACHER/STUDENT/ADMIN',
  `is_pinned` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否置顶：0-否，1-是',
  `is_essence` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否精华：0-否，1-是（对标超星精华帖，教师/管理员标记）',
  `reply_count` int NOT NULL DEFAULT '0' COMMENT '回复数',
  `last_reply_at` datetime DEFAULT NULL COMMENT '最后回复时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `teaching_class_id` bigint DEFAULT NULL COMMENT '话题归属教学班（WP7，可空；存量课程级为 NULL）',
  `anonymous` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否匿名：0-否，1-是（学生侧隐藏发起人）',
  `view_count` int NOT NULL DEFAULT '0' COMMENT '浏览数',
  PRIMARY KEY (`id`),
  KEY `idx_discussion_topics_course_id` (`course_id`) COMMENT '课程ID索引',
  KEY `idx_discussion_topics_chapter_id` (`chapter_id`) COMMENT '章节ID索引',
  KEY `idx_discussion_topics_status` (`status`) COMMENT '状态索引',
  KEY `idx_discussion_topics_creator` (`creator_id`) COMMENT '发起者索引',
  CONSTRAINT `fk_discussion_topics_chapter` FOREIGN KEY (`chapter_id`) REFERENCES `course_chapters` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_discussion_topics_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_discussion_topics_creator` FOREIGN KEY (`creator_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7017084 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程讨论话题表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `exam_attendance`
--

DROP TABLE IF EXISTS `exam_attendance`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `exam_attendance` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `session_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PRESENT',
  `reason` varchar(500) DEFAULT NULL,
  `recorded_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_exam_attendance` (`session_id`,`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `exam_papers`
--

DROP TABLE IF EXISTS `exam_papers`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `exam_papers` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '试卷ID，主键自增',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '试卷标题',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '试卷描述',
  `course_id` bigint NOT NULL COMMENT '课程ID，关联courses表',
  `creator_id` bigint NOT NULL COMMENT '创建者ID，关联users表',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT '试卷状态（大写）：DRAFT-草稿，PUBLISHED-已发布，ARCHIVED-已归档',
  `instructions` text COLLATE utf8mb4_unicode_ci COMMENT '考试说明',
  `start_time` datetime DEFAULT NULL COMMENT '考试开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '考试结束时间',
  `total_score` decimal(5,2) DEFAULT NULL COMMENT '总分',
  `duration` int DEFAULT NULL COMMENT '考试时长（分钟）',
  `question_count` int DEFAULT NULL COMMENT '题目数量',
  `shuffle_questions` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否打乱题目顺序：0-否，1-是',
  `shuffle_options` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否打乱选项顺序：0-否，1-是',
  `show_score` tinyint(1) NOT NULL DEFAULT '0' COMMENT '考试结束后是否显示分数：0-否，1-是',
  `show_correct_answer` tinyint(1) NOT NULL DEFAULT '0' COMMENT '考试结束后是否显示正确答案：0-否，1-是',
  `max_attempts` int NOT NULL DEFAULT '0' COMMENT '最大考试次数',
  `time_limit` int DEFAULT NULL COMMENT '时间限制（分钟）',
  `allow_review` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否允许查看试卷：0-否，1-是',
  `generation_rules` json DEFAULT NULL COMMENT '自动组卷规则，JSON格式',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否有效：0-无效，1-有效',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `visibility` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'COURSE' COMMENT '可见范围：COURSE-课程全部教学班，CLASSES-仅目标教学班',
  `entry_deadline_minutes` int NOT NULL DEFAULT '0',
  `makeup_aggregate` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'BEST',
  PRIMARY KEY (`id`),
  KEY `idx_exam_papers_course_id` (`course_id`) COMMENT '课程ID索引，用于查询课程所有试卷',
  KEY `fk_exam_papers_creator` (`creator_id`),
  CONSTRAINT `fk_exam_papers_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_exam_papers_creator` FOREIGN KEY (`creator_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB AUTO_INCREMENT=7207122 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='试卷表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `exam_questions`
--

DROP TABLE IF EXISTS `exam_questions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `exam_questions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'ID，主键自增',
  `exam_paper_id` bigint NOT NULL COMMENT '试卷ID，关联exam_papers表',
  `question_id` bigint NOT NULL COMMENT '题目ID，关联questions表',
  `order_index` int NOT NULL DEFAULT '0' COMMENT '题目在试卷中的排序',
  `points` decimal(5,2) NOT NULL COMMENT '该题在试卷中的分值',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_exam_questions_paper_question` (`exam_paper_id`,`question_id`) COMMENT '试卷-题目唯一索引，防止重复添加',
  KEY `fk_exam_questions_question` (`question_id`),
  CONSTRAINT `fk_exam_questions_paper` FOREIGN KEY (`exam_paper_id`) REFERENCES `exam_papers` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_exam_questions_question` FOREIGN KEY (`question_id`) REFERENCES `questions` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7207350 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='试卷题目表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `exam_sessions`
--

DROP TABLE IF EXISTS `exam_sessions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `exam_sessions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '会话ID，主键自增',
  `exam_paper_id` bigint NOT NULL COMMENT '试卷ID，关联exam_papers表',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'STARTED' COMMENT '考试状态：STARTED-已开始，SUBMITTED-已提交，GRADED-已批改',
  `attempt_number` int NOT NULL DEFAULT '1' COMMENT '考试次数',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `submit_time` datetime DEFAULT NULL COMMENT '提交时间',
  `time_spent` int DEFAULT NULL COMMENT '花费时间（秒）',
  `total_score` decimal(5,2) DEFAULT NULL COMMENT '总分',
  `percentage` decimal(5,2) DEFAULT NULL COMMENT '得分百分比',
  `answers` json DEFAULT NULL COMMENT '学生答案，JSON格式',
  `question_scores` json DEFAULT NULL COMMENT '每题得分，JSON格式',
  `question_comments` json DEFAULT NULL COMMENT '人工阅卷评语，JSON格式：{questionId: comment}，与 question_scores 同键（V20）',
  `ip_address` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '考试IP地址',
  `user_agent` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'User-Agent字符串',
  `cheating_flags` json DEFAULT NULL COMMENT '作弊检测结果JSON，独立于answers存储（detectedAt/flagCount/details/riskLevel）',
  `question_order` json DEFAULT NULL COMMENT '本场考试的题目乱序（按展示顺序排列的questionId数组，每位学生独立随机）',
  `option_orders` json DEFAULT NULL COMMENT '本场考试各题选项乱序映射，结构：{questionId:[原选项下标...]}，下标为展示位、值为原题选项下标',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `teaching_class_id` bigint DEFAULT NULL COMMENT '开考时学生所在教学班快照（WP7）',
  `is_makeup` tinyint(1) NOT NULL DEFAULT '0',
  `makeup_of_session_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_exam_sessions_student_paper_attempt` (`student_id`,`exam_paper_id`,`attempt_number`) COMMENT '学生-试卷-考试次数唯一：防止并发开考生成重复会话',
  KEY `idx_exam_sessions_paper_id` (`exam_paper_id`) COMMENT '试卷ID索引，用于查询试卷所有考试会话',
  KEY `idx_exam_sessions_student_id` (`student_id`) COMMENT '学生ID索引，用于查询学生所有考试会话',
  KEY `idx_exam_sessions_student_paper` (`student_id`,`exam_paper_id`) COMMENT '学生-试卷联合索引：查询学生某卷最新会话与成绩列表',
  CONSTRAINT `fk_exam_sessions_paper` FOREIGN KEY (`exam_paper_id`) REFERENCES `exam_papers` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_exam_sessions_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7008842 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='考试会话表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `exam_teaching_classes`
--

DROP TABLE IF EXISTS `exam_teaching_classes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `exam_teaching_classes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `exam_paper_id` bigint NOT NULL COMMENT '试卷ID，关联exam_papers表',
  `teaching_class_id` bigint NOT NULL COMMENT '目标教学班ID，关联teaching_classes表',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_exam_teaching_class` (`exam_paper_id`,`teaching_class_id`) COMMENT '试卷-教学班唯一索引',
  KEY `idx_exam_teaching_class_tc` (`teaching_class_id`) COMMENT '教学班索引',
  CONSTRAINT `fk_exam_teaching_class_paper` FOREIGN KEY (`exam_paper_id`) REFERENCES `exam_papers` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_exam_teaching_class_tc` FOREIGN KEY (`teaching_class_id`) REFERENCES `teaching_classes` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='试卷目标教学班：visibility=CLASSES 时的可见/可做范围';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `file_upload_sessions`
--

DROP TABLE IF EXISTS `file_upload_sessions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `file_upload_sessions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '会话ID，主键自增',
  `filename` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '文件名',
  `file_size` bigint DEFAULT NULL COMMENT '文件大小（字节）',
  `total_chunks` int DEFAULT NULL COMMENT '总分片数',
  `uploaded_chunks` int NOT NULL DEFAULT '0' COMMENT '已上传分片数',
  `upload_path` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '上传路径',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'UPLOADING' COMMENT '上传状态：UPLOADING-上传中，COMPLETED-已完成，FAILED-失败',
  `uploader_id` bigint DEFAULT NULL COMMENT '上传者ID，关联users表',
  `expires_at` datetime DEFAULT NULL COMMENT '会话过期时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_file_upload_sessions_uploader` (`uploader_id`) COMMENT '上传者ID索引',
  KEY `idx_file_upload_sessions_status` (`status`) COMMENT '上传状态索引',
  CONSTRAINT `fk_file_upload_sessions_uploader` FOREIGN KEY (`uploader_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=7217012 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='文件上传会话表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `grade_appeals`
--

DROP TABLE IF EXISTS `grade_appeals`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `grade_appeals` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `component` varchar(64) DEFAULT NULL,
  `reason` text NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PENDING',
  `handler_id` bigint DEFAULT NULL,
  `result` text,
  `handled_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_grade_appeal_course` (`course_id`,`status`),
  KEY `idx_grade_appeal_student` (`student_id`,`course_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `grade_final_snapshots`
--

DROP TABLE IF EXISTS `grade_final_snapshots`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `grade_final_snapshots` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `policy_id` bigint NOT NULL,
  `course_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `teaching_class_id` bigint DEFAULT NULL,
  `total` decimal(8,2) DEFAULT NULL,
  `components` json DEFAULT NULL,
  `snapshot_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_gfs_policy_student` (`policy_id`,`student_id`),
  KEY `idx_gfs_course_class` (`course_id`,`teaching_class_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `grade_item_changes`
--

DROP TABLE IF EXISTS `grade_item_changes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `grade_item_changes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `item_id` bigint DEFAULT NULL COMMENT '成绩项ID；首次录入时为新插入行ID',
  `policy_id` bigint NOT NULL COMMENT '成绩方案ID',
  `course_id` bigint NOT NULL COMMENT '课程ID（冗余，便于按课程查调整记录）',
  `student_id` bigint NOT NULL COMMENT '学生ID',
  `component_key` varchar(64) NOT NULL COMMENT '成绩维度键',
  `old_score` decimal(5,2) DEFAULT NULL COMMENT '调整前分数；首次录入为 NULL',
  `new_score` decimal(5,2) DEFAULT NULL COMMENT '调整后分数',
  `operator_id` bigint DEFAULT NULL COMMENT '操作人ID',
  `reason` varchar(500) DEFAULT NULL COMMENT '调整原因（取录入备注）',
  `created_at` datetime NOT NULL COMMENT '发生时间',
  PRIMARY KEY (`id`),
  KEY `idx_gic_course_time` (`course_id`,`created_at`),
  KEY `idx_gic_item` (`item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='成绩手动调整留痕';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `grade_items`
--

DROP TABLE IF EXISTS `grade_items`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `grade_items` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '明细ID，主键自增',
  `policy_id` bigint NOT NULL COMMENT '成绩方案ID，关联grade_policies表',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `component_key` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '维度键（与方案components[].key对应）',
  `score` decimal(5,2) DEFAULT NULL COMMENT '归一化得分（0-100）',
  `raw_score` decimal(8,2) DEFAULT NULL COMMENT '原始分',
  `source_id` bigint DEFAULT NULL COMMENT '数据来源ID（submission/exam/sign_in等）',
  `remark` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `grader_id` bigint DEFAULT NULL COMMENT '录入者ID，关联users表',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `teaching_class_id` bigint DEFAULT NULL COMMENT '成绩明细首次落库时学生所在教学班快照（WP7）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_grade_item` (`policy_id`,`student_id`,`component_key`) COMMENT '同一方案同一学生同一维度唯一',
  KEY `idx_grade_items_student_id` (`student_id`) COMMENT '学生ID索引',
  KEY `idx_grade_items_policy_id` (`policy_id`) COMMENT '方案ID索引',
  KEY `fk_grade_items_grader` (`grader_id`),
  CONSTRAINT `fk_grade_items_grader` FOREIGN KEY (`grader_id`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_grade_items_policy` FOREIGN KEY (`policy_id`) REFERENCES `grade_policies` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_grade_items_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7014992 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='成绩明细项表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `grade_policies`
--

DROP TABLE IF EXISTS `grade_policies`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `grade_policies` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '方案ID，主键自增',
  `course_id` bigint NOT NULL COMMENT '课程ID，关联courses表',
  `name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '方案名称',
  `components` text COLLATE utf8mb4_unicode_ci COMMENT '维度权重JSON：[{"key","name","weight","source"}]',
  `creator_id` bigint DEFAULT NULL COMMENT '创建者ID，关联users表',
  `is_default` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否课程默认方案：0-否，1-是',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `publish_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT',
  `published_at` datetime DEFAULT NULL,
  `freeze_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_grade_policy_course` (`course_id`) COMMENT '每门课程一套默认方案',
  KEY `idx_grade_policies_creator` (`creator_id`) COMMENT '创建者索引',
  CONSTRAINT `fk_grade_policies_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_grade_policies_creator` FOREIGN KEY (`creator_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=580038 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='成绩方案表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `group_task_submissions`
--

DROP TABLE IF EXISTS `group_task_submissions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `group_task_submissions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_id` bigint NOT NULL COMMENT '分组任务ID（group_tasks.id）',
  `course_id` bigint NOT NULL COMMENT '课程ID（冗余，便于权限与统计）',
  `group_id` bigint NOT NULL COMMENT '分组ID（course_groups.id）',
  `content` text COLLATE utf8mb4_unicode_ci COMMENT '组内协作成果（在线文本）',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SUBMITTED/GRADED',
  `score` decimal(6,2) DEFAULT NULL COMMENT '组得分',
  `feedback` text COLLATE utf8mb4_unicode_ci COMMENT '教师评语',
  `submitted_by` bigint DEFAULT NULL COMMENT '最后提交人用户ID',
  `submitted_at` datetime DEFAULT NULL COMMENT '最后提交时间',
  `graded_by` bigint DEFAULT NULL COMMENT '评分教师ID',
  `graded_at` datetime DEFAULT NULL COMMENT '评分时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `attachment_urls` json DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_gts_task_group` (`task_id`,`group_id`) COMMENT '一个组每个任务一份提交',
  KEY `idx_gts_task_status` (`task_id`,`status`) COMMENT '按任务统计提交',
  KEY `idx_gts_course_group` (`course_id`,`group_id`) COMMENT '按课程/组取提交'
) ENGINE=InnoDB AUTO_INCREMENT=7201151 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='分组任务提交';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `group_tasks`
--

DROP TABLE IF EXISTS `group_tasks`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `group_tasks` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `course_id` bigint NOT NULL COMMENT '课程ID（courses.id）',
  `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '任务标题',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '任务说明',
  `due_at` datetime DEFAULT NULL COMMENT '截止时间（NULL=不设截止）',
  `max_score` decimal(6,2) NOT NULL DEFAULT '100.00' COMMENT '满分',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/CLOSED',
  `created_by` bigint DEFAULT NULL COMMENT '创建教师ID',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_group_tasks_course` (`course_id`,`status`,`created_at`) COMMENT '按课程取任务'
) ENGINE=InnoDB AUTO_INCREMENT=7201006 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程分组任务';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `integration_sync_jobs`
--

DROP TABLE IF EXISTS `integration_sync_jobs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `integration_sync_jobs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `adapter_type` varchar(16) NOT NULL,
  `job_type` varchar(16) NOT NULL,
  `course_id` bigint DEFAULT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PENDING',
  `total_rows` int NOT NULL DEFAULT '0',
  `success_rows` int NOT NULL DEFAULT '0',
  `failed_rows` int NOT NULL DEFAULT '0',
  `errors` json DEFAULT NULL,
  `payload` json DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `finished_at` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `intervention_records`
--

DROP TABLE IF EXISTS `intervention_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `intervention_records` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `course_id` bigint NOT NULL COMMENT '课程ID（courses.id）',
  `student_id` bigint NOT NULL COMMENT '学生ID（users.id）',
  `risk_level` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发起时风险等级：HIGH/MID/LOW',
  `risk_score` int DEFAULT NULL COMMENT '发起时风险分（0-100）',
  `action_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '干预动作：NOTICE/MEETING/PRACTICE',
  `note` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '教师说明（学生可见）',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/CLOSED',
  `follow_up_at` datetime DEFAULT NULL COMMENT '计划复核时间（默认发起后 7 天）',
  `practice_question_ids` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '加练题目ID，逗号分隔（仅 PRACTICE）',
  `created_by` bigint NOT NULL COMMENT '发起教师ID（users.id）',
  `closed_at` datetime DEFAULT NULL COMMENT '关闭时间',
  `conclusion` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关闭结论（必填才能关闭）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_intervention_course_status` (`course_id`,`status`) COMMENT '课程维度按状态列表',
  KEY `idx_intervention_student_course` (`student_id`,`course_id`) COMMENT '学生本人查询',
  KEY `idx_intervention_due` (`status`,`follow_up_at`) COMMENT '待复核扫描'
) ENGINE=InnoDB AUTO_INCREMENT=32 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学情干预记录（L1-11）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `knowledge_point_relations`
--

DROP TABLE IF EXISTS `knowledge_point_relations`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `knowledge_point_relations` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '关系ID，主键自增',
  `source_id` bigint NOT NULL COMMENT '源知识点ID，关联knowledge_points表',
  `target_id` bigint NOT NULL COMMENT '目标知识点ID，关联knowledge_points表',
  `relation_type` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '关系类型：prerequisite-前置知识，related-相关知识，follow-up-后续知识',
  `raw_relation_type` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '原始谓语留痕（归一前为非六值时的取值）',
  `is_quarantined` tinyint(1) NOT NULL DEFAULT '0' COMMENT '1=上游抽取错位隔离边，默认图谱查询与 Neo4j 同步排除',
  `strength` decimal(3,2) NOT NULL DEFAULT '1.00' COMMENT '关系强度（0-1）',
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关系描述',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_knowledge_relations_source_target_type` (`source_id`,`target_id`,`relation_type`) COMMENT '源-目标-类型唯一索引，防止重复关系',
  KEY `fk_knowledge_relations_target` (`target_id`),
  CONSTRAINT `fk_knowledge_relations_source` FOREIGN KEY (`source_id`) REFERENCES `knowledge_points` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_knowledge_relations_target` FOREIGN KEY (`target_id`) REFERENCES `knowledge_points` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=8310435 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识点关系表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `knowledge_point_resources`
--

DROP TABLE IF EXISTS `knowledge_point_resources`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `knowledge_point_resources` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `knowledge_point_id` bigint NOT NULL COMMENT '知识点ID（knowledge_points.id）',
  `resource_id` bigint NOT NULL COMMENT '资源ID（resources.id）',
  `created_by` bigint DEFAULT NULL COMMENT '绑定教师ID（users.id）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_kpr_point_resource` (`knowledge_point_id`,`resource_id`) COMMENT '同一点同一资源只挂一次',
  KEY `idx_kpr_resource` (`resource_id`) COMMENT '按资源反查挂接知识点',
  KEY `fk_kpr_creator` (`created_by`),
  CONSTRAINT `fk_kpr_creator` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_kpr_point` FOREIGN KEY (`knowledge_point_id`) REFERENCES `knowledge_points` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_kpr_resource` FOREIGN KEY (`resource_id`) REFERENCES `resources` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识点资源挂接';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `knowledge_points`
--

DROP TABLE IF EXISTS `knowledge_points`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `knowledge_points` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '知识点ID，主键自增',
  `name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '知识点名称',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '知识点描述',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `parent_id` bigint DEFAULT NULL COMMENT '父知识点ID，关联自身表（顶级知识点为NULL）',
  `difficulty_level` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '难度等级',
  `importance` int NOT NULL DEFAULT '5' COMMENT '重要程度（1-10）',
  `estimated_time` int DEFAULT NULL COMMENT '预计学习时间（分钟）',
  `point_type` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '知识点类型：concept-概念，skill-技能，principle-原理',
  `order_index` int NOT NULL DEFAULT '0' COMMENT '排序序号',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_knowledge_points_course_id` (`course_id`) COMMENT '课程ID索引，用于查询课程所有知识点',
  KEY `fk_knowledge_points_parent` (`parent_id`),
  CONSTRAINT `fk_knowledge_points_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_knowledge_points_parent` FOREIGN KEY (`parent_id`) REFERENCES `knowledge_points` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=8211134 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识点表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `learning_path_nodes`
--

DROP TABLE IF EXISTS `learning_path_nodes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `learning_path_nodes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '节点ID，主键自增',
  `learning_path_id` bigint NOT NULL COMMENT '学习路径ID，关联learning_paths表',
  `knowledge_point_id` bigint DEFAULT NULL COMMENT '关联知识点ID，关联knowledge_points表',
  `task_id` bigint DEFAULT NULL COMMENT '关联真实任务点ID，关联tasks表（修复 P1-4 挂载真实任务点）',
  `chapter_id` bigint DEFAULT NULL COMMENT '关联章节ID，关联course_chapters表',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '节点标题',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '节点描述',
  `node_type` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'study' COMMENT '节点类型：study-学习，practice-练习，exam-考试',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING-待完成，IN_PROGRESS-进行中，COMPLETED-已完成',
  `order_index` int NOT NULL DEFAULT '0' COMMENT '排序序号',
  `estimated_time` int DEFAULT NULL COMMENT '预计时间（分钟）',
  `actual_time` int NOT NULL DEFAULT '0' COMMENT '实际时间（分钟）',
  `score` decimal(5,2) DEFAULT NULL COMMENT '得分',
  `completed_at` datetime DEFAULT NULL COMMENT '完成时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `target_type` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `target_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `fk_learning_path_nodes_path` (`learning_path_id`),
  KEY `fk_learning_path_nodes_knowledge` (`knowledge_point_id`),
  CONSTRAINT `fk_learning_path_nodes_knowledge` FOREIGN KEY (`knowledge_point_id`) REFERENCES `knowledge_points` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_learning_path_nodes_path` FOREIGN KEY (`learning_path_id`) REFERENCES `learning_paths` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7213155 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习路径节点表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `learning_paths`
--

DROP TABLE IF EXISTS `learning_paths`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `learning_paths` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '学习路径ID，主键自增',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `path_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '学习路径名称',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '学习路径描述',
  `stages` json DEFAULT NULL COMMENT '学习阶段，JSON数组格式',
  `plan_detail` json DEFAULT NULL COMMENT '详细计划，JSON格式',
  `daily_tasks` json DEFAULT NULL COMMENT '每日任务，JSON格式',
  `learning_goal` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学习目标',
  `current_stage` int NOT NULL DEFAULT '0' COMMENT '当前阶段',
  `total_stages` int NOT NULL DEFAULT '0' COMMENT '总阶段数',
  `completion_rate` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '完成率（百分比）',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT '状态：DRAFT-草稿，IN_PROGRESS-进行中，COMPLETED-已完成',
  `estimated_completion_date` datetime DEFAULT NULL COMMENT '预计完成日期',
  `actual_completion_date` datetime DEFAULT NULL COMMENT '实际完成日期',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `available_minutes_per_day` int DEFAULT NULL,
  `target_knowledge_point_id` bigint DEFAULT NULL,
  `mode` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_learning_paths_student_id` (`student_id`) COMMENT '学生ID索引，用于查询学生所有学习路径',
  KEY `fk_learning_paths_course` (`course_id`),
  CONSTRAINT `fk_learning_paths_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_learning_paths_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7213010 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习路径表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `learning_records`
--

DROP TABLE IF EXISTS `learning_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `learning_records` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID，主键自增',
  `user_id` bigint NOT NULL COMMENT '用户ID，关联users表',
  `resource_id` bigint DEFAULT NULL COMMENT '资源ID，关联resources表',
  `chapter_id` bigint DEFAULT NULL COMMENT '章节ID，关联course_chapters表',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `action_type` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '操作类型：view-查看，download-下载，complete-完成',
  `duration` int NOT NULL DEFAULT '0' COMMENT '持续时间（秒）',
  `progress` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '进度（百分比）',
  `metadata` json DEFAULT NULL COMMENT '其他元数据，JSON格式',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_learning_records_user_id` (`user_id`) COMMENT '用户ID索引，用于查询用户所有学习记录',
  KEY `idx_learning_records_course_id` (`course_id`) COMMENT '课程ID索引，用于查询课程学习记录',
  KEY `idx_learning_records_created_at` (`created_at`) COMMENT '时间索引：活跃度统计与时间范围查询（记录增长快，避免全表扫描）',
  CONSTRAINT `fk_learning_records_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7220191 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `login_logs`
--

DROP TABLE IF EXISTS `login_logs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `login_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日志ID，主键自增',
  `user_id` bigint DEFAULT NULL COMMENT '用户ID（登录成功时不为空）',
  `username` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '尝试登录的用户名',
  `login_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '登录状态：SUCCESS-成功，FAILURE-失败',
  `ip_address` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '登录IP地址',
  `location` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '登录地理位置',
  `device_name` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `browser` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '浏览器信息',
  `operating_system` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作系统信息',
  `user_agent` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '完整User-Agent字符串',
  `failure_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '登录失败原因',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登录时间',
  PRIMARY KEY (`id`),
  KEY `idx_login_logs_user_id` (`user_id`) COMMENT '用户ID索引，用于查询用户登录历史',
  KEY `idx_login_logs_created_at` (`created_at`) COMMENT '创建时间索引，用于按时间范围查询'
) ENGINE=InnoDB AUTO_INCREMENT=632378 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='登录日志表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `lti_score_returns`
--

DROP TABLE IF EXISTS `lti_score_returns`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `lti_score_returns` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `score` decimal(8,2) NOT NULL,
  `max_score` decimal(8,2) NOT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'QUEUED',
  `payload` json DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `majors`
--

DROP TABLE IF EXISTS `majors`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `majors` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '专业ID，主键自增',
  `college_id` bigint NOT NULL COMMENT '所属学院ID，关联colleges表',
  `code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '专业编码（院内唯一）',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '专业名称',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE-启用，ARCHIVED-归档',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_majors_college_code` (`college_id`,`code`) COMMENT '学院-专业编码唯一索引',
  KEY `idx_majors_college` (`college_id`) COMMENT '学院索引',
  CONSTRAINT `fk_majors_college` FOREIGN KEY (`college_id`) REFERENCES `colleges` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='专业';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `notes`
--

DROP TABLE IF EXISTS `notes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '笔记ID，主键自增',
  `user_id` bigint NOT NULL COMMENT '用户ID，关联users表',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `chapter_id` bigint DEFAULT NULL COMMENT '章节ID，关联course_chapters表',
  `knowledge_point_id` bigint DEFAULT NULL COMMENT '知识点ID，关联knowledge_points表',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '笔记标题',
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '笔记正文（Markdown 文本）',
  `is_favorite` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否收藏：0-否，1-是',
  `created_at` datetime DEFAULT NULL COMMENT '创建时间',
  `updated_at` datetime DEFAULT NULL COMMENT '更新时间',
  `item_id` bigint DEFAULT NULL COMMENT '笔记挂靠的章节任务点（V46，可空）',
  PRIMARY KEY (`id`),
  KEY `idx_notes_user_id` (`user_id`) COMMENT '用户ID索引，用于查询用户所有笔记',
  KEY `idx_notes_knowledge_point_id` (`knowledge_point_id`) COMMENT '知识点ID索引，用于查询知识点相关笔记'
) ENGINE=InnoDB AUTO_INCREMENT=7214031 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户笔记与收藏表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `notification_event_outbox`
--

DROP TABLE IF EXISTS `notification_event_outbox`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notification_event_outbox` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `event_type` varchar(64) NOT NULL COMMENT '事件类型',
  `payload` text NOT NULL COMMENT '事件载荷 JSON',
  `dedupe_key` varchar(128) DEFAULT NULL COMMENT '幂等键',
  `status` varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PROCESSING/SENT/DEAD',
  `attempts` int NOT NULL DEFAULT '0' COMMENT '已尝试次数',
  `next_attempt_at` datetime DEFAULT NULL COMMENT '下次投递时间',
  `last_error` varchar(1000) DEFAULT NULL COMMENT '最近失败原因',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_outbox_type_dedupe` (`event_type`,`dedupe_key`),
  KEY `idx_outbox_status_next` (`status`,`next_attempt_at`)
) ENGINE=InnoDB AUTO_INCREMENT=378 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='通知事件 outbox';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `notification_preferences`
--

DROP TABLE IF EXISTS `notification_preferences`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notification_preferences` (
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `assignment_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '作业类通知',
  `course_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '课程类通知',
  `announcement_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '公告类通知',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`user_id`),
  CONSTRAINT `fk_notification_preferences_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='通知分类免打扰偏好';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `notification_unread_state`
--

DROP TABLE IF EXISTS `notification_unread_state`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notification_unread_state` (
  `user_id` bigint NOT NULL COMMENT '用户ID',
  `unread_count` bigint NOT NULL DEFAULT '0' COMMENT '未读数量',
  `last_notification_id` bigint NOT NULL DEFAULT '0' COMMENT '已见最大通知ID，用于增量游标',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`),
  CONSTRAINT `fk_notification_unread_state_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户通知未读计数与游标';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `notifications`
--

DROP TABLE IF EXISTS `notifications`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notifications` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '通知ID，主键自增',
  `user_id` bigint NOT NULL COMMENT '用户ID，关联users表',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '通知标题',
  `content` text COLLATE utf8mb4_unicode_ci COMMENT '通知内容',
  `category` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'system' COMMENT '通知分类：system-系统通知，course-课程通知，assignment-作业通知',
  `type` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'SYSTEM' COMMENT '通知类型',
  `is_read` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已读：0-未读，1-已读',
  `priority` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'normal' COMMENT '优先级：low-低，normal-中，high-高',
  `action_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '点击跳转URL',
  `data` json DEFAULT NULL COMMENT '附加数据，JSON格式',
  `related_id` bigint DEFAULT NULL COMMENT '关联ID',
  `related_type` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关联类型',
  `dedupe_key` varchar(160) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '幂等键：业务类型:对象ID（按 user_id 唯一）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `read_at` datetime DEFAULT NULL COMMENT '阅读时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_notifications_user_dedupe` (`user_id`,`dedupe_key`),
  KEY `idx_notifications_user_read` (`user_id`,`is_read`) COMMENT '用户-已读联合索引，用于查询用户未读通知',
  KEY `idx_notifications_created_at` (`created_at`),
  CONSTRAINT `fk_notifications_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=371099 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `notifications_archive`
--

DROP TABLE IF EXISTS `notifications_archive`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `notifications_archive` (
  `id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `title` varchar(255) NOT NULL,
  `content` text,
  `category` varchar(50) NOT NULL,
  `type` varchar(50) NOT NULL,
  `is_read` tinyint(1) NOT NULL,
  `priority` varchar(20) NOT NULL,
  `action_url` varchar(500) DEFAULT NULL,
  `data` json DEFAULT NULL,
  `related_id` bigint DEFAULT NULL,
  `related_type` varchar(50) DEFAULT NULL,
  `dedupe_key` varchar(160) DEFAULT NULL,
  `created_at` datetime NOT NULL,
  `read_at` datetime DEFAULT NULL,
  `archived_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_archive_user_time` (`user_id`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='通知归档表（90天前）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `open_api_keys`
--

DROP TABLE IF EXISTS `open_api_keys`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `open_api_keys` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT '1' COMMENT '租户ID（tenants.id）',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '密钥名称/用途',
  `key_prefix` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '密钥前缀（仅用于展示）',
  `key_hash` char(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '密钥 SHA-256 摘要（不存明文）',
  `scopes` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'read' COMMENT '权限范围，逗号分隔',
  `owner_user_id` bigint DEFAULT NULL COMMENT '创建人 users.id',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否有效',
  `expires_at` datetime DEFAULT NULL COMMENT '过期时间，空为长期',
  `last_used_at` datetime DEFAULT NULL COMMENT '最近使用时间',
  `revoked_at` datetime DEFAULT NULL COMMENT '撤销时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_open_api_keys_hash` (`key_hash`),
  KEY `idx_open_api_keys_tenant` (`tenant_id`),
  CONSTRAINT `fk_open_api_keys_tenant` FOREIGN KEY (`tenant_id`) REFERENCES `tenants` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='开放 API 密钥（只读开放接口鉴权）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `open_api_webhook_deliveries`
--

DROP TABLE IF EXISTS `open_api_webhook_deliveries`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `open_api_webhook_deliveries` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT '1' COMMENT '租户ID',
  `webhook_id` bigint NOT NULL COMMENT '订阅ID（open_api_webhooks.id）',
  `event_type` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '事件类型',
  `payload` longtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '事件 JSON 载荷',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/DEAD',
  `attempts` int NOT NULL DEFAULT '0' COMMENT '已尝试次数',
  `next_retry_at` datetime DEFAULT NULL COMMENT '下次重试时间',
  `last_status_code` int DEFAULT NULL COMMENT '最近 HTTP 状态码',
  `last_error` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '最近失败原因',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_open_api_delivery_pending` (`status`,`next_retry_at`),
  KEY `idx_open_api_delivery_webhook` (`webhook_id`),
  CONSTRAINT `fk_open_api_delivery_webhook` FOREIGN KEY (`webhook_id`) REFERENCES `open_api_webhooks` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='开放 API Webhook 投递记录（重试/死信）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `open_api_webhooks`
--

DROP TABLE IF EXISTS `open_api_webhooks`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `open_api_webhooks` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant_id` bigint NOT NULL DEFAULT '1' COMMENT '租户ID（tenants.id）',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '订阅名称',
  `url` varchar(1024) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '回调地址（http/https）',
  `event_types` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '订阅事件类型，逗号分隔；* 表示全部',
  `secret_cipher` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '签名密钥密文',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否启用',
  `created_by` bigint DEFAULT NULL COMMENT '创建人 users.id',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_open_api_webhooks_tenant` (`tenant_id`,`is_active`),
  CONSTRAINT `fk_open_api_webhooks_tenant` FOREIGN KEY (`tenant_id`) REFERENCES `tenants` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='开放 API Webhook 订阅';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `operation_logs`
--

DROP TABLE IF EXISTS `operation_logs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `operation_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint DEFAULT NULL,
  `username` varchar(64) DEFAULT NULL,
  `module` varchar(64) DEFAULT NULL COMMENT '模块名',
  `action` varchar(32) DEFAULT NULL COMMENT 'CREATE/UPDATE/DELETE/STATE_CHANGE/IMPORT/EXPORT/EXECUTE/SEND',
  `target` varchar(255) DEFAULT NULL COMMENT '目标描述',
  `target_id` varchar(64) DEFAULT NULL,
  `ip` varchar(64) DEFAULT NULL,
  `user_agent` varchar(512) DEFAULT NULL,
  `method` varchar(10) DEFAULT NULL COMMENT 'HTTP方法',
  `params` text COMMENT '请求参数JSON截断',
  `duration_ms` bigint DEFAULT NULL COMMENT '执行耗时ms',
  `status` varchar(16) DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED',
  `error_msg` varchar(512) DEFAULT NULL,
  `created_at` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_user_id` (`user_id`),
  KEY `idx_module` (`module`),
  KEY `idx_action` (`action`),
  KEY `idx_status` (`status`),
  KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB AUTO_INCREMENT=427877 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='操作日志表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `peer_review_assignments`
--

DROP TABLE IF EXISTS `peer_review_assignments`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `peer_review_assignments` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_id` bigint NOT NULL COMMENT '任务ID',
  `submission_id` bigint NOT NULL COMMENT '被评提交ID',
  `reviewer_id` bigint NOT NULL COMMENT '评价人ID（自评时为提交人本人）',
  `submitter_id` bigint NOT NULL COMMENT '提交人ID（仅服务端可见）',
  `is_self` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否自评',
  `status` varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUBMITTED/VOIDED',
  `score` decimal(6,2) DEFAULT NULL COMMENT '评价总分',
  `comment` varchar(1000) DEFAULT NULL COMMENT '评语',
  `time_spent_seconds` int DEFAULT NULL COMMENT '评价耗时（秒）',
  `submitted_at` datetime DEFAULT NULL COMMENT '提交时间',
  `void_reason` varchar(255) DEFAULT NULL COMMENT '作废原因',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_peer_review_assignment` (`task_id`,`submission_id`,`reviewer_id`),
  KEY `idx_peer_review_reviewer` (`task_id`,`reviewer_id`,`status`),
  KEY `idx_peer_review_submission` (`task_id`,`submission_id`,`status`)
) ENGINE=InnoDB AUTO_INCREMENT=3238 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务自评/互评分派与评价记录';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `peer_review_configs`
--

DROP TABLE IF EXISTS `peer_review_configs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `peer_review_configs` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_id` bigint NOT NULL COMMENT '任务ID',
  `enabled` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否启用：0-关闭 1-启用',
  `self_weight` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '自评权重（百分比）',
  `peer_weight` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '互评权重（百分比）',
  `reviewer_count` int NOT NULL DEFAULT '2' COMMENT '每份提交分配的互评人数',
  `anonymous` tinyint(1) NOT NULL DEFAULT '1' COMMENT '互评是否匿名（当前恒为1）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `group_weight` decimal(5,2) NOT NULL DEFAULT '0.00',
  `intergroup_weight` decimal(5,2) NOT NULL DEFAULT '0.00',
  `teacher_weight` decimal(5,2) NOT NULL DEFAULT '90.00',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_peer_review_config_task` (`task_id`)
) ENGINE=InnoDB AUTO_INCREMENT=23 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务自评/互评配置';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `peer_review_flags`
--

DROP TABLE IF EXISTS `peer_review_flags`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `peer_review_flags` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `assignment_id` bigint NOT NULL COMMENT '分派ID',
  `flag_type` varchar(16) NOT NULL COMMENT 'DEVIATION/TOO_SHORT/TOO_FAST/OUTLIER',
  `detail` varchar(255) DEFAULT NULL COMMENT '说明',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_peer_review_flag` (`assignment_id`,`flag_type`)
) ENGINE=InnoDB AUTO_INCREMENT=22 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='互评质量异常标记';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `plagiarism_checks`
--

DROP TABLE IF EXISTS `plagiarism_checks`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `plagiarism_checks` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '查重ID，主键自增',
  `task_id` bigint DEFAULT NULL COMMENT '任务ID，关联tasks表',
  `submission_id` bigint NOT NULL COMMENT '提交ID，关联submissions表',
  `student_id` bigint DEFAULT NULL COMMENT '学生ID，关联users表',
  `check_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'INTERNAL' COMMENT '查重类型：INTERNAL-内部库，EXTERNAL-外部库',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '查重状态：PENDING-待处理，PROCESSING-处理中，COMPLETED-已完成，FAILED-失败',
  `similarity_score` decimal(5,2) DEFAULT NULL COMMENT '相似度（百分比）',
  `high_similarity_count` int NOT NULL DEFAULT '0' COMMENT '高相似度片段数量',
  `result_summary` text COLLATE utf8mb4_unicode_ci COMMENT '结果摘要',
  `check_detail` json DEFAULT NULL COMMENT '查重详细结果，JSON格式',
  `checked_at` datetime DEFAULT NULL COMMENT '查重完成时间',
  `error_message` text COLLATE utf8mb4_unicode_ci COMMENT '错误信息（查重失败时）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_plagiarism_checks_submission_id` (`submission_id`) COMMENT '提交ID索引，用于查询提交的查重记录',
  CONSTRAINT `fk_plagiarism_checks_submission` FOREIGN KEY (`submission_id`) REFERENCES `submissions` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7212005 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='查重记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `plagiarism_matches`
--

DROP TABLE IF EXISTS `plagiarism_matches`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `plagiarism_matches` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '匹配ID，主键自增',
  `plagiarism_check_id` bigint NOT NULL COMMENT '查重ID，关联plagiarism_checks表',
  `matched_submission_id` bigint DEFAULT NULL COMMENT '匹配的提交ID（内部匹配时）',
  `matched_source` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '匹配的来源URL（外部匹配时）',
  `similarity` decimal(5,2) DEFAULT NULL COMMENT '该片段相似度',
  `original_text` text COLLATE utf8mb4_unicode_ci COMMENT '原文片段',
  `matched_text` text COLLATE utf8mb4_unicode_ci COMMENT '匹配片段',
  `match_type` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '匹配类型：INTERNAL-内部匹配，EXTERNAL-外部匹配',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_plagiarism_matches_check_id` (`plagiarism_check_id`) COMMENT '查重ID索引，用于查询查重的所有匹配',
  CONSTRAINT `fk_plagiarism_matches_check` FOREIGN KEY (`plagiarism_check_id`) REFERENCES `plagiarism_checks` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7213009 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='查重匹配表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `proctor_events`
--

DROP TABLE IF EXISTS `proctor_events`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `proctor_events` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '事件ID，主键自增',
  `proctor_session_id` bigint NOT NULL COMMENT '监考会话ID，关联proctor_sessions表',
  `type` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '事件类型：TAB_SWITCH/FACE_MISSING/MULTIPLE_FACE/MOBILE_DETECTED/COPY_PASTE/FULLSCREEN_EXIT/UNKNOWN',
  `severity` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'LOW' COMMENT '严重度：LOW/MEDIUM/HIGH',
  `detail` text COLLATE utf8mb4_unicode_ci COMMENT '事件详情',
  `evidence_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '证据截图/录屏地址',
  `captured_at` datetime DEFAULT NULL COMMENT '事件捕获时间',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '复核状态：PENDING/REVIEWED/EXEMPTED',
  `review_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '复核结论备注',
  `reviewed_at` datetime DEFAULT NULL COMMENT '复核时间',
  `reviewer_id` bigint DEFAULT NULL COMMENT '复核人ID（教师/管理员）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_proctor_events_session_id` (`proctor_session_id`) COMMENT '会话ID索引',
  KEY `idx_proctor_events_type` (`type`) COMMENT '类型索引',
  CONSTRAINT `fk_proctor_events_session` FOREIGN KEY (`proctor_session_id`) REFERENCES `proctor_sessions` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7210113 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='监考风险事件表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `proctor_sessions`
--

DROP TABLE IF EXISTS `proctor_sessions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `proctor_sessions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '监考会话ID，主键自增',
  `exam_session_id` bigint NOT NULL COMMENT '考试会话ID，关联exam_sessions表',
  `student_id` bigint NOT NULL COMMENT '考生ID，关联users表',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'IN_PROGRESS' COMMENT '状态：IN_PROGRESS/ENDED/FLAGGED',
  `started_at` datetime DEFAULT NULL COMMENT '开始时间',
  `ended_at` datetime DEFAULT NULL COMMENT '结束时间',
  `risk_score` int NOT NULL DEFAULT '0' COMMENT '风险评分（事件严重度累加）',
  `risk_level` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'LOW' COMMENT '风险等级：LOW/MEDIUM/HIGH',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_proctor_exam_student` (`exam_session_id`,`student_id`) COMMENT '同一考试同一考生仅一个会话',
  KEY `idx_proctor_sessions_student_id` (`student_id`) COMMENT '考生ID索引',
  KEY `idx_proctor_sessions_status` (`status`) COMMENT '状态索引',
  CONSTRAINT `fk_proctor_sessions_exam` FOREIGN KEY (`exam_session_id`) REFERENCES `exam_sessions` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_proctor_sessions_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7210009 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='在线监考会话表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `push_subscriptions`
--

DROP TABLE IF EXISTS `push_subscriptions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `push_subscriptions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `endpoint` varchar(1000) NOT NULL,
  `p256dh` varchar(255) NOT NULL,
  `auth_secret` varchar(255) NOT NULL,
  `categories` json DEFAULT NULL,
  `enabled` tinyint(1) NOT NULL DEFAULT '1',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_push_endpoint` (`endpoint`(255)),
  KEY `idx_push_user` (`user_id`,`enabled`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `question_grading_suggestions`
--

DROP TABLE IF EXISTS `question_grading_suggestions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `question_grading_suggestions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `task_id` bigint NOT NULL,
  `submission_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `question_id` bigint DEFAULT NULL,
  `suggested_score` decimal(8,2) DEFAULT NULL,
  `max_score` decimal(8,2) DEFAULT NULL,
  `reason` text,
  `evidence_quotes` json DEFAULT NULL,
  `status` varchar(16) NOT NULL DEFAULT 'PENDING',
  `flagged` tinyint(1) NOT NULL DEFAULT '0',
  `flag_reason` varchar(255) DEFAULT NULL,
  `reviewed_by` bigint DEFAULT NULL,
  `reviewed_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_qgs_submission` (`submission_id`),
  KEY `idx_qgs_task_status` (`task_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `question_knowledge_points`
--

DROP TABLE IF EXISTS `question_knowledge_points`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `question_knowledge_points` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `question_id` bigint NOT NULL COMMENT '题目ID（questions.id）',
  `knowledge_point_id` bigint NOT NULL COMMENT '知识点ID（knowledge_points.id）',
  `created_by` bigint DEFAULT NULL COMMENT '显式绑定教师ID（users.id）；迁移回填为空',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '绑定时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_qkp_question_point` (`question_id`,`knowledge_point_id`) COMMENT '同题同点只绑一次',
  KEY `idx_qkp_point` (`knowledge_point_id`) COMMENT '按知识点反查题目',
  KEY `fk_qkp_creator` (`created_by`),
  CONSTRAINT `fk_qkp_creator` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_qkp_point` FOREIGN KEY (`knowledge_point_id`) REFERENCES `knowledge_points` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_qkp_question` FOREIGN KEY (`question_id`) REFERENCES `questions` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7208049 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题目知识点显式绑定';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `question_variants`
--

DROP TABLE IF EXISTS `question_variants`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `question_variants` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `source_question_id` bigint NOT NULL,
  `variant_question_id` bigint NOT NULL,
  `course_id` bigint NOT NULL,
  `knowledge_point` varchar(255) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_question_variant` (`source_question_id`,`variant_question_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `question_versions`
--

DROP TABLE IF EXISTS `question_versions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `question_versions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `question_id` bigint NOT NULL COMMENT '题目ID（questions.id）',
  `version_no` int NOT NULL COMMENT '版本号，同一题从 1 递增',
  `snapshot` longtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '题目快照 JSON',
  `created_by` bigint DEFAULT NULL COMMENT '写入人（users.id）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '写入时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_question_version` (`question_id`,`version_no`),
  KEY `idx_question_versions_question` (`question_id`),
  CONSTRAINT `fk_question_versions_question` FOREIGN KEY (`question_id`) REFERENCES `questions` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=20 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题目版本快照';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `questions`
--

DROP TABLE IF EXISTS `questions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `questions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '题目ID，主键自增',
  `type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '题目类型：single-单选题，multiple-多选题，true_false-判断题，fill_blank-填空题，essay-简答题',
  `content` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '题目内容',
  `options` json DEFAULT NULL COMMENT '选项，JSON数组格式',
  `correct_answers` json DEFAULT NULL COMMENT '正确答案，JSON数组格式',
  `difficulty` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'medium' COMMENT '题目难度：easy-简单，medium-中等，hard-困难',
  `score` decimal(5,2) NOT NULL DEFAULT '5.00' COMMENT '题目分值',
  `knowledge_points` json DEFAULT NULL COMMENT '关联知识点，JSON数组格式',
  `explanation` text COLLATE utf8mb4_unicode_ci COMMENT '答案解析',
  `usage_count` int NOT NULL DEFAULT '0' COMMENT '使用次数',
  `correct_rate` decimal(5,2) DEFAULT NULL COMMENT '正确率（百分比）',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `created_by` bigint DEFAULT NULL COMMENT '创建者ID，关联users表',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否有效：0-无效，1-有效',
  `review_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'APPROVED' COMMENT '审核状态：DRAFT/PENDING/APPROVED/REJECTED',
  `review_note` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '审核意见',
  `reviewed_by` bigint DEFAULT NULL COMMENT '审核人 users.id',
  `reviewed_at` datetime DEFAULT NULL COMMENT '审核时间',
  `source_question_id` bigint DEFAULT NULL COMMENT '迁移来源题目ID（questions.id）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `legacy_unassigned` tinyint(1) NOT NULL DEFAULT '0' COMMENT '历史未归属题标记：1=迁移前遗留且 course_id 为空；0=新题或已归属题',
  `discrimination` decimal(6,3) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_questions_course_id` (`course_id`) COMMENT '课程ID索引，用于查询课程所有题目',
  KEY `idx_questions_created_by` (`created_by`) COMMENT '创建者ID索引',
  KEY `idx_questions_course_type` (`course_id`,`type`),
  KEY `idx_questions_review_status` (`review_status`),
  KEY `idx_questions_source_question` (`source_question_id`),
  CONSTRAINT `fk_questions_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_questions_creator` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `chk_questions_course_required` CHECK (((`course_id` is not null) or (`legacy_unassigned` = 1)))
) ENGINE=InnoDB AUTO_INCREMENT=47180138 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='题库表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `random_student_picks`
--

DROP TABLE IF EXISTS `random_student_picks`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `random_student_picks` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `teaching_class_id` bigint DEFAULT NULL,
  `student_id` bigint NOT NULL,
  `activity_id` bigint DEFAULT NULL,
  `round` int NOT NULL DEFAULT '1',
  `picked_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `score` decimal(8,2) DEFAULT NULL,
  `note` varchar(500) DEFAULT NULL,
  `picked_by` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_random_pick_round` (`course_id`,`activity_id`,`round`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `reminders`
--

DROP TABLE IF EXISTS `reminders`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `reminders` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '提醒ID，主键自增',
  `reminder_type` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '提醒类型：ASSIGNMENT_DUE-作业截止，EXAM_REMINDER-考试提醒',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '提醒状态：PENDING-待发送，SENT-已发送，FAILED-发送失败',
  `user_id` bigint NOT NULL COMMENT '用户ID，关联users表',
  `task_id` bigint DEFAULT NULL COMMENT '任务ID，关联tasks表',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '提醒标题',
  `message` text COLLATE utf8mb4_unicode_ci COMMENT '提醒内容',
  `due_date` datetime DEFAULT NULL COMMENT '截止日期',
  `trigger_day` int DEFAULT NULL COMMENT '提前几天提醒',
  `scheduled_at` datetime DEFAULT NULL COMMENT '计划发送时间',
  `sent_at` datetime DEFAULT NULL COMMENT '实际发送时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_reminders_user_id` (`user_id`) COMMENT '用户ID索引，用于查询用户所有提醒',
  CONSTRAINT `fk_reminders_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7215021 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='催交提醒表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `resource_access_logs`
--

DROP TABLE IF EXISTS `resource_access_logs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `resource_access_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `resource_id` bigint NOT NULL COMMENT '资源ID',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID（冗余，便于按课程聚合）',
  `user_id` bigint DEFAULT NULL COMMENT '访问人ID；匿名或系统任务为 NULL',
  `action` varchar(16) NOT NULL COMMENT '动作：VIEW 预览 / DOWNLOAD 下载',
  `created_at` datetime NOT NULL COMMENT '发生时间',
  PRIMARY KEY (`id`),
  KEY `idx_ral_course_action` (`course_id`,`action`),
  KEY `idx_ral_resource` (`resource_id`)
) ENGINE=InnoDB AUTO_INCREMENT=7221231 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='课程资料访问日志';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `resource_recommendation_clicks`
--

DROP TABLE IF EXISTS `resource_recommendation_clicks`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `resource_recommendation_clicks` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `resource_id` bigint NOT NULL,
  `knowledge_point_id` bigint DEFAULT NULL,
  `clicked_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_rrc_student_course` (`student_id`,`course_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `resource_versions`
--

DROP TABLE IF EXISTS `resource_versions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `resource_versions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '版本ID，主键自增',
  `resource_id` bigint NOT NULL COMMENT '资源ID，关联resources表',
  `version_number` int NOT NULL COMMENT '版本号（从1开始递增）',
  `file_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '文件名称',
  `file_type` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `url` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '资源访问URL',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '版本更新说明',
  `file_size` bigint DEFAULT NULL COMMENT '文件大小（字节）',
  `uploader_id` bigint DEFAULT NULL COMMENT '上传者ID，关联users表',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否为当前版本：0-历史版本，1-当前版本',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_resource_versions_resource_version` (`resource_id`,`version_number`) COMMENT '资源-版本号唯一索引',
  CONSTRAINT `fk_resource_versions_resource` FOREIGN KEY (`resource_id`) REFERENCES `resources` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7205204 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='资源版本表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `resources`
--

DROP TABLE IF EXISTS `resources`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `resources` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '资源ID，主键自增',
  `file_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '文件名称',
  `file_type` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `url` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '资源访问URL',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `chapter_id` bigint DEFAULT NULL COMMENT '章节ID，关联course_chapters表',
  `teaching_class_id` bigint DEFAULT NULL COMMENT '教学班ID：NULL-课程全体学生可见；非NULL-仅该教学班在册学生可见',
  `uploader_id` bigint DEFAULT NULL COMMENT '上传者ID，关联users表',
  `upload_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '资源描述',
  `visible_to_all` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否对所有学生可见：0-仅教师可见，1-所有学生可见',
  `moderation_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'NORMAL' COMMENT '审核状态：NORMAL-正常；HIDDEN-已隐藏（读路径过滤，可恢复）',
  `lifecycle_status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PUBLISHED' COMMENT '语料生命周期：PUBLISHED-已发布（进入候选集）；ARCHIVED-已归档；OFFLINE-已下线（归档/下线不参与检索）',
  `moderation_reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '审核原因（管理员填写）',
  `moderated_at` datetime DEFAULT NULL COMMENT '最近一次审核时间',
  `moderated_by` bigint DEFAULT NULL COMMENT '最近一次审核管理员ID',
  PRIMARY KEY (`id`),
  KEY `idx_resources_course_id` (`course_id`) COMMENT '课程ID索引，用于查询课程所有资源',
  KEY `idx_resources_chapter_id` (`chapter_id`) COMMENT '章节ID索引，用于查询章节所有资源',
  KEY `fk_resources_uploader` (`uploader_id`),
  KEY `idx_resources_moderation` (`moderation_status`),
  KEY `idx_resources_lifecycle` (`lifecycle_status`),
  KEY `idx_resources_teaching_class` (`teaching_class_id`),
  CONSTRAINT `fk_resources_chapter` FOREIGN KEY (`chapter_id`) REFERENCES `course_chapters` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_resources_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_resources_teaching_class` FOREIGN KEY (`teaching_class_id`) REFERENCES `teaching_classes` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_resources_uploader` FOREIGN KEY (`uploader_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=7205100 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学资源表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `role_permissions`
--

DROP TABLE IF EXISTS `role_permissions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `role_permissions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '权限ID，主键自增',
  `role` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '角色标识',
  `permission_key` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '权限标识',
  `permission_name` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '权限名称',
  `permission_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'MENU' COMMENT '权限类型：MENU-菜单权限，BUTTON-按钮权限',
  `resource_path` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '资源路径',
  `parent_id` bigint DEFAULT NULL COMMENT '父权限ID',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序序号',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否有效：0-无效，1-有效',
  `description` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '权限描述',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `scope` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ALL' COMMENT 'ALL/SCHOOL/COLLEGE',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_role_permissions_role_scope_key` (`role`,`scope`,`permission_key`)
) ENGINE=InnoDB AUTO_INCREMENT=370114 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='角色权限表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `schools`
--

DROP TABLE IF EXISTS `schools`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `schools` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '学校ID，主键自增',
  `code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '学校编码',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '学校名称',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE-启用，ARCHIVED-归档',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_schools_code` (`code`) COMMENT '学校编码唯一索引'
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学校根（单校部署，一行）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `scorm_records`
--

DROP TABLE IF EXISTS `scorm_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `scorm_records` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course_id` bigint NOT NULL,
  `student_id` bigint NOT NULL,
  `item_id` varchar(255) NOT NULL,
  `status` varchar(32) NOT NULL DEFAULT 'COMPLETED',
  `completion_score` decimal(8,2) DEFAULT NULL,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_scorm_record` (`course_id`,`student_id`,`item_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `semesters`
--

DROP TABLE IF EXISTS `semesters`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `semesters` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(64) NOT NULL COMMENT '学期名称，如 2026-2027-1',
  `start_date` date NOT NULL COMMENT '开始日期',
  `end_date` date NOT NULL COMMENT '结束日期',
  `status` varchar(16) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE-在册；ARCHIVED-已归档',
  `archived_at` datetime DEFAULT NULL COMMENT '归档时间（未归档为空）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_semesters_name` (`name`) COMMENT '学期名唯一，防重名注册',
  KEY `idx_semesters_status_end` (`status`,`end_date`) COMMENT '归档过期学期的扫描索引'
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学期注册表（2026-10-13 新增，角色矩阵①②）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `sign_in_records`
--

DROP TABLE IF EXISTS `sign_in_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sign_in_records` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID，主键自增',
  `sign_in_id` bigint NOT NULL COMMENT '关联签到活动ID，关联sign_ins表',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ABSENT' COMMENT '签到结果：SIGNED/LATE/ABSENT/LEAVE',
  `sign_time` datetime DEFAULT NULL COMMENT '签到时间',
  `ip` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '签到IP',
  `user_agent` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '用户代理(UA)',
  `photo_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '拍照核验地址(人脸/普通签到使用)',
  `latitude` double DEFAULT NULL COMMENT '纬度(LOCATION类型使用)',
  `longitude` double DEFAULT NULL COMMENT '经度(LOCATION类型使用)',
  `submitted_code` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学生提交的签到码/二维码(CODE/QR类型校验用，P1-2)',
  `submitted_gesture` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学生提交的手势(GESTURE类型校验用，P1-2)',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sign_in_student` (`sign_in_id`,`student_id`) COMMENT '同一签到每位学生仅一条记录',
  KEY `idx_sign_in_records_student_id` (`student_id`) COMMENT '学生ID索引',
  KEY `idx_sign_in_records_status` (`status`) COMMENT '状态索引',
  CONSTRAINT `fk_sign_in_records_sign_in` FOREIGN KEY (`sign_in_id`) REFERENCES `sign_ins` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_sign_in_records_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7215161 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='签到记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `sign_ins`
--

DROP TABLE IF EXISTS `sign_ins`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sign_ins` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '签到ID，主键自增',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `chapter_id` bigint DEFAULT NULL COMMENT '章节ID，关联course_chapters表，空表示整课签到',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '签到标题',
  `type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '签到类型：NORMAL/GESTURE/LOCATION/QR/CODE',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING/ONGOING/CLOSED',
  `duration_minutes` int DEFAULT NULL COMMENT '签到窗口时长(分钟)',
  `gesture` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手势签到手势码(GESTURE类型使用)',
  `sign_code` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '二维码/签到码(QR/CODE类型使用)',
  `location_latitude` double DEFAULT NULL COMMENT '定位签到中心点纬度（V59）',
  `location_longitude` double DEFAULT NULL COMMENT '定位签到中心点经度（V59）',
  `location_radius_meters` int DEFAULT NULL COMMENT '定位签到允许半径（米，10–5000；V59）',
  `creator_id` bigint DEFAULT NULL COMMENT '发起教师ID，关联users表',
  `started_at` datetime DEFAULT NULL COMMENT '开始时间',
  `closed_at` datetime DEFAULT NULL COMMENT '结束时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `teaching_class_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_sign_ins_course_id` (`course_id`) COMMENT '课程ID索引',
  KEY `idx_sign_ins_chapter_id` (`chapter_id`) COMMENT '章节ID索引',
  KEY `idx_sign_ins_creator_id` (`creator_id`) COMMENT '发起教师索引',
  KEY `idx_sign_ins_status` (`status`) COMMENT '状态索引',
  CONSTRAINT `fk_sign_ins_chapter` FOREIGN KEY (`chapter_id`) REFERENCES `course_chapters` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_sign_ins_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_sign_ins_creator` FOREIGN KEY (`creator_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=7215003 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课堂签到表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `student_mastery`
--

DROP TABLE IF EXISTS `student_mastery`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `student_mastery` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `student_id` bigint NOT NULL,
  `course_id` bigint NOT NULL,
  `knowledge_point_id` bigint NOT NULL,
  `consecutive_correct` int NOT NULL DEFAULT '0',
  `status` varchar(16) NOT NULL DEFAULT 'TO_CONSOLIDATE',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_student_mastery` (`student_id`,`course_id`,`knowledge_point_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `submissions`
--

DROP TABLE IF EXISTS `submissions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `submissions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '提交ID，主键自增',
  `task_id` bigint NOT NULL COMMENT '任务ID，关联tasks表',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `content` text COLLATE utf8mb4_unicode_ci COMMENT '提交的文本内容',
  `file_urls` json DEFAULT NULL COMMENT '提交的文件URL列表，JSON数组格式',
  `submission_data` json DEFAULT NULL COMMENT '提交的其他数据，JSON格式',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'SUBMITTED' COMMENT '提交状态：SUBMITTED-已提交，GRADED-已批改，RETURNED-已退回',
  `submitted_at` datetime DEFAULT NULL COMMENT '提交时间',
  `graded_at` datetime DEFAULT NULL COMMENT '批改时间',
  `returned_at` datetime DEFAULT NULL COMMENT '退回时间',
  `score` decimal(5,2) DEFAULT NULL COMMENT '得分',
  `feedback` text COLLATE utf8mb4_unicode_ci COMMENT '教师反馈',
  `ai_feedback` text COLLATE utf8mb4_unicode_ci COMMENT 'AI自动反馈',
  `grader_id` bigint DEFAULT NULL COMMENT '批改人ID，关联users表',
  `attempt_number` int NOT NULL DEFAULT '1' COMMENT '提交次数',
  `is_late` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否迟交：0-按时，1-迟交',
  `late_penalty` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '迟交扣分',
  `time_spent` int NOT NULL DEFAULT '0' COMMENT '花费时间（秒）',
  `view_count` int NOT NULL DEFAULT '0' COMMENT '查看次数',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `teaching_class_id` bigint DEFAULT NULL COMMENT '提交时学生所在教学班快照（WP7）：从成员关系解析，转班不漂移',
  `group_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_submissions_task_student_attempt` (`task_id`,`student_id`,`attempt_number`) COMMENT '任务-学生-尝试次数唯一：防止并发生成重复提交记录',
  KEY `idx_submissions_task_id` (`task_id`) COMMENT '任务ID索引，用于查询任务所有提交',
  KEY `idx_submissions_student_id` (`student_id`) COMMENT '学生ID索引，用于查询学生所有提交',
  KEY `fk_submissions_grader` (`grader_id`),
  KEY `idx_submissions_task_student` (`task_id`,`student_id`),
  KEY `idx_submissions_task_status` (`task_id`,`status`),
  CONSTRAINT `fk_submissions_grader` FOREIGN KEY (`grader_id`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_submissions_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_submissions_task` FOREIGN KEY (`task_id`) REFERENCES `tasks` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7015350 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='提交记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `system_configs`
--

DROP TABLE IF EXISTS `system_configs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `system_configs` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '配置ID，主键自增',
  `config_key` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '配置键',
  `config_value` text COLLATE utf8mb4_unicode_ci COMMENT '配置值',
  `config_group` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '配置分组',
  `config_type` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'STRING' COMMENT '配置类型：STRING-字符串，NUMBER-数字，BOOLEAN-布尔，JSON-JSON',
  `description` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '配置描述',
  `is_public` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否公开：0-不公开，1-公开',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序序号',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_system_configs_key` (`config_key`) COMMENT '配置键唯一索引',
  KEY `idx_system_configs_group` (`config_group`) COMMENT '配置分组索引，用于按分组查询'
) ENGINE=InnoDB AUTO_INCREMENT=380111 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统配置表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `task_completions`
--

DROP TABLE IF EXISTS `task_completions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `task_completions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '完成记录ID，主键自增',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `task_id` bigint NOT NULL COMMENT '任务ID，关联tasks表',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `chapter_id` bigint DEFAULT NULL COMMENT '章节ID，关联course_chapters表',
  `task_type` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '任务类型（与tasks.task_type对齐）',
  `completion_type` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '完成方式：VIDEO/DOC/READING/QUIZ/ASSIGNMENT',
  `watched_duration` int DEFAULT NULL COMMENT '视频已观看时长（秒，累计）',
  `last_position` int DEFAULT NULL COMMENT '视频最近播放位置（秒）',
  `total_duration` int DEFAULT NULL COMMENT '视频总时长（秒）',
  `score` decimal(10,2) DEFAULT NULL COMMENT '测验得分',
  `completed` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已完成：0-否，1-是',
  `completed_at` datetime DEFAULT NULL COMMENT '完成时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `teaching_class_id` bigint DEFAULT NULL COMMENT '完成记录落库时学生所在教学班快照（WP7）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_task_completion` (`student_id`,`task_id`) COMMENT '学生-任务唯一，避免重复记录',
  KEY `idx_tc_course` (`course_id`) COMMENT '课程索引',
  KEY `idx_tc_chapter` (`chapter_id`) COMMENT '章节索引',
  KEY `idx_tc_student_course` (`student_id`,`course_id`) COMMENT '学生-课程联合索引：课程进度聚合与学习中心查询'
) ENGINE=InnoDB AUTO_INCREMENT=7011321 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务点完成记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `task_rubric_criteria`
--

DROP TABLE IF EXISTS `task_rubric_criteria`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `task_rubric_criteria` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `task_id` bigint NOT NULL COMMENT '所属任务',
  `name` varchar(120) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '分项名称',
  `description` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '分项说明',
  `max_score` decimal(10,2) NOT NULL COMMENT '分项满分',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '展示顺序',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_rubric_task` (`task_id`,`sort_order`)
) ENGINE=InnoDB AUTO_INCREMENT=7201213 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务评分量规分项';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `task_teaching_classes`
--

DROP TABLE IF EXISTS `task_teaching_classes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `task_teaching_classes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_id` bigint NOT NULL COMMENT '任务ID，关联tasks表',
  `teaching_class_id` bigint NOT NULL COMMENT '目标教学班ID，关联teaching_classes表',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_task_teaching_class` (`task_id`,`teaching_class_id`) COMMENT '任务-教学班唯一索引',
  KEY `idx_task_teaching_class_tc` (`teaching_class_id`) COMMENT '教学班索引',
  CONSTRAINT `fk_task_teaching_class_task` FOREIGN KEY (`task_id`) REFERENCES `tasks` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_task_teaching_class_tc` FOREIGN KEY (`teaching_class_id`) REFERENCES `teaching_classes` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=29 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务目标教学班：visibility=CLASSES 时的可见/可做范围';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `tasks`
--

DROP TABLE IF EXISTS `tasks`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tasks` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '任务ID，主键自增',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '任务标题',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '任务描述',
  `task_type` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '任务类型：assignment-作业，quiz-测验，project-项目',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `creator_id` bigint DEFAULT NULL COMMENT '创建者ID，关联users表',
  `chapter_id` bigint DEFAULT NULL COMMENT '关联章节ID，用于章节任务点绑定',
  `due_date` datetime DEFAULT NULL COMMENT '截止日期',
  `max_score` decimal(5,2) NOT NULL DEFAULT '100.00' COMMENT '满分',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT '任务状态（大写）：DRAFT-草稿，PUBLISHED-已发布，CLOSED-已关闭',
  `is_published` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已发布：0-未发布，1-已发布',
  `submission_format` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '提交格式：text-文本，file-文件，both-两者均可',
  `requirements` text COLLATE utf8mb4_unicode_ci COMMENT '详细要求',
  `attachment_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '任务附件URL',
  `start_date` datetime DEFAULT NULL COMMENT '开始日期',
  `late_penalty_per_day` decimal(5,2) DEFAULT '10.00' COMMENT '逾期每天扣分比例(%)：可配逾期策略，替代硬编码10%/天；NULL表示用默认10%',
  `max_submissions` int DEFAULT '0' COMMENT '最大提交次数：0或不设表示不限；>0时超过即禁止再提交',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `visibility` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'COURSE' COMMENT '可见范围：COURSE-课程全部教学班，CLASSES-仅目标教学班',
  `allow_late` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否允许逾期提交：1-允许（默认），0-截止后拒收',
  `score_visible_at` datetime DEFAULT NULL COMMENT '分数公布时间；NULL=批改后立即可见',
  `answer_visible_at` datetime DEFAULT NULL COMMENT '答案与解析公布时间；NULL=提交后立即可见',
  `pass_score` decimal(6,2) DEFAULT NULL COMMENT '及格分；NULL=不自动打回，低于该分自动退回',
  `question_ids` json DEFAULT NULL COMMENT '题目ID有序数组（与 chapter_items.question_ids 同构；空=纯文本作业）',
  `group_mode` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'INDIVIDUAL',
  `group_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_tasks_course_id` (`course_id`) COMMENT '课程ID索引，用于查询课程所有任务',
  KEY `idx_tasks_creator_id` (`creator_id`) COMMENT '创建者ID索引',
  KEY `idx_tasks_chapter_id` (`chapter_id`) COMMENT '章节ID索引，用于查询章节下任务点',
  CONSTRAINT `fk_tasks_chapter` FOREIGN KEY (`chapter_id`) REFERENCES `course_chapters` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_tasks_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_tasks_creator` FOREIGN KEY (`creator_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=7010288 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `teaching_class_admin_classes`
--

DROP TABLE IF EXISTS `teaching_class_admin_classes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `teaching_class_admin_classes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teaching_class_id` bigint NOT NULL COMMENT '教学班ID，关联teaching_classes表',
  `admin_class_id` bigint NOT NULL COMMENT '来源行政班ID，关联admin_classes表',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/REMOVED',
  `imported_by` bigint DEFAULT NULL COMMENT '导入人ID，关联users表',
  `imported_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '导入时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tc_admin_class` (`teaching_class_id`,`admin_class_id`) COMMENT '教学班-行政班唯一索引',
  KEY `idx_tc_admin_class_admin` (`admin_class_id`) COMMENT '行政班索引',
  KEY `fk_tc_admin_class_imported_by` (`imported_by`),
  CONSTRAINT `fk_tc_admin_class_admin` FOREIGN KEY (`admin_class_id`) REFERENCES `admin_classes` (`id`) ON DELETE RESTRICT,
  CONSTRAINT `fk_tc_admin_class_imported_by` FOREIGN KEY (`imported_by`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_tc_admin_class_tc` FOREIGN KEY (`teaching_class_id`) REFERENCES `teaching_classes` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7225012 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学班—行政班来源关系；一个教学班可来自多个行政班';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `teaching_class_invite_logs`
--

DROP TABLE IF EXISTS `teaching_class_invite_logs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `teaching_class_invite_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teaching_class_id` bigint NOT NULL COMMENT '教学班ID',
  `invite_code` varchar(32) NOT NULL COMMENT '当次使用的邀请码',
  `action` varchar(16) NOT NULL COMMENT '动作：GENERATE/REVOKE/JOIN',
  `operator_id` bigint DEFAULT NULL COMMENT '生成/停用的教师ID',
  `student_id` bigint DEFAULT NULL COMMENT '按码加入的学生ID',
  `ip` varchar(64) DEFAULT NULL COMMENT '按码加入时的客户端IP',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发生时间',
  PRIMARY KEY (`id`),
  KEY `idx_tcil_class_time` (`teaching_class_id`,`created_at`),
  KEY `idx_tcil_code` (`invite_code`)
) ENGINE=InnoDB AUTO_INCREMENT=7224007 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='教学班邀请码操作与使用留痕';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `teaching_classes`
--

DROP TABLE IF EXISTS `teaching_classes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `teaching_classes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '教学班ID，主键自增',
  `course_id` bigint NOT NULL COMMENT '所属课程ID，关联courses表',
  `name` varchar(120) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '教学班名称，如：Python程序设计 默认教学班',
  `code` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '教学班编号（可选）',
  `lead_teacher_id` bigint NOT NULL COMMENT '唯一主讲教师，关联users表',
  `capacity` int DEFAULT NULL COMMENT '容量；NULL 表示不限制',
  `invite_code` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '教学班邀请码；NULL 表示未生成',
  `invite_expires_at` datetime DEFAULT NULL COMMENT '邀请码失效时间；NULL 表示未生成',
  `invite_enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '邀请码开关：1 启用，0 停用',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ACTIVE/CLOSED',
  `created_by` bigint DEFAULT NULL COMMENT '创建人ID，关联users表',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_teaching_classes_course_name` (`course_id`,`name`) COMMENT '课程-教学班名称唯一索引',
  UNIQUE KEY `uk_teaching_classes_invite_code` (`invite_code`),
  KEY `idx_teaching_classes_course` (`course_id`) COMMENT '课程索引',
  KEY `idx_teaching_classes_lead` (`lead_teacher_id`) COMMENT '主讲教师索引',
  KEY `idx_teaching_classes_status` (`status`) COMMENT '状态索引',
  KEY `fk_teaching_classes_creator` (`created_by`),
  CONSTRAINT `fk_teaching_classes_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_teaching_classes_creator` FOREIGN KEY (`created_by`) REFERENCES `users` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_teaching_classes_lead` FOREIGN KEY (`lead_teacher_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT
) ENGINE=InnoDB AUTO_INCREMENT=211 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教学班：课程下的开课单元，一个主讲';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `tenants`
--

DROP TABLE IF EXISTS `tenants`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `tenants` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '租户编码',
  `name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '租户名称',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '是否启用',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `max_courses` int NOT NULL DEFAULT '100',
  `max_users` int NOT NULL DEFAULT '1000',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tenants_code` (`code`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='租户（多租户扩展点）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `textbook_chapters`
--

DROP TABLE IF EXISTS `textbook_chapters`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `textbook_chapters` (
  `id` bigint NOT NULL COMMENT '教材章ID = course_id*100 + 章号',
  `course_id` bigint NOT NULL COMMENT '课程ID',
  `chapter_no` int NOT NULL COMMENT '教材章号 1-9',
  `title` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '教材章标题',
  `document_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'RAG 语料文档名',
  `content_chars` int NOT NULL COMMENT '清洗后正文字符数',
  `raw_chars` int DEFAULT NULL COMMENT '清洗前字符数',
  `exercises_trimmed` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否截断习题部分',
  `platform_chapter_id` bigint DEFAULT NULL COMMENT '映射的平台教学章 course_chapters.id',
  `source_file` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '权威教材文件名',
  `source_sha256` char(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '教材 DOCX 的 SHA-256',
  `content_sha256` char(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '清洗后正文章节内容的 SHA-256',
  `created_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_textbook_chapter` (`course_id`,`chapter_no`),
  KEY `idx_textbook_platform` (`course_id`,`platform_chapter_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='教材章节主表（K-05：4178 计算机网络第8版 9 章）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `user_sessions`
--

DROP TABLE IF EXISTS `user_sessions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_sessions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '会话ID，主键自增',
  `user_id` bigint NOT NULL COMMENT '用户ID，关联users表',
  `session_token` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '访问令牌（JWT）',
  `refresh_token` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '刷新令牌',
  `device_name` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `browser` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '浏览器信息',
  `operating_system` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作系统信息',
  `ip_address` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '登录IP地址',
  `location` varchar(200) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '登录地理位置',
  `user_agent` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '完整User-Agent字符串',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '会话是否有效：0-失效，1-有效',
  `is_current` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否为当前会话：0-否，1-是',
  `login_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登录时间',
  `last_activity` datetime DEFAULT NULL COMMENT '最后活动时间',
  `expires_at` datetime NOT NULL COMMENT '会话过期时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_sessions_user_id` (`user_id`) COMMENT '用户ID索引，用于查询用户所有会话',
  KEY `idx_user_sessions_token` (`session_token`(191)) COMMENT '访问令牌索引（前缀索引，避免超长索引）',
  CONSTRAINT `fk_user_sessions_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=622011 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户会话表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `users`
--

DROP TABLE IF EXISTS `users`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '用户ID，主键自增',
  `email` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '用户邮箱，唯一登录凭证',
  `username` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '用户名，唯一登录凭证',
  `password` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '加密后的用户密码（BCrypt）',
  `full_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '用户真实姓名',
  `role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'STUDENT' COMMENT '用户角色：ADMIN-管理员，TEACHER-教师，STUDENT-学生',
  `is_active` tinyint(1) NOT NULL DEFAULT '1' COMMENT '账户是否激活：0-禁用，1-启用',
  `is_verified` tinyint(1) NOT NULL DEFAULT '0' COMMENT '邮箱是否验证：0-未验证，1-已验证',
  `avatar_url` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '用户头像URL',
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手机号码',
  `gender` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '性别：MALE/FEMALE/OTHER',
  `student_id` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '学号（仅学生）',
  `major` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '专业（仅学生）',
  `grade` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '年级（仅学生）',
  `teacher_id` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '教师工号（仅教师）',
  `department` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '所属院系（仅教师）',
  `title` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '职称（仅教师）',
  `bio` text COLLATE utf8mb4_unicode_ci COMMENT '个人简介',
  `notification_settings` json DEFAULT NULL COMMENT '通知设置，JSON格式存储',
  `failed_login_attempts` int NOT NULL DEFAULT '0' COMMENT '登录失败次数，用于账户锁定',
  `locked_until` datetime DEFAULT NULL COMMENT '账户锁定截止时间',
  `ban_reason` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '封禁原因（经内容审核封禁时写入）',
  `banned_at` datetime DEFAULT NULL COMMENT '封禁时间',
  `banned_by` bigint DEFAULT NULL COMMENT '执行封禁的管理员ID',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除：0正常/1已删除',
  `register_ip` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '注册IP地址',
  `last_login` datetime DEFAULT NULL COMMENT '最后登录时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `school_id` bigint DEFAULT NULL COMMENT '学校ID',
  `college_id` bigint DEFAULT NULL COMMENT '学院ID',
  `major_id` bigint DEFAULT NULL COMMENT '专业ID',
  `admin_class_id` bigint DEFAULT NULL COMMENT '行政班ID（目标列，过渡期保留 class_id）',
  `admin_scope` varchar(16) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'SCHOOL/COLLEGE；仅 ADMIN 使用',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_users_email` (`email`) COMMENT '邮箱唯一索引',
  UNIQUE KEY `uk_users_username` (`username`) COMMENT '用户名唯一索引',
  KEY `idx_users_role` (`role`) COMMENT '角色索引，用于按角色查询',
  KEY `idx_users_banned` (`banned_at`),
  KEY `idx_users_college` (`college_id`),
  KEY `idx_users_admin_class` (`admin_class_id`),
  KEY `idx_users_admin_scope` (`admin_scope`,`college_id`),
  FULLTEXT KEY `ft_users_search` (`username`,`full_name`,`email`),
  CONSTRAINT `fk_users_admin_class` FOREIGN KEY (`admin_class_id`) REFERENCES `admin_classes` (`id`) ON DELETE SET NULL,
  CONSTRAINT `ck_users_gender` CHECK (((`gender` is null) or (`gender` in (_utf8mb4'MALE',_utf8mb4'FEMALE',_utf8mb4'OTHER'))))
) ENGINE=InnoDB AUTO_INCREMENT=2161 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `verification_codes`
--

DROP TABLE IF EXISTS `verification_codes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `verification_codes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '验证码ID，主键自增',
  `email` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '邮箱（邮箱验证码时不为空）',
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手机号（手机验证码时不为空）',
  `code` varchar(10) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '验证码内容',
  `type` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '验证码类型：REGISTER-注册，LOGIN-登录，RESET_PASSWORD-重置密码',
  `used` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已使用：0-未使用，1-已使用',
  `expires_at` datetime NOT NULL COMMENT '验证码过期时间',
  `ip_address` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发送验证码的IP地址',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_verification_codes_email` (`email`) COMMENT '邮箱索引，用于查询邮箱验证码',
  KEY `idx_verification_codes_phone` (`phone`) COMMENT '手机号索引，用于查询手机验证码',
  KEY `idx_verification_codes_expires_at` (`expires_at`) COMMENT '过期时间索引，用于清理过期验证码'
) ENGINE=InnoDB AUTO_INCREMENT=630139 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='验证码表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `video_learning_records`
--

DROP TABLE IF EXISTS `video_learning_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `video_learning_records` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID，主键自增',
  `user_id` bigint NOT NULL COMMENT '用户ID，关联users表',
  `resource_id` bigint NOT NULL COMMENT '视频资源ID，关联resources表',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，由resource_id关联resources解析，用于按课程统计视频完播',
  `watch_duration` int NOT NULL DEFAULT '0' COMMENT '观看时长（秒）',
  `progress` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '观看进度（百分比）',
  `last_position` int NOT NULL DEFAULT '0' COMMENT '上次观看位置（秒）',
  `complete_count` int NOT NULL DEFAULT '0' COMMENT '完成观看次数',
  `last_watched_at` datetime DEFAULT NULL COMMENT '上次观看时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_video_learning_user_resource` (`user_id`,`resource_id`) COMMENT '用户-资源唯一索引，每个用户每个视频只有一条记录',
  KEY `fk_video_learning_resource` (`resource_id`),
  KEY `fk_video_learning_course` (`course_id`),
  CONSTRAINT `fk_video_learning_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_video_learning_resource` FOREIGN KEY (`resource_id`) REFERENCES `resources` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_video_learning_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7222061 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='视频学习记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `video_watch_sessions`
--

DROP TABLE IF EXISTS `video_watch_sessions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `video_watch_sessions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '会话ID，主键自增',
  `user_id` bigint NOT NULL COMMENT '用户ID，关联users表',
  `resource_id` bigint NOT NULL COMMENT '视频资源ID，关联resources表',
  `start_position` int NOT NULL DEFAULT '0' COMMENT '开始位置（秒）',
  `end_position` int NOT NULL DEFAULT '0' COMMENT '结束位置（秒）',
  `duration` int NOT NULL DEFAULT '0' COMMENT '本次观看时长（秒）',
  `started_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
  `ended_at` datetime DEFAULT NULL COMMENT '结束时间',
  PRIMARY KEY (`id`),
  KEY `idx_video_watch_sessions_user_id` (`user_id`) COMMENT '用户ID索引，用于查询用户所有观看会话',
  KEY `fk_video_watch_resource` (`resource_id`),
  CONSTRAINT `fk_video_watch_resource` FOREIGN KEY (`resource_id`) REFERENCES `resources` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_video_watch_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7223121 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='视频观看会话表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `vote_records`
--

DROP TABLE IF EXISTS `vote_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `vote_records` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID，主键自增',
  `vote_id` bigint NOT NULL COMMENT '关联投票ID，关联votes表',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `choice` text COLLATE utf8mb4_unicode_ci COMMENT '选择项JSON：单选择字符串，多选择数组',
  `text_answer` text COLLATE utf8mb4_unicode_ci COMMENT '文本回答(TEXT模式使用)',
  `ip` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '投票IP',
  `user_agent` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '用户代理(UA)',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_vote_student` (`vote_id`,`student_id`) COMMENT '同一投票每位学生仅一条记录',
  KEY `idx_vote_records_student_id` (`student_id`) COMMENT '学生ID索引',
  CONSTRAINT `fk_vote_records_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_vote_records_vote` FOREIGN KEY (`vote_id`) REFERENCES `votes` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7016646 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='投票记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `votes`
--

DROP TABLE IF EXISTS `votes`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `votes` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '投票ID，主键自增',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `chapter_id` bigint DEFAULT NULL COMMENT '章节ID，关联course_chapters表，空表示整课投票',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '投票标题',
  `description` text COLLATE utf8mb4_unicode_ci COMMENT '投票描述',
  `vote_mode` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '投票模式：SINGLE_CHOICE/MULTIPLE_CHOICE/TEXT',
  `options` text COLLATE utf8mb4_unicode_ci COMMENT '选项JSON数组：[{"id":"a","text":"..."}]',
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING/ONGOING/CLOSED',
  `creator_id` bigint DEFAULT NULL COMMENT '发起教师ID，关联users表',
  `started_at` datetime DEFAULT NULL COMMENT '开始时间',
  `closed_at` datetime DEFAULT NULL COMMENT '结束时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `teaching_class_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_votes_course_id` (`course_id`) COMMENT '课程ID索引',
  KEY `idx_votes_chapter_id` (`chapter_id`) COMMENT '章节ID索引',
  KEY `idx_votes_creator_id` (`creator_id`) COMMENT '发起教师索引',
  KEY `idx_votes_status` (`status`) COMMENT '状态索引',
  CONSTRAINT `fk_votes_chapter` FOREIGN KEY (`chapter_id`) REFERENCES `course_chapters` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_votes_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_votes_creator` FOREIGN KEY (`creator_id`) REFERENCES `users` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=7216002 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课堂投票问卷表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Table structure for table `wrong_questions`
--

DROP TABLE IF EXISTS `wrong_questions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `wrong_questions` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '错题ID，主键自增',
  `student_id` bigint NOT NULL COMMENT '学生ID，关联users表',
  `question_id` bigint NOT NULL COMMENT '题目ID，关联questions表',
  `course_id` bigint DEFAULT NULL COMMENT '课程ID，关联courses表',
  `wrong_answer` text COLLATE utf8mb4_unicode_ci COMMENT '错误答案',
  `reason` text COLLATE utf8mb4_unicode_ci COMMENT '错误原因',
  `ai_analysis` text COLLATE utf8mb4_unicode_ci COMMENT 'AI 错因分析（错题产生时由 AI 自动生成，支撑"错题→AI分析→推送练习"闭环）',
  `mastered` tinyint(1) NOT NULL DEFAULT '0' COMMENT '是否已掌握：0-未掌握，1-已掌握',
  `source_type` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '来源类型：exam-考试，quiz-测验，practice-练习',
  `practice_count` int NOT NULL DEFAULT '0' COMMENT '练习次数',
  `last_practiced_at` datetime DEFAULT NULL COMMENT '最后练习时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wrong_questions_student_question` (`student_id`,`question_id`) COMMENT '学生-题目唯一索引，防止重复记录',
  KEY `fk_wrong_questions_question` (`question_id`),
  KEY `fk_wrong_questions_course` (`course_id`),
  CONSTRAINT `fk_wrong_questions_course` FOREIGN KEY (`course_id`) REFERENCES `courses` (`id`) ON DELETE SET NULL,
  CONSTRAINT `fk_wrong_questions_question` FOREIGN KEY (`question_id`) REFERENCES `questions` (`id`) ON DELETE CASCADE,
  CONSTRAINT `fk_wrong_questions_student` FOREIGN KEY (`student_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7216023 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='错题表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-17 17:20:39
