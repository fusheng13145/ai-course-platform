package com.aicourse.assessment.domain.submission;

import com.aicourse.assessment.model.PlagiarismCheck;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.assessment.domain.PlagiarismCheckService;
import com.aicourse.course.domain.TaskService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 提交读/查重组件：查看计数 / 查重检测 / 按任务学生查询 / 查重摘要 / 完整详情。
 * <p>拆分自原 SubmissionServiceImpl（2026-08-29），组件持有 SubmissionMapper 直接查询（替代 this.getById/list）。</p>
 */
@Slf4j
@Component
public class SubmissionReadComponent {

    private final SubmissionMapper submissionMapper;
    private final PlagiarismCheckService plagiarismCheckService;
    private final SubmissionJsonComponent jsonSupport;
    private final TaskService taskService;

    public SubmissionReadComponent(SubmissionMapper submissionMapper,
                                   PlagiarismCheckService plagiarismCheckService,
                                   SubmissionJsonComponent jsonSupport,
                                   @Lazy TaskService taskService) {
        this.submissionMapper = submissionMapper;
        this.plagiarismCheckService = plagiarismCheckService;
        this.jsonSupport = jsonSupport;
        this.taskService = taskService;
    }

    /**
     * 增加查看次数
     */
    public void incrementViewCount(Long submissionId) {
        // T-07：原子自增，避免「读-改-写整行」在并发下丢更新，也省掉一次 SELECT
        int updated = submissionMapper.update(null, new LambdaUpdateWrapper<Submission>()
                .eq(Submission::getId, submissionId)
                .setSql("view_count = COALESCE(view_count, 0) + 1"));
        if (updated == 0) {
            throw new BusinessException("提交记录不存在");
        }
    }

