-- 阶段 2：话题内楼层号唯一，配合插入冲突重试消除并发重号。
-- floor 可空：历史/草稿行未分配楼层时允许多个 NULL。
ALTER TABLE discussion_posts
  ADD UNIQUE INDEX uk_discussion_posts_topic_floor (topic_id, floor);
