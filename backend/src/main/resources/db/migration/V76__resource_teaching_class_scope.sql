-- SC-03c（2026-12-12）：资源可选绑定教学班，支持班级级可见性与 RAG 召回边界。
-- NULL = 课程全体学生可见（保持存量与既有上传行为）；非 NULL = 仅该教学班的在册学生可见。
-- 班级归属只影响学生读面与 AI 召回；教师/管理员仍按课程授权读取，不受此列收窄。
ALTER TABLE resources
    ADD COLUMN teaching_class_id BIGINT NULL
        COMMENT '教学班ID：NULL-课程全体学生可见；非NULL-仅该教学班在册学生可见'
        AFTER chapter_id,
    ADD INDEX idx_resources_teaching_class (teaching_class_id),
    ADD CONSTRAINT fk_resources_teaching_class
        FOREIGN KEY (teaching_class_id) REFERENCES teaching_classes(id) ON DELETE SET NULL;
