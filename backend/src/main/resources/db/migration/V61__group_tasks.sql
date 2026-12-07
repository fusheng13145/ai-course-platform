-- 分组任务（PBL）：教师按课程发布任务，每个固定分组提交一份，教师按组评分。
-- 与个人作业 tasks/submissions 分离：分组任务的提交单元是 course_groups，不是一个学生。
CREATE TABLE IF NOT EXISTS group_tasks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    course_id BIGINT NOT NULL COMMENT '课程ID（courses.id）',
    title VARCHAR(200) NOT NULL COMMENT '任务标题',
    description TEXT NULL COMMENT '任务说明',
    due_at DATETIME NULL COMMENT '截止时间（NULL=不设截止）',
    max_score DECIMAL(6,2) NOT NULL DEFAULT 100.00 COMMENT '满分',
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/CLOSED',
    created_by BIGINT NULL COMMENT '创建教师ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    KEY idx_group_tasks_course (course_id, status, created_at) COMMENT '按课程取任务'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程分组任务';

CREATE TABLE IF NOT EXISTS group_task_submissions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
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
    UNIQUE KEY uk_gts_task_group (task_id, group_id) COMMENT '一个组每个任务一份提交',
    KEY idx_gts_task_status (task_id, status) COMMENT '按任务统计提交',
    KEY idx_gts_course_group (course_id, group_id) COMMENT '按课程/组取提交'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='分组任务提交';
