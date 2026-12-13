package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.PlagiarismCheck;
import com.aicourse.assessment.model.command.RubricScoreDTO;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.ai.domain.AIService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.assessment.domain.PlagiarismCheckService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.assessment.domain.submission.SubmissionGradeComponent;
import com.aicourse.assessment.domain.submission.SubmissionJsonComponent;
import com.aicourse.assessment.domain.submission.SubmissionReadComponent;
import com.aicourse.assessment.domain.submission.SubmissionVisibilityComponent;
import com.aicourse.assessment.domain.submission.SubmissionWriteComponent;
import com.aicourse.assessment.model.SubmissionVO;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 提交服务门面：写/评分/读查重职责委托给 service.component 包下协作者组件。
 * <p>拆分自原 806 行单类（2026-08-29）。保留 extends ServiceImpl 以承载 IService 能力
 * （全仓多处调用 submissionService.list/getById/count/page 等）；@Caching/@Transactional 注解
 * 保留在门面委托方法上（Spring 缓存/事务代理按方法拦截）。</p>
 */
@Service
public class SubmissionServiceImpl extends ServiceImpl<SubmissionMapper, Submission> implements SubmissionService {

    private final SubmissionWriteComponent writeComponent;
    private final SubmissionGradeComponent gradeComponent;
    private final SubmissionReadComponent readComponent;
    private final SubmissionVisibilityComponent visibilityComponent;
    private final TaskService taskService;

    @Autowired
    public SubmissionServiceImpl(SubmissionWriteComponent writeComponent,
                                 SubmissionGradeComponent gradeComponent,
                                 SubmissionReadComponent readComponent,
                                 SubmissionVisibilityComponent visibilityComponent,
                                 @Lazy TaskService taskService) {
        this.writeComponent = writeComponent;
        this.gradeComponent = gradeComponent;
        this.readComponent = readComponent;
        this.visibilityComponent = visibilityComponent;
        this.taskService = taskService;
    }

    /** 兼容既有单测的三参构造；Spring 使用带 @Autowired 的五参构造。 */
    public SubmissionServiceImpl(SubmissionWriteComponent writeComponent,
                                 SubmissionGradeComponent gradeComponent,
                                 SubmissionReadComponent readComponent) {
        this(writeComponent, gradeComponent, readComponent, null, null);
    }

    // ===================== 写：提交/草稿/重交/退回 =====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Submission submitAssignment(Long taskId, Long studentId, String content, List<String> fileUrls) {
        return writeComponent.submitAssignment(taskId, studentId, content, fileUrls);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Submission saveDraft(Long taskId, Long studentId, String content, List<String> fileUrls) {
        return saveDraft(taskId, studentId, content, fileUrls, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Submission saveDraft(Long taskId, Long studentId, String content, List<String> fileUrls,
                                Map<Long, String> answers) {
        return writeComponent.saveDraft(taskId, studentId, content, fileUrls, answers);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Submission resubmit(Long submissionId, String content, List<String> fileUrls) {
        return writeComponent.resubmit(submissionId, content, fileUrls);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Submission returnSubmission(Long submissionId, String reason) {
        return writeComponent.returnSubmission(submissionId, reason);
    }

    // ===================== 评分：教师评分/教师端批改/AI评分/逾期重算 =====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(cacheNames = "analytics", key = "'overview'"),
            @CacheEvict(cacheNames = "analytics", key = "'teacher_' + #graderId")
    })
    public Submission gradeSubmission(Long submissionId, BigDecimal score, String feedback, Long graderId) {
        return gradeSubmission(submissionId, score, feedback, graderId, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(cacheNames = "analytics", key = "'overview'"),
            @CacheEvict(cacheNames = "analytics", key = "'teacher_' + #graderId")
    })
    public Submission gradeSubmission(Long submissionId, BigDecimal score, String feedback, Long graderId,
                                      java.util.Map<Long, BigDecimal> questionScores) {
        return gradeComponent.gradeSubmission(submissionId, score, feedback, graderId, questionScores);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(cacheNames = "analytics", key = "'overview'"),
            @CacheEvict(cacheNames = "analytics", key = "'teacher_' + #graderId")
    })
    public Submission gradeSubmissionWithRubric(Long submissionId, BigDecimal score, String feedback,
                                                Long graderId,
                                                java.util.List<RubricScoreDTO> rubricScores) {
        return gradeComponent.gradeSubmissionWithRubric(submissionId, score, feedback, graderId, rubricScores);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Submission gradeSubmissionByTeacher(Long assignmentId, Long submissionId, Submission grade, Long graderId) {
        return gradeComponent.gradeSubmissionByTeacher(assignmentId, submissionId, grade, graderId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Submission aiGradeSubmission(Long submissionId) {
        return gradeComponent.aiGradeSubmission(submissionId);
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal calculateLatePenalty(Long submissionId) {
        return gradeComponent.calculateLatePenalty(submissionId);
    }

    // ===================== 读/查重：计数/查重/查询/摘要/详情 =====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void incrementViewCount(Long submissionId) {
        readComponent.incrementViewCount(submissionId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PlagiarismCheck triggerPlagiarismCheck(Long submissionId) {
        return readComponent.triggerPlagiarismCheck(submissionId);
    }

    @Override
    @Transactional(readOnly = true)
    public Submission getByTaskAndStudent(Long taskId, Long studentId) {
        return readComponent.getByTaskAndStudent(taskId, studentId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getPlagiarismSummary(Long submissionId) {
        return readComponent.getPlagiarismSummary(submissionId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getSubmissionDetail(Long submissionId) {
        return readComponent.getSubmissionDetail(submissionId);
    }

    /** V7 批：单条 GROUP BY 的按日提交聚合（取代 14 天 × 1 条串行 count 的驾驶舱趋势查询）。 */
    @Override
    public java.util.List<java.util.Map<String, Object>> dailySubmissionsByTasks(
            java.util.List<Long> taskIds, java.time.LocalDateTime since) {
        if (taskIds == null || taskIds.isEmpty()) {
            return java.util.List.of();
        }
        return baseMapper.selectDailySubmissionsByTasks(taskIds, since);
    }

    @Override
    public void applyStudentVisibility(List<SubmissionVO> submissions) {
        if (visibilityComponent == null || taskService == null
                || submissions == null || submissions.isEmpty()) {
            return;
        }
        Set<Long> taskIds = new LinkedHashSet<>();
        for (SubmissionVO vo : submissions) {
            if (vo != null && vo.getTaskId() != null) {
                taskIds.add(vo.getTaskId());
            }
        }
        if (taskIds.isEmpty()) {
            return;
        }
        Map<Long, Task> tasks = new HashMap<>();
        for (Task task : taskService.listByIds(taskIds)) {
            if (task != null) {
                tasks.put(task.getId(), task);
            }
        }
        for (SubmissionVO vo : submissions) {
            if (vo != null) {
                visibilityComponent.applyForStudent(vo, tasks.get(vo.getTaskId()));
            }
        }
    }
}
