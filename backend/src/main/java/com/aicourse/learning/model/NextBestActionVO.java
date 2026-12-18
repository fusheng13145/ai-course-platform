package com.aicourse.learning.model;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 下一步最佳动作（X-04）：带证据、排序与完成判定的推荐出参。
 */
@Data
public class NextBestActionVO {

    private Integer rank;
    /** 幂等动作键，用于点击/完成事件去重 */
    private String actionKey;
    /** REVIEW_RESOURCE / PRACTICE / OVERDUE_TASK / CONSOLIDATION */
    private String actionType;
    /** WEAK_FIRST / OVERDUE / CONSOLIDATION */
    private String priorityBand;
    private Long targetId;
    private String targetName;
    private Long knowledgePointId;
    private String reason;
    private List<DiagnosisResultVO.EvidenceRef> evidenceRefs = new ArrayList<>();
    private Integer estimatedMinutes;
    private String completionRule;

    @Data
    public static class Summary {
        private Long courseId;
        private LocalDateTime generatedAt;
        private boolean hasEvents;
        private long viewCount;
        private long clickCount;
        private long completionCount;
        private BigDecimal completionRate;
        private BigDecimal masteryBefore;
        private BigDecimal masteryAfter;
        private BigDecimal masteryDelta;
        private String note;
    }

    @Data
    public static class ClassWeakPoint {
        private Long knowledgePointId;
        private String name;
        private int weakStudentCount;
        private BigDecimal weakRatio;
        private BigDecimal avgMastery;
        private List<CauseCount> commonCauses = new ArrayList<>();
        private List<StudentSample> sampleStudents = new ArrayList<>();
        private String suggestedIntervention;
    }

    @Data
    public static class CauseCount {
        private String label;
        private int count;
    }

    @Data
    public static class StudentSample {
        private Long studentId;
        private BigDecimal mastery;
    }

    @Data
    public static class ClassSummary {
        private Long courseId;
        private LocalDateTime generatedAt;
        private int approvedStudentCount;
        private int evaluatedStudentCount;
        private List<ClassWeakPoint> weakPoints = new ArrayList<>();
        private List<String> limitations = new ArrayList<>();
    }
}