    /**
     * 触发查重检测
     *
     * <p>走本地 Jaccard（CJK bigram）逐对比对，实现在 {@link PlagiarismCheckService#executeCheck}。
     * 旧实现给同任务每份提交都调用一次 LLM：19 份提交要 3~5 分钟，前端 30s 请求必超时，
     * 且相似度靠正则从自然语言里抠数字，结果不可复现。本地算法毫秒级给出可解释分值。</p>
     */
    public PlagiarismCheck triggerPlagiarismCheck(Long submissionId) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BusinessException("提交记录不存在");
        }
        if (submission.getContent() == null || submission.getContent().isEmpty()) {
            throw new BusinessException("提交内容为空，无法进行查重检测");
        }

        PlagiarismCheck check = plagiarismCheckService.createCheck(submissionId, "TEXT");
        plagiarismCheckService.executeCheck(check.getId());
        PlagiarismCheck completed = plagiarismCheckService.getById(check.getId());
        if (completed == null) {
            throw new BusinessException("查重检测失败：未生成检测记录");
        }
        // 执行异常会被 executeCheck 落成 FAILED；如实抛出，不让前端收到「检测完成」却无结果
        if ("FAILED".equals(completed.getStatus())) {
            throw new BusinessException("查重检测失败：" + completed.getErrorMessage());
        }
        return completed;
    }

    /**
     * 获取学生的任务提交记录
     */
    public Submission getByTaskAndStudent(Long taskId, Long studentId) {
        LambdaQueryWrapper<Submission> wrapper = new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, taskId)
                .eq(Submission::getStudentId, studentId)
                .orderByDesc(Submission::getAttemptNumber)
                .orderByDesc(Submission::getCreatedAt)
                .last("LIMIT 1");
        return submissionMapper.selectOne(wrapper, false);
    }

    /**
     * 获取提交的查重摘要信息
     * 查询该提交关联的所有查重记录，汇总相似度、详情等
     */
    public Map<String, Object> getPlagiarismSummary(Long submissionId) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BusinessException("提交记录不存在");
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("submissionId", submissionId);

        // 查询该提交的所有查重记录
        List<PlagiarismCheck> checks = plagiarismCheckService.list(
                new LambdaQueryWrapper<PlagiarismCheck>()
                        .eq(PlagiarismCheck::getSubmissionId, submissionId)
                        .orderByDesc(PlagiarismCheck::getCreatedAt)
        );

        if (checks.isEmpty()) {
            summary.put("hasCheck", false);
            summary.put("message", "暂无查重记录");
            return summary;
        }

        // 取最新一次查重结果
        PlagiarismCheck latestCheck = checks.get(0);
        summary.put("hasCheck", true);
        summary.put("latestCheckId", latestCheck.getId());
        summary.put("similarityScore", latestCheck.getSimilarityScore());
        summary.put("status", latestCheck.getStatus());
        summary.put("resultSummary", latestCheck.getResultSummary());
        summary.put("checkedAt", latestCheck.getCheckedAt());
        summary.put("highSimilarityCount", latestCheck.getHighSimilarityCount());

        // 风险等级判定
        String riskLevel;
        if (latestCheck.getSimilarityScore() != null) {
            double score = latestCheck.getSimilarityScore().doubleValue();
            if (score >= 0.7) riskLevel = "HIGH_RISK";
            else if (score >= 0.4) riskLevel = "MEDIUM_RISK";
            else if (score >= 0.2) riskLevel = "LOW_RISK";
            else riskLevel = "SAFE";
        } else {
            riskLevel = "UNKNOWN";
        }
        summary.put("riskLevel", riskLevel);

        // 查重历史次数
        summary.put("totalCheckCount", checks.size());

        // 将查重详情（checkDetail）写入摘要
        if (latestCheck.getCheckDetail() != null && !latestCheck.getCheckDetail().isEmpty()) {
            summary.put("checkDetail", latestCheck.getCheckDetail());
        }

        return summary;
    }

    /**
     * 获取提交完整详细信息（含批阅次数、查重、逾期等扩展数据）
     */
    public Map<String, Object> getSubmissionDetail(Long submissionId) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BusinessException("提交记录不存在");
        }

        Map<String, Object> detail = new HashMap<>();
        detail.put("id", submission.getId());
        detail.put("taskId", submission.getTaskId());
        detail.put("studentId", submission.getStudentId());
        detail.put("status", submission.getStatus());
        detail.put("score", submission.getScore());
        // maxScore/percentage 是 @TableField(exist=false) 展示字段，selectById 永不赋值；
        // 满分从 tasks 表取（唯一权威来源），百分比按已落库得分实时推导，任务已删时回退实体值。
        BigDecimal maxScore = submission.getMaxScore();
        try {
            Task task = taskService.getById(submission.getTaskId());
            if (task != null && task.getMaxScore() != null) {
                maxScore = task.getMaxScore();
            }
        } catch (RuntimeException e) {
            log.warn("详情取任务满分失败，回退实体展示值: taskId={}", submission.getTaskId(), e);
        }
        detail.put("maxScore", maxScore);
        BigDecimal percentage = submission.getPercentage();
        if (submission.getScore() != null && maxScore != null && maxScore.compareTo(BigDecimal.ZERO) > 0) {
            percentage = submission.getScore().divide(maxScore, 4, RoundingMode.HALF_UP)
                    .multiply(new BigDecimal("100"))
                    .setScale(2, RoundingMode.HALF_UP);
        }
        detail.put("percentage", percentage);
        detail.put("feedback", submission.getFeedback());
        detail.put("aiFeedback", submission.getAiFeedback());
        detail.put("submittedAt", submission.getSubmittedAt());
        detail.put("gradedAt", submission.getGradedAt());
        detail.put("isLate", submission.getIsLate());
        detail.put("latePenalty", submission.getLatePenalty());
        detail.put("attemptNumber", submission.getAttemptNumber());

        // 从submissionData中解析扩展数据
        if (submission.getSubmissionData() != null && !submission.getSubmissionData().isEmpty()) {
            int reviewCount = jsonSupport.extractIntFromJson(submission.getSubmissionData(), "reviewCount");
            detail.put("reviewCount", reviewCount);
            String returnReason = jsonSupport.extractStringFromJson(submission.getSubmissionData(), "returnReason");
            if (returnReason != null && !returnReason.isEmpty()) {
                detail.put("returnReason", returnReason);
            }
        } else {
            detail.put("reviewCount", 0);
        }

        // 附加查重摘要
        try {
            Map<String, Object> plagiarismSummary = getPlagiarismSummary(submissionId);
            detail.put("plagiarismInfo", plagiarismSummary);
        } catch (RuntimeException e) {
            log.warn("获取查重摘要失败: submissionId={}", submissionId, e);
            // 查重信息获取失败不影响主流程
        }

        return detail;
    }
}
