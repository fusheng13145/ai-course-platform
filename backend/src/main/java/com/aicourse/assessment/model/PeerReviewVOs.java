package com.aicourse.assessment.model;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 作业自评/互评（L0-05）对外视图集合。 */
public final class PeerReviewVOs {

    private PeerReviewVOs() {
    }

    @Data
    public static class ConfigVO {
        private Long taskId;
        private Boolean enabled;
        private BigDecimal selfWeight;
        private BigDecimal peerWeight;
        private BigDecimal teacherWeight;
        private Integer reviewerCount;
        private Boolean anonymous;
    }

    @Data
    public static class CriterionVO {
        private String name;
        private BigDecimal maxScore;
        private String description;
    }

    @Data
    public static class FlagVO {
        private String flagType;
        private String detail;
    }

    @Data
    public static class AssignmentVO {
        private Long id;
        private Long taskId;
        private Long submissionId;
        private Boolean isSelf;
        private String status;
        private BigDecimal score;
        private String comment;
        private Integer timeSpentSeconds;
        private LocalDateTime submittedAt;
        /** 被评提交正文；学生侧不返回作者身份。 */
        private String content;
        private List<String> fileUrls;
        private BigDecimal maxScore;
        private List<CriterionVO> rubric;
        private List<FlagVO> flags;
        private Boolean canSubmit;
        /** 仅教师侧返回。 */
        private String reviewerName;
        /** 仅教师侧返回。 */
        private String submitterName;
    }

    @Data
    public static class SummaryItemVO {
        private Long submissionId;
        private String studentName;
        private BigDecimal teacherScore;
        private BigDecimal selfScore;
        private BigDecimal peerScore;
        private BigDecimal selfParticipation;
        private BigDecimal peerParticipation;
        private BigDecimal weightedScore;
        private Integer flagCount;
    }

    @Data
    public static class SummaryVO {
        private Long taskId;
        private Boolean enabled;
        private BigDecimal selfWeight;
        private BigDecimal peerWeight;
        private BigDecimal teacherWeight;
        private Integer totalAssignments;
        private Integer submittedAssignments;
        private Integer pendingAssignments;
        private Integer voidedAssignments;
        private Integer flaggedAssignments;
        private BigDecimal participationRate;
        private List<SummaryItemVO> items;
    }
}
