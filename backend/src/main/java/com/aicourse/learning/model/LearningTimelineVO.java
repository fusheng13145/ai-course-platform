package com.aicourse.learning.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 学习轨迹时间线（L1-10）。
 *
 * <p>按「学生 + 课程 + 自然日」归并既有事实源：任务点完成、资源浏览/下载、
 * 视频观看、作业提交、章节测验提交、考试开始/交卷。查询时归并，不新建事件表，
 * 因此同一事实不会被双写，也不会因补写失败丢事件。</p>
 */
public record LearningTimelineVO(
        Long courseId,
        LocalDate date,
        int total,
        Map<String, Integer> counts,
        List<Event> events) {

    private static final Map<String, String> TYPE_LABEL = Map.of(
            "RESOURCE_VIEW", "资料浏览",
            "RESOURCE_DOWNLOAD", "资料下载",
            "VIDEO_WATCH", "视频观看",
            "TASK_SUBMIT", "作业提交",
            "QUIZ_SUBMIT", "测验提交",
            "EXAM_START", "考试开始",
            "EXAM_SUBMIT", "考试交卷",
            "ITEM_COMPLETE", "任务点完成");

    /** 事件类型中文名（唯一来源，JSON 与 CSV 共用）。 */
    public static String typeLabel(String type) {
        return TYPE_LABEL.getOrDefault(type, type);
    }

    /** 单条轨迹事件；occurredAt 为事实发生时间（ISO-8601）。 */
    public record Event(
            String eventType,
            String title,
            String detail,
            String targetType,
            Long targetId,
            String targetPath,
            Integer durationSeconds,
            LocalDateTime occurredAt) {
    }
}
