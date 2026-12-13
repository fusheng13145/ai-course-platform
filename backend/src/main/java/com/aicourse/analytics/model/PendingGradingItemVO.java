package com.aicourse.analytics.model;

import com.aicourse.course.api.vo.TaskVO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 待批阅汇总条目：一门课下某个任务还压着几份没批的提交。
 *
 * <p>为什么单独出参而不是复用 {@link TaskVO}：前端「待批阅汇总页」要按课程分组、
 * 每行显示「课程 · 作业 · 待批数」，三个信息里有两个不在 TaskVO 的语义里
 * （{@code pendingCount} 是提交侧统计，{@code courseName} 是课程表字段）。
 * 把这些硬塞进 TaskVO 会让「任务出参」同时承载提交统计，后续每次改任务字段都要回归批阅页。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PendingGradingItemVO {

    private Long courseId;
    private String courseName;
    private Long taskId;
    private String taskTitle;
    private String taskType;
    private LocalDateTime dueDate;
    /** 该任务下状态为 SUBMITTED / RESUBMITTED 的提交数。 */
    private Long pendingCount;
}
