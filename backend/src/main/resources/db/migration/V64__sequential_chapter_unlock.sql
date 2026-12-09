-- 先修章节：课程级顺序解锁 + 章节级免解锁（L0-03）。
-- 默认全关，存量课程行为不变；教师开启后，同一父章节下的后续章节需前一章节任务点全部完成才可进入。
ALTER TABLE courses
    ADD COLUMN sequential_unlock TINYINT(1) NOT NULL DEFAULT 0
        COMMENT '是否按章节顺序解锁（0-否，1-是）';

ALTER TABLE course_chapters
    ADD COLUMN unlock_exempt TINYINT(1) NOT NULL DEFAULT 0
        COMMENT '顺序解锁下本章是否免锁（0-否，1-是）';
