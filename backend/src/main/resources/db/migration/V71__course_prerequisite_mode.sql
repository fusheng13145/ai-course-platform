-- L0-03 图谱先修约束：课程级模式，默认仅提示不硬锁。
ALTER TABLE courses
  ADD COLUMN prerequisite_mode VARCHAR(16) NOT NULL DEFAULT 'WARN'
  COMMENT '图谱先修约束：OFF-关闭 WARN-仅提示（默认） LOCK-未掌握禁止进入学习上下文' AFTER sequential_unlock;
