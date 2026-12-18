package com.aicourse.learning.model;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 图谱驱动可解释诊断出参（X-02 Phase B-2）。
 *
 * <p>只读派生，不新建诊断主表；每个结论必须带可追溯证据；无证据返回 UNASSESSED/UNKNOWN，
 * 不把未作答伪装成 0 分或 100 分。</p>
 */
@Data
public class DiagnosisResultVO {

    private Long studentId;
    private Long courseId;
    private LocalDateTime generatedAt;
    /** EVALUATED / PARTIAL / INSUFFICIENT_EVIDENCE */
    private String overallStatus;
    private List<KnowledgeDiagnosisItem> knowledgePoints = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();

    @Data
    public static class KnowledgeDiagnosisItem {
        private Long knowledgePointId;
        private String name;
        private String pointType;
        private Integer importance;
        private MasteryVO mastery;
        /** WEAK / PROFICIENT / UNASSESSED */
        private String status;
        private List<EvidenceRef> evidenceRefs = new ArrayList<>();
        private List<ErrorCause> errorCauses = new ArrayList<>();
        private List<PrerequisiteRef> prerequisitePath = new ArrayList<>();
        /** HIGH / MEDIUM / LOW / UNKNOWN */
        private String confidence;
        private List<RecommendedAction> recommendedActions = new ArrayList<>();
    }

    @Data
    public static class EvidenceRef {
        /** EXAM_QUESTION / PRACTICE_ANSWER / WRONG_QUESTION */
        private String type;
        private Long id;
        private Long questionId;
        private BigDecimal scoreRatio;
        private String wrongAnswer;
        private LocalDateTime recordedAt;
    }

    @Data
    public static class ErrorCause {
        /** UNANSWERED / WRONG_ANSWER / PARTIAL_SCORE / PREREQUISITE_WEAK 等 */
        private String code;
        private String label;
        private List<EvidenceRef> evidenceRefs = new ArrayList<>();
        /** DETERMINISTIC / TEACHER / LLM_SUGGESTED */
        private String source;
        /** HIGH / MEDIUM / LOW / UNKNOWN */
        private String confidence;
    }

    @Data
    public static class PrerequisiteRef {
        private Long knowledgePointId;
        private String name;
        private BigDecimal score;
        private Integer depth;
        private String relation;
        private String status;
    }

    @Data
    public static class RecommendedAction {
        /** REVIEW_RESOURCE / PRACTICE / RETEST / TEACHER_INTERVENTION */
        private String action;
        private Long targetId;
        private String reason;
        private Integer estimatedMinutes;
    }
}