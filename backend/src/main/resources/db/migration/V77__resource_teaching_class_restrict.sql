-- SC-03c（2026-12-12）：班级级资源外键改为 RESTRICT，避免删除教学班时把班级资源自动放大为“全班可见”。
-- 先删旧约束，再以同名重加；不改列与索引。
ALTER TABLE resources
    DROP FOREIGN KEY fk_resources_teaching_class;

ALTER TABLE resources
    ADD CONSTRAINT fk_resources_teaching_class
        FOREIGN KEY (teaching_class_id) REFERENCES teaching_classes(id) ON DELETE RESTRICT;
