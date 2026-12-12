package com.aicourse.service.component.grade;

import java.util.Locale;
import java.util.Map;

/**
 * 成绩方案维度的自动来源类型，以及「方案维度 → 来源」的匹配规则。
 *
 * <p>匹配采用<b>双轨</b>：{@code components[].source} 命中优先；{@code source} 缺失时按 {@code key} 别名回退
 * （存量方案大多只写了 key、没有 source——若只认 source，存量方案将永远无法自动汇总）。</p>
 *
 * <p>匹配规则单独成类是因为它是纯函数、与数据库和聚合口径无关：聚合器只关心"这个来源怎么算"，
 * 而"这个维度属于哪个来源"属于配置解析，两者变更原因不同。</p>
 */
public enum AutoSource {
    /** 考试：来自已判分的考试会话（exam_sessions）。 */
    EXAM("考试"),
    /** 作业：来自已批改的作业提交（submissions）。 */
    SUBMISSION("作业"),
    /** 章节测验：来自章节测验作答（chapter_quiz_attempts），同任务点取最高。 */
    QUIZ("章节测验"),
    /** 任务点：来自任务点完成进度（chapter_item_progress），按完成率计。 */
    TASK_POINT("任务点"),
    /** 签到：来自已结束签到的出勤记录（sign_in_records），请假不计分母。 */
    SIGN_IN("签到"),
    /** 分组任务：来自学生所在小组的已评分提交（group_task_submissions），按已评分任务平均。 */
    GROUP_TASK("分组任务"),
    /** 讨论参与：学生参与过的课程讨论话题数 / 课程话题总数。 */
    DISCUSSION_PARTICIPATION("讨论参与"),
    /** 讨论质量：教师对学生讨论回复的已评分平均值（0~100）。 */
    DISCUSSION_QUALITY("讨论质量"),
    /** 随堂练习：已关闭活动的作答百分比算术平均，未提交不按 0 分。 */
    CLASSROOM_QUIZ("随堂练习");

    private final String label;

    AutoSource(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /**
     * {@code components[].source} 到来源类型的映射。
     * 未列出的 source（如 {@code peer_review}）视为「无自动来源」，该维度交由教师手工录入。
     */
    private static final Map<String, AutoSource> SOURCE_ALIASES = Map.ofEntries(
            Map.entry("exam", EXAM),
            Map.entry("submission", SUBMISSION),
            Map.entry("homework", SUBMISSION),
            Map.entry("quiz", QUIZ),
            Map.entry("chapter_quiz", QUIZ),
            Map.entry("task_point", TASK_POINT),
            Map.entry("taskpoint", TASK_POINT),
            Map.entry("sign_in", SIGN_IN),
            Map.entry("signin", SIGN_IN),
            Map.entry("attendance", SIGN_IN),
            Map.entry("group_task", GROUP_TASK),
            Map.entry("grouptask", GROUP_TASK),
            Map.entry("pbl", GROUP_TASK),
            Map.entry("discussion_participation", DISCUSSION_PARTICIPATION),
            Map.entry("discussion_participate", DISCUSSION_PARTICIPATION),
            Map.entry("discussion_score", DISCUSSION_QUALITY),
            Map.entry("discussion_quality", DISCUSSION_QUALITY),
            Map.entry("classroom_quiz", CLASSROOM_QUIZ),
            Map.entry("classroom_practice", CLASSROOM_QUIZ),
            Map.entry("practice", CLASSROOM_QUIZ));

    /**
     * {@code components[].key} 到来源类型的回退别名。
     * 存量方案的 key 形态不统一（{@code exam}/{@code final}、{@code assignment}/{@code homework}、
     * {@code SIGN_IN}/{@code attendance}），这里只收语义明确的别名，避免把「日常」这类综合维度误判成单一来源。
     */
    private static final Map<String, AutoSource> KEY_ALIASES = Map.ofEntries(
            Map.entry("exam", EXAM),
            Map.entry("final", EXAM),
            Map.entry("exam_score", EXAM),
            Map.entry("assignment", SUBMISSION),
            Map.entry("homework", SUBMISSION),
            Map.entry("assignment_score", SUBMISSION),
            Map.entry("quiz", QUIZ),
            Map.entry("chapter_quiz", QUIZ),
            Map.entry("task_point", TASK_POINT),
            Map.entry("taskpoint", TASK_POINT),
            Map.entry("sign_in", SIGN_IN),
            Map.entry("signin", SIGN_IN),
            Map.entry("attendance", SIGN_IN),
            Map.entry("group_task", GROUP_TASK),
            Map.entry("grouptask", GROUP_TASK),
            Map.entry("pbl", GROUP_TASK),
            Map.entry("discussion", DISCUSSION_QUALITY),
            Map.entry("discussion_participation", DISCUSSION_PARTICIPATION),
            Map.entry("discussion_score", DISCUSSION_QUALITY),
            Map.entry("讨论", DISCUSSION_QUALITY),
            Map.entry("classroom_quiz", CLASSROOM_QUIZ),
            Map.entry("classroom_practice", CLASSROOM_QUIZ),
            Map.entry("practice", CLASSROOM_QUIZ));

    /**
     * 判定方案维度对应的自动来源：{@code source} 优先，缺失时按 {@code key} 别名回退。
     *
     * @return 来源类型；无自动来源时返回 null（该维度交教师手工录入）
     */
    public static AutoSource resolve(Map<String, Object> component) {
        if (component == null) {
            return null;
        }
        String source = text(component.get("source"));
        if (source != null) {
            AutoSource hit = SOURCE_ALIASES.get(source.toLowerCase(Locale.ROOT));
            if (hit != null) {
                return hit;
            }
        }
        String key = text(component.get("key"));
        if (key == null) {
            return null;
        }
        return KEY_ALIASES.get(key.toLowerCase(Locale.ROOT));
    }

    private static String text(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }
}
