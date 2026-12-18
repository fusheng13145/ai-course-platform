-- ====================================================================
-- 契约测试库重建前置清理：丢弃 V1 DROP 清单未覆盖（V1 之后新增）的表
-- ====================================================================
-- 背景（2026-10-16 实测，真缺陷）：契约测试库由 spring.sql.init 按序重建——
-- V1 负责 DROP（48 张）+ CREATE 基线 + 种子，+ 结构迁移在此之上演进。
-- 但 V1 的 DROP 清单冻结在其编写时点，不含 V8/V9/V10 新建的表；于是测试库的
-- **第二次**重建会在 V8 的 `CREATE TABLE ai_call_logs`（无 IF NOT EXISTS）处
-- 报 `Table 'ai_call_logs' already exists`，4 个 @SpringBootTest 集成类
-- （ApiContractTest / AuthFlowIntegrationTest / ApplicationIT / Phase1Phase3IntegrationTest）
-- 全部在上下文加载阶段失败（本机复现；git stash 基线对照同样失败，属预存问题而非改动引入）。
--
-- 不能改 V1 本体：V1 是 Flyway 版本化迁移，改内容会使**开发库**的
-- flyway_schema_history 校验和不匹配（validateOnMigrate 直接拒启）。
-- 故新增本测试专属清理脚本，在 V1 之前执行（只做幂等 DROP，不创建任何对象）。
--
-- 纪律：+ 新增结构迁移若再建表，必须同步本清单——由
-- ContractTestSchemaBootstrapTest#postV1TablesAreDroppableBeforeRecreate 机械守住（漏加即红）。
-- ====================================================================

SET FOREIGN_KEY_CHECKS = 0;

-- V8__ai_call_logging.sql
DROP TABLE IF EXISTS ai_call_logs;
-- V9__semester_registry.sql
DROP TABLE IF EXISTS semesters;
-- V10__ai_generation_restrictions.sql
DROP TABLE IF EXISTS ai_generation_restrictions;
-- V12__org_foundation.sql（先子后父，FOREIGN_KEY_CHECKS 已在下方统一关闭）
DROP TABLE IF EXISTS admin_classes;
DROP TABLE IF EXISTS majors;
DROP TABLE IF EXISTS colleges;
DROP TABLE IF EXISTS schools;
-- V13__course_approval.sql
DROP TABLE IF EXISTS course_approval_records;
-- V14__course_teaching_class.sql（先子后父）
DROP TABLE IF EXISTS teaching_class_admin_classes;
DROP TABLE IF EXISTS teaching_classes;
-- V15__activity_targets.sql（先子后父）
DROP TABLE IF EXISTS exam_teaching_classes;
DROP TABLE IF EXISTS task_teaching_classes;

-- V16__announcement_and_snapshot.sql（WP8）
DROP TABLE IF EXISTS announcements;
-- V28__course_lifecycle.sql
DROP TABLE IF EXISTS course_definitions;

-- V38__discussion_reports.sql（先子后父）
DROP TABLE IF EXISTS discussion_reports;

-- V40__announcement_attachment_read.sql（先子后父）
DROP TABLE IF EXISTS announcement_reads;
DROP TABLE IF EXISTS announcement_attachments;

-- V41__notification_preference.sql
DROP TABLE IF EXISTS notification_preferences;

-- V42__notification_event_outbox.sql
DROP TABLE IF EXISTS notification_event_outbox;

-- V43__notification_retention_unread.sql（先子后父）
DROP TABLE IF EXISTS notifications_archive;
DROP TABLE IF EXISTS notification_unread_state;

-- V46__chapter_task_points.sql（先子后父）
DROP TABLE IF EXISTS chapter_annotations;
DROP TABLE IF EXISTS chapter_quiz_attempts;
DROP TABLE IF EXISTS chapter_item_progress;
DROP TABLE IF EXISTS chapter_items;

-- V47__unify_completion_state.sql：只做历史完成态回填（INSERT ... ON DUPLICATE KEY UPDATE），
-- 不建任何新表 → 本清单无需新增 DROP 条目（旧表 task_completions / learning_records 由 V1 建、由 V1 清理）。

-- V52__resource_access_log.sql
DROP TABLE IF EXISTS resource_access_logs;

-- V53__grade_item_change_log.sql
DROP TABLE IF EXISTS grade_item_changes;

-- V54__classroom_rush_activity.sql
DROP TABLE IF EXISTS classroom_rush_activities;

