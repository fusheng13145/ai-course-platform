package com.aicourse.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * 演示种子与生产迁移的隔离契约（手册 §24.5 / 附录 D DR-18 路径①）。
 *
 * <p>迁移脚本按目录分两层：{@code db/migration} 只有结构迁移（建表与状态规范化），
 * {@code db/seed-demo} 是演示语料（V5 富种子、V6 示范课 4007、V7 示范课文案修正，
 * 含 162 个号段演示账号）。
 * 生产 profile 的 {@code spring.flyway.locations} 只保留前者，因此全新生产库首启
 * 不会把演示数据写进库——这是「演示数据不进生产库」这条定案的机械保证。
 *
 * <p>本用例刻意不连数据库：它钉的是类路径布局与配置值。任一被改动都会在运行期
 * 造成「生产库混入演示数据」或「开发环境丢演示语料」，因此必须在构建期就红。
 *
 * <p>读的是类路径资源（{@code target/classes} 下 Maven 过滤后的副本），与 Flyway 运行期
 * 看到的视图一致。若因增量构建残留旧目录而失败，用 {@code mvn clean} 重跑。
 */
@DisplayName("演示种子迁移隔离（DR-18①）")
class DemoSeedMigrationIsolationTest {

    /**
     * 结构迁移白名单（逐字比对）。
     *
     * <p>⚠️ <b>2026-10-13 判据修正（如实记录）</b>：原先用「版本号 ≤ 4」当代理判据推断
     * 「版本 > 4 即演示种子被放回结构目录」。本批次新增 {@code V8__ai_call_logging.sql}
     * （跨课程 AI 统计的数据面，纯结构迁移、不含任何演示数据）后该代理判据不再成立——
     * 结构迁移的版本号本来就可以继续增长，号段本身从来不是"是不是种子"的证据。
     * 故改为<b>显式白名单</b>：新增结构迁移必须在此登记（改动即红，正是本用例的意图），
     * 同时保留针对演示种子文件名的阴性对照。</p>
     */
    private static final Set<String> STRUCTURAL_MIGRATIONS = Set.of(
            "V1__init_schema.sql",
            "V2__align_column_comments.sql",
            "V3__normalize_course_status.sql",
            "V4__normalize_task_and_exam_paper_status.sql",
            // V8（2026-10-13）：ai_call_logs + ai_chat_sessions.course_id —— 结构迁移，非演示数据
            "V8__ai_call_logging.sql",
            // V9（2026-10-13）：semesters 学期注册表 —— 结构迁移，非演示数据
            "V9__semester_registry.sql",
            // V10（2026-10-13）：ai_generation_restrictions 教师出题限制名单 —— 结构迁移，非演示数据
            "V10__ai_generation_restrictions.sql",
            // V11（2026-10-13）：内容审核（讨论回复/资源审核状态 + users 封禁留痕）—— 结构迁移，非演示数据
            "V11__content_moderation.sql",
            // V12（2026-11-05）：组织四表 + users 组织列/admin_scope + role_permissions.scope —— 结构迁移，非演示数据
            "V12__org_foundation.sql",
            // V13（2026-11-06）：courses.college_id + course_approval_records —— 结构迁移，非演示数据
            "V13__course_approval.sql",
            // V14（2026-11-06）：教学班两表 + course_enrollments 加列与组织回填 —— 结构迁移，非演示数据
            "V14__course_teaching_class.sql",
            // V15（2026-11-06）：tasks/exam_papers 可见范围 + 两张目标教学班表 —— 结构迁移，非演示数据
            "V15__activity_targets.sql",
            // V16（2026-11-07，WP7+WP8）：四类活动快照列与回填 + announcements 公告表 —— 结构迁移，非演示数据
            "V16__announcement_and_snapshot.sql",
            // V17（2026-11-07，WP10）：courses.semester_id 回填与学期内唯一、成员收紧 —— 结构迁移，非演示数据
            "V17__org_cutover.sql",
            // V18（2026-11-07 全量实现批四）：演示种子清除（纯 DML 回填清理）—— 结构迁移，非演示数据
            "V18__purge_demo_seed.sql",
            // V19（2026-11-13）：压测残留数据清理（纯 DELETE，无建表不产演示数据）—— 结构迁移
            "V19__purge_stress_test_data.sql",
            // V20（2026-11-14）：exam_sessions 人工阅卷评语列（纯加列）—— 结构迁移，非演示数据
            "V20__exam_session_question_comments.sql",
            // V21（2026-11-14）：file_type 列扩容 100（对齐上传 MIME 白名单）—— 结构迁移
            "V21__resources_file_type_len.sql",
            // V23（2026-11-17，P0-A1）：courses.question_practice_enabled 课程级学生刷题开关（纯加列）—— 结构迁移
            "V23__course_question_practice.sql",
            // V24（2026-11-17，P0-B）：submissions 任务-学生-尝试唯一键 —— 结构迁移
            "V24__submission_attempt_unique.sql",
            // V25（2026-11-17，P0-B）：exam_sessions 学生-试卷-尝试唯一键 —— 结构迁移
            "V25__exam_session_attempt_unique.sql",
            // V26（2026-11-17，P0-B）：resources.visible_to_all 默认收紧为 0 —— 结构迁移
            "V26__resource_visibility_default_private.sql",
            // V27（2026-11-17，P0-B）：questions 新题课程归属 CHECK + 历史未归属标记 —— 结构迁移
            "V27__question_course_required.sql",
            // V28（2026-11-17）：课程库 course_definitions + courses 开课任务字段 —— 结构迁移
            "V28__course_lifecycle.sql",
            // V29（2026-11-18）：退役 classrooms / users.class_id —— 结构迁移
            "V29__retire_legacy_classrooms.sql",
            // V30（2026-11-18）：users.gender 性别列（个人中心）—— 结构迁移
            "V30__user_gender.sql",
            // V31（2026-11-20，R2）：users.deleted 逻辑删除列 —— 结构迁移
            "V31__user_soft_delete.sql",
            // V32（2026-11-20，R2）：存量 session_token 统一 SHA-256 —— 纯 DML 回填，无演示数据
            "V32__session_token_hash_backfill.sql",
            // V33（2026-11-22）：考试/作业提交次数默认值与存量统一为 0（不限次）—— 结构迁移
            "V33__unlimited_attempts.sql",
            // V34（2026-11-22）：知识点/关系类型存量归一为领域编码 —— 结构迁移
            "V34__normalize_knowledge_taxonomy.sql",
            // V35（2026-11-24）：谓语全量归一 + 错位边隔离 + 原始谓语留痕 —— 结构迁移
            "V35__normalize_predicate_and_quarantine.sql",
            // V36（2026-11-28）：通知 dedupe_key + 用户唯一索引 —— 结构迁移
            "V36__notification_dedupe_key.sql",
            // V37（2026-11-28）：话题楼层唯一索引 —— 结构迁移
            "V37__discussion_floor_unique.sql",
            // V38（2026-11-28）：讨论举报表 —— 结构迁移
            "V38__discussion_reports.sql",
            // V39（2026-11-28）：公告生命周期字段 —— 结构迁移
            "V39__announcement_lifecycle.sql",
            // V40（2026-11-28）：公告附件与独立已读表 —— 结构迁移
            "V40__announcement_attachment_read.sql",
            // V41（2026-11-28）：通知分类免打扰偏好 —— 结构迁移
            "V41__notification_preference.sql",
            // V42（2026-11-29）：通知事件 outbox —— 结构迁移
            "V42__notification_event_outbox.sql",
            // V43（2026-11-29）：通知未读游标与归档 —— 结构迁移
            "V43__notification_retention_unread.sql",
            // V44（2026-11-30）：4178 计算机网络统一为教材 9 章主纲 —— 纯 DML，无演示数据
            "V44__unify_computer_network_textbook_chapters.sql",
            // V45（2026-12-01，L3）：submissions(task_id, status) 复合索引 —— 结构迁移（原 V36 与通知迁移撞号，整合时后移）
            "V45__submission_task_status_index.sql",
            // V46（2026-12-05）：章节任务点学习流 —— 4 张新表 + notes / discussion_topics 加性列，结构迁移
            "V46__chapter_task_points.sql",
            // V47（2026-12-05）：完成态统一到 chapter_item_progress —— 纯历史完成态回填（无演示数据）
            "V47__unify_completion_state.sql",
            // V48（2026-12-05）：4178 ARP 单知识点闭环数据契约 —— 纯 DML，无演示账号/课程
            "V48__arp_study_loop_foundation.sql",
            // V49（2026-12-06）：tasks.allow_late 逾期提交开关 —— 结构迁移
            "V49__assignment_allow_late.sql",
            // V50（2026-12-06）：chapter_items.time_limit 章节测验限时 —— 结构迁移
            "V50__chapter_quiz_time_limit.sql",
            // V51（2026-12-06）：discussion_posts 教师评分三列 —— 结构迁移
            "V51__discussion_post_score.sql",
            // V52（2026-12-06）：resource_access_logs 资料访问留痕表 —— 结构迁移
            "V52__resource_access_log.sql",
            // V53（2026-12-06）：grade_item_changes 成绩手动调整留痕表 —— 结构迁移
            "V53__grade_item_change_log.sql",
            // V54（2026-12-06）：classroom_rush_activities 课堂抢答表 —— 结构迁移
            "V54__classroom_rush_activity.sql",
            // V55（2026-12-06）：teaching_classes 邀请码三列 + teaching_class_invite_logs 留痕表 —— 结构迁移
            "V55__teaching_class_invite_code.sql",
            // V56（2026-12-06）：tasks.question_ids 作业题目化 —— 结构迁移
            "V56__assignment_question_items.sql",
            // V57（2026-12-07）：tasks 分数/答案公布时间 —— 结构迁移
            "V57__task_visibility_window.sql",
            // V58（2026-12-07）：tasks 及格分 —— 结构迁移
            "V58__task_pass_score.sql",
            // V59（2026-12-07）：sign_ins 定位围栏 —— 结构迁移
            "V59__sign_in_location_fence.sql",
            // V60（2026-12-07）：course_groups / course_group_members —— 结构迁移
            "V60__course_groups.sql",
            // V61（2026-12-07）：group_tasks / group_task_submissions —— 结构迁移
            "V61__group_tasks.sql",
            // V62（2026-12-07）：knowledge_point_resources —— 结构迁移
            "V62__knowledge_point_resources.sql",
            // V63（2026-12-07）：question_knowledge_points —— 结构迁移 + 精确名称回填
            "V63__question_knowledge_points.sql",
            // V64（2026-12-09）：courses/course_chapters 顺序解锁列 —— 结构迁移
            "V64__sequential_chapter_unlock.sql",
            // V65（2026-12-09）：task_rubric_criteria —— 结构迁移
            "V65__task_rubric_criteria.sql",
            // V66（2026-12-09）：ai_assistants —— 助手配置（新表 + 默认助手种子）
            "V66__ai_assistants.sql",
            // V67（2026-12-11）：question_versions —— 题目版本快照（新表，L1-07）
            "V67__question_versions.sql",
            // V68（2026-12-11）：announcements.related_type/related_id —— 公告关联业务（L1-09）
            "V68__announcement_related_business.sql",
            // V69（2026-12-11）：intervention_records —— 学情干预闭环（新表，L1-11）
            "V69__intervention_records.sql",
            // V70（2026-12-12）：classroom_quiz_activities/answers —— 随堂练习（新表，L1-05）
            "V70__classroom_quiz.sql",
            // V71（2026-12-12）：courses.prerequisite_mode —— 图谱先修约束（加列，L0-03）
            "V71__course_prerequisite_mode.sql",
            // V72（2026-12-12）：peer_review_configs/assignments/flags —— 作业自评/互评（新表，L0-05）
            "V72__peer_review.sql",
            // V73（2026-12-12）：ai_call_logs/ai_chat_messages.trace_id + sources_json —— AI 追溯链（加列）
            "V73__ai_trace_id.sql",
            "V74__course_corpus_version.sql",
            // V75（2026-12-12）：resources.lifecycle_status —— 语料生命周期独立状态（加列）
            "V75__resource_lifecycle_status.sql",
            // V76（2026-12-12）：resources.teaching_class_id —— 班级级可见范围（加列）
            "V76__resource_teaching_class_scope.sql",
            // V77（2026-12-12）：班级级资源外键改 RESTRICT（约束变更）
            "V77__resource_teaching_class_restrict.sql",
            // V78（2026-12-14）：ai_model_prices —— 成本看板单价配置（新表，SC-07）
            "V78__ai_model_prices.sql",
            // V79（2026-12-14）：AI 总开关与提问内容策略配置项（仅插入 system_configs 行，SC-08）
            "V79__ai_invocation_guard_configs.sql",
            // V80（2026-12-17）：course_collaborators / course_handover_records —— 课程交接与协作（新表，SC-09）
            "V80__course_collaboration_handover.sql",
            // V81（2026-12-17）：questions 审核流与跨课程迁移（加列，D-03）
            "V81__question_review_and_migration.sql",
            // V82（2026-12-17）：开放 API 密钥/Webhook/租户扩展点（新表，D-06）
            "V82__open_api_and_tenant.sql",
            // V83（2026-12-17）：5A/5B 预留列与新表（结构迁移）
            "V83__backlog_closure.sql",
            // V84（2026-12-18）：未读计数历史漂移对账（数据修复迁移）
            "V84__notification_unread_reconcile.sql",
            // V85（2026-12-18）：图谱候选隔离区/审核批次/发布版本（新表，X-01）
            "V85__knowledge_graph_candidates_and_versions.sql",
            "V86__ai_call_log_fallback_attribution.sql",
            "V87__ai_call_log_retrieval_evidence.sql",
            "V88__ai_call_log_prompt_version.sql",
            "V89__ai_scene_thresholds.sql",
            "V90__ai_hint_logs.sql",
            "V91__learning_recommendation_events.sql");

