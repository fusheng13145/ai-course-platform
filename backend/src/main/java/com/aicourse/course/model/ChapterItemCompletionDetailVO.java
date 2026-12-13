package com.aicourse.course.model;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务点完成明细（L1-01）：教师侧名单与汇总。
 *
 * <p>{@code studentCount} 是在读名单人数（is_active=1 且审批通过），{@code completedCount} /
 * {@code inProgressCount} 始终是全班口径；{@code rows} 按状态筛选时只少了行，不改汇总。</p>
 */
public record ChapterItemCompletionDetailVO(long studentCount,
                                           long completedCount,
                                           long inProgressCount,
                                           List<Row> rows) {

    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_NOT_STARTED = "NOT_STARTED";

    /** 名单一行：有效秒对视频取观看秒数、图文 / 文档取停留秒数，其余类型为 0。 */
    public record Row(Long studentId,
                      String studentNo,
                      String name,
                      String status,
                      int effectiveSeconds,
                      LocalDateTime lastActiveAt,
                      LocalDateTime completedAt) {
    }
}
