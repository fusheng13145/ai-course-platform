package com.aicourse.course.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.assessment.model.constant.SubmissionStatus;

import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.course.model.TaskCompletionStatsVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 任务服务实现：相关业务逻辑入口，提供增删改查与编排能力。
 */
@Service
public class TaskServiceImpl extends ServiceImpl<TaskMapper, Task> implements TaskService {

    private static final Logger log = LoggerFactory.getLogger(TaskServiceImpl.class);

    private final SubmissionService submissionService;
    private final CourseEnrollmentService courseEnrollmentService;
    private final NotificationService notificationService;

    public TaskServiceImpl(@Lazy SubmissionService submissionService,
                           CourseEnrollmentService courseEnrollmentService,
                           NotificationService notificationService) {
        this.submissionService = submissionService;
        this.courseEnrollmentService = courseEnrollmentService;
        this.notificationService = notificationService;
    }

    /**
     * 发布任务
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Task publishTask(Long taskId) {
        Task task = this.getById(taskId);
        if (task == null) {
            throw new BusinessException("任务不存在");
        }
        if (Boolean.TRUE.equals(task.getIsPublished())) {
            throw new BusinessException("任务已发布");
        }

        // P0-3：发布是状态跃迁，前置条件必须在这里拦——创建/更新对标题、满分、截止均无校验，
        // 否则空作业会直接进学生端并触发通知。
        if (task.getTitle() == null || task.getTitle().isBlank()) {
            throw new BusinessException("作业标题不能为空，无法发布");
        }
        if (task.getCourseId() == null) {
            throw new BusinessException("作业未关联课程，无法发布");
        }
        if (task.getMaxScore() == null || task.getMaxScore().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("满分必须大于 0，无法发布");
        }
        if (task.getDueDate() == null) {
            throw new BusinessException("截止时间不能为空，无法发布");
        }
        if (!task.getDueDate().isAfter(LocalDateTime.now())) {
            throw new BusinessException("截止时间必须晚于当前时间，无法发布");
        }
        if (task.getStartDate() != null && !task.getStartDate().isBefore(task.getDueDate())) {
            throw new BusinessException("开始时间必须早于截止时间，无法发布");
        }
        if (task.getPassScore() != null && task.getPassScore().compareTo(task.getMaxScore()) > 0) {
            throw new BusinessException("及格分不能高于满分 " + task.getMaxScore().stripTrailingZeros().toPlainString());
        }

        task.setIsPublished(true);
        task.setStatus("PUBLISHED");
        this.updateById(task);

        // 修复 P1-1：作业发布后事件入 outbox，由后台投递器异步通知选课学生
        try {
            notificationService.publishEvent(
                    new com.aicourse.communication.domain.NotificationEvent.TaskCreated(
                            task.getCourseId(), task.getTitle(), task.getId()),
                    task.getId() != null ? "TASK_CREATED:" + task.getId() : null);
        } catch (Exception e) {
            log.error("发布任务失败: {}", e.getMessage(), e);

            // 通知失败不影响发布主流程
        }

        return task;
    }

    /**
     * 仅执行写操作的任务更新（权限已由调用方校验）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Task updateTaskById(Long id, Task task) {
        log.info("更新任务");

        task.setId(id);
        this.updateById(task);
        return this.getById(id);
    }

    /**
     * 延长截止日期
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Task extendDeadline(Long taskId, LocalDateTime newDueDate, String reason) {
        Task task = this.getById(taskId);
        if (task == null) {
            throw new BusinessException("任务不存在");
        }
        if (newDueDate == null) {
            throw new BusinessException("新的截止日期不能为空");
        }
        if (task.getDueDate() != null && !newDueDate.isAfter(task.getDueDate())) {
            throw new BusinessException("新的截止日期必须晚于当前截止日期");
        }

        task.setDueDate(newDueDate);

        // 记录延长原因到requirements（简单处理，实际可用扩展字段）
        String currentRequirements = task.getRequirements() != null ? task.getRequirements() : "";
        String extensionNote = "\n[延长截止日期至 " + newDueDate + "，原因：" + (reason != null ? reason : "未说明") + "]";
        task.setRequirements(currentRequirements + extensionNote);

        this.updateById(task);

        // T-05：延期后重算未批改记录的逾期状态与扣分（已批改的分数已定稿，不动）
        recalculateLatePenalty(task);
        return task;
    }

    /**
     * 延期后重算逾期：只处理未批改、非草稿的记录。
     * <p>已 GRADED 的记录分数已定稿（含当时扣分），改 late_penalty 会造成分数与字段不一致。</p>
     */
    private void recalculateLatePenalty(Task task) {
        if (task.getDueDate() == null) {
            return;
        }
        List<Submission> submissions = submissionService.list(new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, task.getId())
                .notIn(Submission::getStatus, SubmissionStatus.DRAFT, SubmissionStatus.GRADED));
        if (submissions.isEmpty()) {
            return;
        }
        BigDecimal maxScore = task.getMaxScore() != null ? task.getMaxScore() : new BigDecimal("100");
        BigDecimal rate = task.getLatePenaltyPerDay() != null
                ? task.getLatePenaltyPerDay().divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP)
                : new BigDecimal("0.1");
        int changed = 0;
        for (Submission submission : submissions) {
            if (submission.getSubmittedAt() == null) {
                continue;
            }
            boolean late = submission.getSubmittedAt().isAfter(task.getDueDate());
            BigDecimal penalty = BigDecimal.ZERO;
            if (late) {
                long lateDays = ChronoUnit.DAYS.between(task.getDueDate().toLocalDate(),
                        submission.getSubmittedAt().toLocalDate());
                if (lateDays < 1) {
                    lateDays = 1;
                }
                penalty = maxScore.multiply(rate).multiply(BigDecimal.valueOf(lateDays));
                if (penalty.compareTo(maxScore) > 0) {
                    penalty = maxScore;
                }
                penalty = penalty.setScale(2, RoundingMode.HALF_UP);
            }
            submission.setIsLate(late);
            submission.setLatePenalty(penalty);
            submissionService.updateById(submission);
            changed++;
        }
        log.info("[extendDeadline] 任务 {} 重算逾期完成，影响 {} 条未批改提交", task.getId(), changed);
    }

    /**
     * 复制任务
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Task copyTask(Long sourceTaskId, String newTitle) {
        log.info("复制任务");

        Task sourceTask = this.getById(sourceTaskId);
        if (sourceTask == null) {
            throw new BusinessException("源任务不存在");
        }

        // 创建新任务
        Task newTask = new Task();
        newTask.setTitle(newTitle != null ? newTitle : sourceTask.getTitle() + "(副本)");
        newTask.setDescription(sourceTask.getDescription());
        newTask.setTaskType(sourceTask.getTaskType());
        newTask.setCourseId(sourceTask.getCourseId());
        // 修复 P0-7：复制任务必须保留章节归属，否则复制出的任务从章节视图消失
        newTask.setChapterId(sourceTask.getChapterId());
        newTask.setCreatorId(sourceTask.getCreatorId());
        // 新任务的截止日期默认为空，需要手动设置
        newTask.setMaxScore(sourceTask.getMaxScore());
        newTask.setStatus("DRAFT");
        newTask.setIsPublished(false);
        newTask.setSubmissionFormat(sourceTask.getSubmissionFormat());
        newTask.setAllowLate(sourceTask.getAllowLate());
        newTask.setRequirements(sourceTask.getRequirements());
        newTask.setAttachmentUrl(sourceTask.getAttachmentUrl());

        this.save(newTask);
        return newTask;
    }

    /**
     * 获取待批阅的任务列表（教师视角）
     * 查询该教师创建的任务中存在未批阅提交记录的任务
     */
    @Override
    public List<Task> getPendingGradingTasks(Long teacherId) {
        // 查询该教师创建的所有已发布任务
        LambdaQueryWrapper<Task> taskWrapper = new LambdaQueryWrapper<Task>()
                .eq(Task::getCreatorId, teacherId)
                .eq(Task::getIsPublished, true)
                .orderByDesc(Task::getDueDate);
        List<Task> allTasks = this.list(taskWrapper);
        if (allTasks.isEmpty()) {
            return new ArrayList<>();
        }

        // T-06：一次聚合替掉「逐任务 COUNT」的 N+1
        List<Long> taskIds = allTasks.stream().map(Task::getId).toList();
        List<Map<String, Object>> pendingRows = submissionService.listMaps(
                new QueryWrapper<Submission>()
                        .select("task_id AS taskId", "COUNT(*) AS cnt")
                        .in("task_id", taskIds)
                        .in("status", SubmissionStatus.SUBMITTED, SubmissionStatus.RESUBMITTED)
                        .groupBy("task_id"));
        Set<Long> pendingTaskIds = new HashSet<>();
        for (Map<String, Object> row : pendingRows) {
            Object id = row.get("taskId");
            Object cnt = row.get("cnt");
            if (id instanceof Number && cnt instanceof Number && ((Number) cnt).longValue() > 0) {
                pendingTaskIds.add(((Number) id).longValue());
            }
        }
        return allTasks.stream().filter(task -> pendingTaskIds.contains(task.getId())).toList();
    }

    /**
     * 统计任务完成率
     */
    @Override
    public TaskCompletionStatsVO getTaskCompletionStats(Long taskId) {
        Task task = this.getById(taskId);
        if (task == null) {
            throw new BusinessException("任务不存在");
        }

        // 统计各状态提交数量
        long totalSubmissions = submissionService.count(
                new LambdaQueryWrapper<Submission>().eq(Submission::getTaskId, taskId)
        );

        long submittedCount = submissionService.count(
                new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getTaskId, taskId)
                        .in(Submission::getStatus, SubmissionStatus.SUBMITTED, SubmissionStatus.RESUBMITTED)
        );

        long gradedCount = submissionService.count(
                new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getTaskId, taskId)
                        .eq(Submission::getStatus, SubmissionStatus.GRADED)
        );

        long returnedCount = submissionService.count(
                new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getTaskId, taskId)
                        .eq(Submission::getStatus, SubmissionStatus.RETURNED)
        );

        long lateCount = submissionService.count(
                new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getTaskId, taskId)
                        .eq(Submission::getIsLate, true)
        );

        // 计算平均分（仅已评分的）
        double avgScore = 0.0;
        if (gradedCount > 0) {
            List<Submission> gradedSubmissions = submissionService.list(
                    new LambdaQueryWrapper<Submission>()
                            .eq(Submission::getTaskId, taskId)
                            .eq(Submission::getStatus, SubmissionStatus.GRADED)
                            .isNotNull(Submission::getScore)
            );
            avgScore = gradedSubmissions.stream()
                    .mapToDouble(s -> s.getScore() != null ? s.getScore().doubleValue() : 0.0)
                    .average()
                    .orElse(0.0);
            avgScore = Math.round(avgScore * 100.0) / 100.0;
        }

        // 计算完成率（修复 P0-7）：分母应为"应提交人数=课程选课人数"，分子为"已提交学生人数"
        // 原实现用 gradedCount / totalSubmissions（实为已批改率且分母错误），现改为真实完成率。
        long submittedStudentCount = submissionService.list(
                new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getTaskId, taskId)
                        .in(Submission::getStatus, SubmissionStatus.SUBMITTED, SubmissionStatus.RESUBMITTED, SubmissionStatus.GRADED, SubmissionStatus.RETURNED)
        ).stream().map(Submission::getStudentId).distinct().count();

        long enrolledCount = 0;
        if (task.getCourseId() != null) {
            enrolledCount = courseEnrollmentService.count(
                    new LambdaQueryWrapper<CourseEnrollment>()
                            .eq(CourseEnrollment::getCourseId, task.getCourseId())
                            .eq(CourseEnrollment::getIsActive, true));
        }

        double completionRate = 0.0;
        if (enrolledCount > 0) {
            completionRate = Math.round((double) submittedStudentCount / enrolledCount * 10000.0) / 100.0;
        }

        // pendingReview 对应待批阅数量（SUBMITTED / RESUBMITTED 状态提交数）
        return new TaskCompletionStatsVO(taskId, task.getTitle(), totalSubmissions, submittedCount,
                gradedCount, returnedCount, lateCount, avgScore, completionRate,
                task.getDueDate(), task.getStatus());
    }
}
