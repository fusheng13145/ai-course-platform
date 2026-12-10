-- 清理非《计算机网络》(4178) 的课程数据、重复课程与 E2E/压测课程。
-- 执行前备份：data/backups/db-pre-data-cleanup-20261210.sql
SET FOREIGN_KEY_CHECKS = 0;
START TRANSACTION;

-- 先删依赖行，避免关闭外键后留下孤儿记录。
DELETE FROM submissions
WHERE task_id IN (SELECT id FROM tasks WHERE course_id <> 4178)
   OR teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178);

DELETE FROM task_completions
WHERE course_id <> 4178
   OR task_id IN (SELECT id FROM tasks WHERE course_id <> 4178);

DELETE FROM task_teaching_classes
WHERE task_id IN (SELECT id FROM tasks WHERE course_id <> 4178)
   OR teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178);

DELETE FROM task_rubric_criteria
WHERE task_id IN (SELECT id FROM tasks WHERE course_id <> 4178);

DELETE FROM exam_questions
WHERE exam_paper_id IN (SELECT id FROM exam_papers WHERE course_id <> 4178);

DELETE FROM proctor_events
WHERE proctor_session_id IN (
  SELECT ps.id FROM proctor_sessions ps
  JOIN exam_sessions es ON es.id = ps.exam_session_id
  JOIN exam_papers ep ON ep.id = es.exam_paper_id
  WHERE ep.course_id <> 4178
     OR es.teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178)
);

DELETE FROM proctor_sessions
WHERE exam_session_id IN (
  SELECT es.id FROM exam_sessions es
  JOIN exam_papers ep ON ep.id = es.exam_paper_id
  WHERE ep.course_id <> 4178
     OR es.teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178)
);

DELETE FROM exam_sessions
WHERE exam_paper_id IN (SELECT id FROM exam_papers WHERE course_id <> 4178)
   OR teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178);

DELETE FROM exam_teaching_classes
WHERE exam_paper_id IN (SELECT id FROM exam_papers WHERE course_id <> 4178)
   OR teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178);

DELETE FROM plagiarism_matches
WHERE plagiarism_check_id IN (
  SELECT pc.id FROM plagiarism_checks pc
  WHERE pc.task_id IN (SELECT id FROM tasks WHERE course_id <> 4178)
     OR pc.submission_id IN (
       SELECT s.id FROM submissions s JOIN tasks t ON t.id = s.task_id WHERE t.course_id <> 4178
     )
);

DELETE FROM plagiarism_checks
WHERE task_id IN (SELECT id FROM tasks WHERE course_id <> 4178)
   OR submission_id IN (
     SELECT s.id FROM submissions s JOIN tasks t ON t.id = s.task_id WHERE t.course_id <> 4178
   );

DELETE FROM group_task_submissions
WHERE course_id <> 4178
   OR group_id IN (SELECT id FROM course_groups WHERE course_id <> 4178)
   OR task_id IN (SELECT id FROM group_tasks WHERE course_id <> 4178);

DELETE FROM group_tasks WHERE course_id <> 4178;

DELETE FROM course_group_members
WHERE course_id <> 4178
   OR group_id IN (SELECT id FROM course_groups WHERE course_id <> 4178);

DELETE FROM course_groups WHERE course_id <> 4178;

DELETE FROM teaching_class_admin_classes
WHERE teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178);

DELETE FROM teaching_class_invite_logs
WHERE teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178);

DELETE FROM grade_items
WHERE policy_id IN (SELECT id FROM grade_policies WHERE course_id <> 4178)
   OR teaching_class_id IN (SELECT id FROM teaching_classes WHERE course_id <> 4178);

DELETE FROM chapter_knowledge_points
WHERE chapter_id IN (SELECT id FROM course_chapters WHERE course_id <> 4178)
   OR knowledge_point_id IN (SELECT id FROM knowledge_points WHERE course_id <> 4178);

DELETE FROM question_knowledge_points
WHERE question_id IN (SELECT id FROM questions WHERE course_id <> 4178)
   OR knowledge_point_id IN (SELECT id FROM knowledge_points WHERE course_id <> 4178);

DELETE FROM learning_path_nodes
WHERE learning_path_id IN (SELECT id FROM learning_paths WHERE course_id <> 4178)
   OR chapter_id IN (SELECT id FROM course_chapters WHERE course_id <> 4178)
   OR knowledge_point_id IN (SELECT id FROM knowledge_points WHERE course_id <> 4178)
   OR task_id IN (SELECT id FROM tasks WHERE course_id <> 4178);

DELETE FROM knowledge_point_resources
WHERE resource_id IN (SELECT id FROM resources WHERE course_id <> 4178)
   OR knowledge_point_id IN (SELECT id FROM knowledge_points WHERE course_id <> 4178);