-- V55__teaching_class_invite_code.sql（先子后父；teaching_classes 已在上方清理）
DROP TABLE IF EXISTS teaching_class_invite_logs;

-- V60__course_groups.sql（先子后父）
DROP TABLE IF EXISTS course_group_members;
DROP TABLE IF EXISTS course_groups;

-- V61__group_tasks.sql（先子后父）
DROP TABLE IF EXISTS group_task_submissions;
DROP TABLE IF EXISTS group_tasks;

-- V62__knowledge_point_resources.sql（先子后父；resources / knowledge_points 由 V1 清理）
DROP TABLE IF EXISTS knowledge_point_resources;

-- V63__question_knowledge_points.sql（先子后父；questions / knowledge_points 由 V1 清理）
DROP TABLE IF EXISTS question_knowledge_points;

-- V65__task_rubric_criteria.sql（tasks 由 V1 清理）
DROP TABLE IF EXISTS task_rubric_criteria;

-- V66__ai_assistants.sql
DROP TABLE IF EXISTS ai_assistants;

-- V67__question_versions.sql（questions 由 V1 清理）
DROP TABLE IF EXISTS question_versions;

-- V69__intervention_records.sql（学情干预闭环，L1-11）
DROP TABLE IF EXISTS intervention_records;

-- V70__classroom_quiz.sql（随堂练习，L1-05；先子后父）
DROP TABLE IF EXISTS classroom_quiz_answers;
DROP TABLE IF EXISTS classroom_quiz_activities;

-- V72__peer_review.sql（作业自评/互评，L0-05；先子后父）
DROP TABLE IF EXISTS peer_review_flags;
DROP TABLE IF EXISTS peer_review_assignments;
DROP TABLE IF EXISTS peer_review_configs;

-- V74__course_corpus_version.sql（SC-04b 语料版本）
DROP TABLE IF EXISTS course_corpus_versions;

-- V78__ai_model_prices.sql（SC-07 成本看板单价配置）
DROP TABLE IF EXISTS ai_model_prices;

-- V80__course_collaboration_handover.sql（SC-09 课程协作者与负责人移交流水；先子后父）
DROP TABLE IF EXISTS course_handover_records;
DROP TABLE IF EXISTS course_collaborators;

-- V82__open_api_and_tenant.sql（D-06 开放 API / Webhook；先子后父）
DROP TABLE IF EXISTS open_api_webhook_deliveries;
DROP TABLE IF EXISTS open_api_webhooks;
DROP TABLE IF EXISTS open_api_keys;
DROP TABLE IF EXISTS tenants;

-- V89__ai_scene_thresholds.sql（AI 场景质量/成本阈值）
DROP TABLE IF EXISTS ai_scene_thresholds;

-- V90__ai_hint_logs.sql（AI 分层提示使用日志）
DROP TABLE IF EXISTS ai_hint_logs;
-- V91__learning_recommendation_events.sql（X-04 推荐动作事件）
DROP TABLE IF EXISTS learning_recommendation_events;

-- V85__knowledge_graph_candidates_and_versions.sql（先子后父；隔离/版本表）
DROP TABLE IF EXISTS knowledge_graph_candidates;
DROP TABLE IF EXISTS knowledge_graph_candidate_batches;
DROP TABLE IF EXISTS knowledge_graph_versions;

-- V83__backlog_closure.sql（5A/5B 遗留能力表）
DROP TABLE IF EXISTS lti_score_returns;
DROP TABLE IF EXISTS integration_sync_jobs;
DROP TABLE IF EXISTS scorm_records;
DROP TABLE IF EXISTS push_subscriptions;
DROP TABLE IF EXISTS course_join_applications;
DROP TABLE IF EXISTS course_risk_thresholds;
DROP TABLE IF EXISTS course_operation_reports;
DROP TABLE IF EXISTS random_student_picks;
DROP TABLE IF EXISTS classroom_rush_participants;
DROP TABLE IF EXISTS discussion_rules;
DROP TABLE IF EXISTS resource_recommendation_clicks;
DROP TABLE IF EXISTS student_mastery;
DROP TABLE IF EXISTS question_variants;
DROP TABLE IF EXISTS question_grading_suggestions;
DROP TABLE IF EXISTS chapter_unlock_exemptions;
DROP TABLE IF EXISTS chapter_quiz_sessions;
DROP TABLE IF EXISTS exam_attendance;
DROP TABLE IF EXISTS grade_appeals;
DROP TABLE IF EXISTS grade_final_snapshots;

SET FOREIGN_KEY_CHECKS = 1;



