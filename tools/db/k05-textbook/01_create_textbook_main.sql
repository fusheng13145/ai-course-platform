-- K-05：4178《计算机网络》教材 9 章主表（技术准备稿，待教师确认权威教材后由项目主执行）
-- 目标库：ai_course_platform（MySQL 8.4）；本脚本幂等（IF NOT EXISTS）。
-- 说明：主表独立于 course_chapters（平台教学章），通过 platform_chapter_id 建立映射，不改动既有业务表。

CREATE TABLE IF NOT EXISTS textbook_chapters (
    id BIGINT NOT NULL COMMENT '教材章ID = course_id*100 + 章号',
    course_id BIGINT NOT NULL COMMENT '课程ID',
    chapter_no INT NOT NULL COMMENT '教材章号 1-9',
    title VARCHAR(200) NOT NULL COMMENT '教材章标题',
    document_name VARCHAR(255) NOT NULL COMMENT 'RAG 语料文档名',
    content_chars INT NOT NULL COMMENT '清洗后正文字符数',
    raw_chars INT NULL COMMENT '清洗前字符数',
    exercises_trimmed TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否截断习题部分',
    platform_chapter_id BIGINT NULL COMMENT '映射的平台教学章 course_chapters.id',
    source_file VARCHAR(255) NOT NULL COMMENT '权威教材文件名',
    source_sha256 CHAR(64) NOT NULL COMMENT '教材 DOCX 的 SHA-256',
    content_sha256 CHAR(64) NOT NULL COMMENT '清洗后正文章节内容的 SHA-256',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_textbook_chapter (course_id, chapter_no),
    KEY idx_textbook_platform (course_id, platform_chapter_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='教材章节主表（K-05：4178 计算机网络第8版 9 章）';
