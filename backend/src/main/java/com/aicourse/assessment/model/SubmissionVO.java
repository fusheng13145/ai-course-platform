package com.aicourse.assessment.model;

import com.aicourse.assessment.model.Submission;
import com.aicourse.identity.model.User;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 提交记录出参。
 *
 * <p><b>行级与字段级是两层</b>：谁能看哪几条提交由 {@code SubmissionAccessControl} 的行级
 * fail-closed 查询承担；「分数/答案是否到期」由 {@code SubmissionVisibilityComponent} 在
 * 学生侧出参上裁剪。后者只改出参、不改实体与教师视图，因此教师批阅仍看到完整判分明细。</p>
 *
 * <p>裁剪在服务层完成而非序列化层：学生列表/详情/我的提交都走同一个
 * {@code SubmissionService#applyStudentVisibility}，避免每条出口各写一份规则。</p>
 */
@Data
public class SubmissionVO {

    private Long id;
    private Long taskId;
    private Long studentId;
    private String content;
    private String fileUrls;
    private String submissionData;
    private String status;
    private LocalDateTime submittedAt;
    private LocalDateTime gradedAt;
    private LocalDateTime returnedAt;
    private BigDecimal score;
    private BigDecimal maxScore;
    private BigDecimal percentage;
    private String feedback;
    private String aiFeedback;
    private Long graderId;
    private Integer attemptNumber;
    private Boolean isLate;
    private BigDecimal latePenalty;
    private Integer timeSpent;
    private Integer viewCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long teachingClassId;

    /** 提交人姓名（列表/详情用；服务端按 studentId 批量回填，学生侧本人提交同样回填）。 */
    private String studentName;
    /** 提交人学号（没有学号的学生为 null，前端回落到姓名）。 */
    private String studentNo;

    /**
     * 回填提交人身份信息。
     *
     * <p>为什么不在 {@code from(Submission)} 里查：那是一对一转换，逐条查用户就是 N+1；
     * 姓名只在「列表/详情」这类出参场景需要，由应用服务层按 {@code studentId} 批量取一次再回填。</p>
     */
    public SubmissionVO withStudent(User student) {
        if (student != null) {
            this.studentName = student.getFullName() != null ? student.getFullName() : student.getUsername();
            this.studentNo = student.getStudentId();
        }
        return this;
    }

    /** 实体 → 出参。 */
    public static SubmissionVO from(Submission submission) {
        if (submission == null) {
            return null;
        }
        SubmissionVO vo = new SubmissionVO();
        vo.setId(submission.getId());
        vo.setTaskId(submission.getTaskId());
        vo.setStudentId(submission.getStudentId());
        vo.setContent(submission.getContent());
        vo.setFileUrls(submission.getFileUrls());
        vo.setSubmissionData(submission.getSubmissionData());
        vo.setStatus(submission.getStatus());
        vo.setSubmittedAt(submission.getSubmittedAt());
        vo.setGradedAt(submission.getGradedAt());
        vo.setReturnedAt(submission.getReturnedAt());
        vo.setScore(submission.getScore());
        vo.setMaxScore(submission.getMaxScore());
        vo.setPercentage(submission.getPercentage());
        vo.setFeedback(submission.getFeedback());
        vo.setAiFeedback(submission.getAiFeedback());
        vo.setGraderId(submission.getGraderId());
        vo.setAttemptNumber(submission.getAttemptNumber());
        vo.setIsLate(submission.getIsLate());
        vo.setLatePenalty(submission.getLatePenalty());
        vo.setTimeSpent(submission.getTimeSpent());
        vo.setViewCount(submission.getViewCount());
        vo.setCreatedAt(submission.getCreatedAt());
        vo.setUpdatedAt(submission.getUpdatedAt());
        vo.setTeachingClassId(submission.getTeachingClassId());
        return vo;
    }

    /** 批量转换。 */
    public static List<SubmissionVO> from(List<Submission> submissions) {
        return submissions == null ? List.of() : submissions.stream().map(SubmissionVO::from).toList();
    }
}
