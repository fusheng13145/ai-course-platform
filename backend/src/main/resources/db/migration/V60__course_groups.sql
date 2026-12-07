-- 课程固定分组（PBL 基础）：教师建组、分配成员；学生查看自己所在组。
-- 一个学生在同一门课内只允许落入一个组（uk_cgm_course_student），跨课程互不影响。
CREATE TABLE IF NOT EXISTS course_groups (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    course_id BIGINT NOT NULL COMMENT '课程ID（courses.id）',
    name VARCHAR(80) NOT NULL COMMENT '分组名称',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '排序（越小越前）',
    created_by BIGINT NULL COMMENT '创建教师ID',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_course_groups_course_name (course_id, name) COMMENT '同课程内组名唯一',
    KEY idx_course_groups_course (course_id, sort_order) COMMENT '按课程取组'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程固定分组';

CREATE TABLE IF NOT EXISTS course_group_members (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
    group_id BIGINT NOT NULL COMMENT '分组ID（course_groups.id）',
    course_id BIGINT NOT NULL COMMENT '课程ID（冗余，用于同课程唯一约束）',
    student_id BIGINT NOT NULL COMMENT '学生用户ID（users.id）',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入时间',
    UNIQUE KEY uk_cgm_group_student (group_id, student_id) COMMENT '组内学生唯一',
    UNIQUE KEY uk_cgm_course_student (course_id, student_id) COMMENT '同课程一个学生只进一个组',
    KEY idx_cgm_group (group_id) COMMENT '按组取成员',
    KEY idx_cgm_course (course_id) COMMENT '按课程取成员'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='课程分组学生';