    /** 演示种子脚本：这些文件名只允许出现在 {@code db/seed-demo}。 */
    private static final Set<String> SEED_FILENAMES = Set.of(
            "V5__rich_seed_data.sql",
            "V6__computer_network_showcase.sql",
            "V7__fix_showcase_seed_self_description.sql",
            "V12_1__demo_college_admins.sql",
            // V22（2026-11-16）：课程 1 的 Python 知识图谱演示种子；仅 seed-demo 加载
            "V22__seed_course1_knowledge_graph.sql");

    private final PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();

    @Test
    @DisplayName("db/migration 只含结构迁移：白名单逐字相符，且演示种子一个都不许出现")
    void structuralLocationHoldsNoDemoSeed() throws IOException {
        Set<String> files = filenames("classpath:db/migration/*.sql");
        assertThat(files).contains("V1__init_schema.sql");
        assertThat(files).containsExactlyInAnyOrderElementsOf(STRUCTURAL_MIGRATIONS);
        // 阴性对照：演示种子脚本出现在结构目录即判失败（这才是 DR-18 真正要守的那条线）
        assertThat(files).doesNotContainAnyElementsOf(SEED_FILENAMES);
    }

    @Test
    @DisplayName("演示种子脚本落在 db/seed-demo，文件名逐字保持 V5/V6/V7/V12.1")
    void demoSeedLocationHoldsExactlyTheSeedScripts() throws IOException {
        assertThat(filenames("classpath:db/seed-demo/*.sql"))
                .containsExactlyInAnyOrder(
                        "V5__rich_seed_data.sql",
                        "V6__computer_network_showcase.sql",
                        // V7：DR-19 的文案前向修正。V6 已应用、校验和不可改，
                        // 故库内示范课简介的规模数字只能由新迁移改写。
                        "V7__fix_showcase_seed_self_description.sql",
                        // V12.1（WP2）：院系管理员演示种子，晚于 V12、不占 V13–V16 预留号。
                        "V12_1__demo_college_admins.sql",
                        // V22（2026-11-16）：课程 1 知识图谱演示种子；E2E 需要真实节点/边。
                        "V22__seed_course1_knowledge_graph.sql");
    }