DELETE FROM knowledge_point_relations
WHERE source_id IN (SELECT id FROM knowledge_points WHERE course_id <> 4178)
   OR target_id IN (SELECT id FROM knowledge_points WHERE course_id <> 4178);

DELETE FROM resource_versions
WHERE resource_id IN (SELECT id FROM resources WHERE course_id <> 4178);

DELETE FROM video_learning_records
WHERE course_id <> 4178
   OR resource_id IN (SELECT id FROM resources WHERE course_id <> 4178);

DELETE FROM video_watch_sessions
WHERE resource_id IN (SELECT id FROM resources WHERE course_id <> 4178);

DELETE FROM resource_access_logs
WHERE course_id <> 4178
   OR resource_id IN (SELECT id FROM resources WHERE course_id <> 4178);

DELETE FROM learning_records
WHERE course_id <> 4178
   OR resource_id IN (SELECT id FROM resources WHERE course_id <> 4178)
   OR chapter_id IN (SELECT id FROM course_chapters WHERE course_id <> 4178);

DELETE FROM discussion_post_likes
WHERE post_id IN (
  SELECT dp.id FROM discussion_posts dp
  JOIN discussion_topics dt ON dt.id = dp.topic_id
  WHERE dt.course_id <> 4178
);

DELETE FROM discussion_reports
WHERE post_id IN (
  SELECT dp.id FROM discussion_posts dp
  JOIN discussion_topics dt ON dt.id = dp.topic_id
  WHERE dt.course_id <> 4178
);

DELETE FROM discussion_posts
WHERE topic_id IN (SELECT id FROM discussion_topics WHERE course_id <> 4178);

DELETE FROM discussion_topics WHERE course_id <> 4178;

DELETE FROM announcement_attachments
WHERE announcement_id IN (SELECT id FROM announcements WHERE course_id <> 4178);

DELETE FROM announcement_reads
WHERE announcement_id IN (SELECT id FROM announcements WHERE course_id <> 4178);

DELETE FROM announcements WHERE course_id <> 4178;

DELETE FROM sign_in_records
WHERE sign_in_id IN (SELECT id FROM sign_ins WHERE course_id <> 4178);

DELETE FROM vote_records
WHERE vote_id IN (SELECT id FROM votes WHERE course_id <> 4178);

DELETE FROM chapter_annotations
WHERE course_id <> 4178
   OR chapter_id IN (SELECT id FROM course_chapters WHERE course_id <> 4178);

DELETE FROM chapter_quiz_attempts
WHERE course_id <> 4178
   OR chapter_id IN (SELECT id FROM course_chapters WHERE course_id <> 4178);

DELETE FROM chapter_item_progress
WHERE course_id <> 4178
   OR chapter_id IN (SELECT id FROM course_chapters WHERE course_id <> 4178);

DELETE FROM chapter_items
WHERE course_id <> 4178
   OR chapter_id IN (SELECT id FROM course_chapters WHERE course_id <> 4178);

DELETE FROM notes WHERE course_id <> 4178;
DELETE FROM reminders WHERE course_id <> 4178;

DELETE FROM wrong_questions
WHERE course_id <> 4178
   OR question_id IN (SELECT id FROM questions WHERE course_id <> 4178);

DELETE FROM ai_chat_messages
WHERE session_id IN (SELECT session_id FROM ai_chat_sessions WHERE course_id <> 4178);

DELETE FROM ai_chat_sessions WHERE course_id <> 4178;
DELETE FROM ai_call_logs WHERE course_id <> 4178;
DELETE FROM classroom_rush_activities WHERE course_id <> 4178;
DELETE FROM learning_paths WHERE course_id <> 4178;
DELETE FROM course_enrollments WHERE course_id <> 4178;

-- 剩余所有 course_id 表统一收口。
DELETE FROM ai_call_logs WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM ai_chat_sessions WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM announcements WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM chapter_annotations WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM chapter_item_progress WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM chapter_items WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM chapter_quiz_attempts WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM classroom_rush_activities WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM course_approval_records WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM course_chapters WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM course_enrollments WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM course_group_members WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM course_groups WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM discussion_topics WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM exam_papers WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM grade_item_changes WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM grade_policies WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM group_task_submissions WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM group_tasks WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM knowledge_points WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM learning_paths WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM learning_records WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM notes WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM questions WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM reminders WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM resource_access_logs WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM resources WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM sign_ins WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM task_completions WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM tasks WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM teaching_classes WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM video_learning_records WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM votes WHERE course_id IS NOT NULL AND course_id <> 4178;
DELETE FROM wrong_questions WHERE course_id IS NOT NULL AND course_id <> 4178;

DELETE FROM courses WHERE id <> 4178;
DELETE FROM course_definitions WHERE id <> 7;

COMMIT;
SET FOREIGN_KEY_CHECKS = 1;
