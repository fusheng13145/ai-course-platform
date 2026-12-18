package com.aicourse.knowledge.api.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 候选审核视图。 */
@Data
public class GraphCandidateVO {
    private Long id;
    private Long batchId;
    private Long courseId;
    private String entityType;
    private String candidateKey;
    private Map<String, Object> payload;
    private List<Map<String, Object>> sourceRefs;
    private String extractor;
    private String modelName;
    private String promptVersion;
    private java.math.BigDecimal confidence;
    private String dedupKey;
    private Long mergeOf;
    private String reviewStatus;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private String reviewNote;
    private LocalDateTime createdAt;
}