-- V46（2026-12-05）：章节任务点学习流（对标超星学习通「章节 → 任务点 → 完成度 → 章节测验」）。
-- 边界（项目主 2026-12-05 授权）：只新增——4 张新表 + notes / discussion_topics 的加性列；
-- 不改任何旧表语义、不删数据、不在迁移里回填。存量章节正文 / 资料的章节归属 / 作业的章节归属
-- 由 ChapterItemReconcileComponent 在读取时按同一规则补建任务点（规则只此一份，迁移不复制一遍）。
-- 回滚：
--   DROP TABLE chapter_annotations, chapter_quiz_attempts, chapter_item_progress, chapter_items;
--   ALTER TABLE notes DROP COLUMN item_id;
--   ALTER TABLE discussion_topics DROP COLUMN anonymous, DROP COLUMN view_count;

-- --------------------------------------------------------------------
-- 1. chapter_items：章节内的学习单元（图文 / 视频 / 文档 / 章节测验 / 作业）
-- --------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS chapter_items (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节任务点';

-- --------------------------------------------------------------------
-- 2. chapter_item_progress：学生每个任务点的学习进度与完成态
-- --------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS chapter_item_progress (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节任务点学习进度';

-- --------------------------------------------------------------------
-- 3. chapter_quiz_attempts：章节测验作答（每次作答一行，保留判分明细）
-- --------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS chapter_quiz_attempts (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节测验作答';

-- --------------------------------------------------------------------
-- 4. chapter_annotations：学生在图文任务点上的标注（划线 + 批注）
-- --------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS chapter_annotations (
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='章节图文标注';

-- --------------------------------------------------------------------
-- 5. notes.item_id：笔记挂靠到章节任务点（可空；存量笔记保持 NULL）
-- --------------------------------------------------------------------
SET @v46_col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notes' AND COLUMN_NAME = 'item_id');
SET @v46_ddl := IF(@v46_col_exists = 0,
    'ALTER TABLE notes ADD COLUMN item_id BIGINT NULL COMMENT ''笔记挂靠的章节任务点（V46，可空）''',
    'SELECT 1');
PREPARE v46_stmt FROM @v46_ddl;
EXECUTE v46_stmt;
DEALLOCATE PREPARE v46_stmt;

-- --------------------------------------------------------------------
-- 6. discussion_topics：匿名话题与浏览数
-- --------------------------------------------------------------------
SET @v46_col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'discussion_topics' AND COLUMN_NAME = 'anonymous');
SET @v46_ddl := IF(@v46_col_exists = 0,
    'ALTER TABLE discussion_topics ADD COLUMN anonymous TINYINT(1) NOT NULL DEFAULT 0 COMMENT ''是否匿名：0-否，1-是（学生侧隐藏发起人）''',
    'SELECT 1');
PREPARE v46_stmt FROM @v46_ddl;
EXECUTE v46_stmt;
DEALLOCATE PREPARE v46_stmt;

SET @v46_col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'discussion_topics' AND COLUMN_NAME = 'view_count');
SET @v46_ddl := IF(@v46_col_exists = 0,
    'ALTER TABLE discussion_topics ADD COLUMN view_count INT NOT NULL DEFAULT 0 COMMENT ''浏览数''',
    'SELECT 1');
PREPARE v46_stmt FROM @v46_ddl;
EXECUTE v46_stmt;
DEALLOCATE PREPARE v46_stmt;
