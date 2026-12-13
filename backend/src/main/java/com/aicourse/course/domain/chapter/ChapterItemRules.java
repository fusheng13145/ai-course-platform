package com.aicourse.course.domain.chapter;

import java.util.Locale;
import java.util.Set;

/**
 * 章节任务点的领域规则（V46）：类型、默认完成阈值、题型可判定性。
 *
 * <p>纯函数、无依赖，供服务层与对账逻辑共用；阈值与题型口径只在此一处定义，
 * 避免教师端保存、学生端判完成、前端展示三处各写一份而分叉。</p>
 */
public final class ChapterItemRules {

    /** 视频默认完成阈值：有效观看达到时长的 90%（与既有视频完播口径一致）。 */
    public static final int DEFAULT_VIDEO_PERCENT = 90;
    public static final int MIN_VIDEO_PERCENT = 50;
    public static final int MAX_VIDEO_PERCENT = 100;

    /** 图文 / 文档默认完成阈值：有效停留 60 秒。 */
    public static final int DEFAULT_DWELL_SECONDS = 60;
    public static final int MAX_DWELL_SECONDS = 3600;

    /** 章节测验单次最多题数。 */
    public static final int MAX_QUIZ_QUESTIONS = 100;

    /** 章节测验支持自动判分的题型（归一后的领域编码）。 */
    public static final String QUIZ_TYPE_SINGLE = "SINGLE";
    public static final String QUIZ_TYPE_MULTIPLE = "MULTIPLE";
    public static final String QUIZ_TYPE_JUDGE = "TRUE_FALSE";
    public static final String QUIZ_TYPE_FILL = "FILL_BLANK";

    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "webm", "mov", "m4v", "ogv");

    private ChapterItemRules() {
    }

    /**
     * 完成阈值归一。
     * VIDEO → 观看百分比，限制在 [50, 100]，缺省 90；PAGE / DOCUMENT → 停留秒数，限制在 [1, 3600]，缺省 60；
     * QUIZ / ASSIGNMENT 以提交为准，恒为 null。
     */
    public static Integer normalizeRequiredValue(String itemType, Integer raw) {
        if (itemType == null) {
            return null;
        }
        switch (itemType) {
            case "VIDEO" -> {
                int value = raw != null ? raw : DEFAULT_VIDEO_PERCENT;
                return Math.max(MIN_VIDEO_PERCENT, Math.min(MAX_VIDEO_PERCENT, value));
            }
            case "PAGE", "DOCUMENT" -> {
                int value = raw != null ? raw : DEFAULT_DWELL_SECONDS;
                return Math.max(1, Math.min(MAX_DWELL_SECONDS, value));
            }
            default -> {
                return null;
            }
        }
    }

    /** 新建任务点未显式指定时是否计入任务点：视频、章节测验、作业计入；图文、文档默认不计入。 */
    public static boolean defaultTaskPoint(String itemType) {
        return "VIDEO".equals(itemType) || "QUIZ".equals(itemType) || "ASSIGNMENT".equals(itemType);
    }

    /** 章节测验与作业以提交为完成条件，必须计入任务点，不允许教师关掉。 */
    public static boolean taskPointForced(String itemType) {
        return "QUIZ".equals(itemType) || "ASSIGNMENT".equals(itemType);
    }

    /** 是否资源型任务点（载荷引用 {@code resources}）。 */
    public static boolean isResourceBased(String itemType) {
        return "VIDEO".equals(itemType) || "DOCUMENT".equals(itemType);
    }

    /** 按文件类型或扩展名判断资源是否为视频。 */
    public static boolean isVideo(String fileType, String fileName) {
        String type = fileType == null ? "" : fileType.trim().toLowerCase(Locale.ROOT);
        if (type.startsWith("video/") || type.equals("video")) {
            return true;
        }
        if (fileName == null) {
            return false;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return false;
        }
        return VIDEO_EXTENSIONS.contains(fileName.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /**
     * 题型归一为章节测验的领域编码；不支持自动判分的题型（简答 / 论文等）返回 null。
     * 兼容两套命名：{@code single / SINGLE_CHOICE}、{@code multiple / MULTIPLE_CHOICE}、
     * {@code true_false / judge}、{@code fill_blank}。
     */
    public static String quizTypeOf(String questionType) {
        if (questionType == null) {
            return null;
        }
        return switch (questionType.trim().toUpperCase(Locale.ROOT)) {
            case "SINGLE", "SINGLE_CHOICE" -> QUIZ_TYPE_SINGLE;
            case "MULTIPLE", "MULTIPLE_CHOICE" -> QUIZ_TYPE_MULTIPLE;
            case "JUDGE", "TRUE_FALSE" -> QUIZ_TYPE_JUDGE;
            case "FILL_BLANK", "FILL", "BLANK" -> QUIZ_TYPE_FILL;
            default -> null;
        };
    }
}