    @Test
    @DisplayName("开发默认双 location：结构迁移 + 演示种子")
    void baseConfigStillLoadsDemoSeedForDev() {
        assertThat(locations("application.yaml"))
                .containsExactly("classpath:db/migration", "classpath:db/seed-demo");
    }

    @Test
    @DisplayName("prod 单 location：演示种子不进生产库")
    void prodConfigExcludesDemoSeedLocation() {
        assertThat(locations("application-prod.yml"))
                .containsExactly("classpath:db/migration");
    }

    @Test
    @DisplayName("prod 同时关闭演示账号开关：兜住 V1 内置的 8 个种子账号")
    void prodConfigHardensV1BuiltinAccounts() {
        // V1 已 baseline、脚本校验和不可改，其内置演示账号只能靠运行期加固收口。
        assertThat(load("application-prod.yml").getProperty("app.demo-accounts.enabled"))
                .isEqualTo("false");
    }

    private static List<String> locations(String yamlFile) {
        String raw = load(yamlFile).getProperty("spring.flyway.locations");
        assertThat(raw).as("%s 必须显式声明 spring.flyway.locations", yamlFile).isNotBlank();
        return List.of(raw.split("\\s*,\\s*"));
    }

    private static Properties load(String yamlFile) {
        YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ClassPathResource(yamlFile));
        factory.afterPropertiesSet();
        Properties properties = factory.getObject();
        assertThat(properties).as("%s 解析失败", yamlFile).isNotNull();
        return properties;
    }

    private Set<String> filenames(String pattern) throws IOException {
        Set<String> names = new LinkedHashSet<>();
        for (Resource resource : resolver.getResources(pattern)) {
            names.add(resource.getFilename());
        }
        return names;
    }
}


