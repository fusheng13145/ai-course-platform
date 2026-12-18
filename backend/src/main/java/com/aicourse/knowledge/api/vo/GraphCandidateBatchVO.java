package com.aicourse.knowledge.api.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 候选批次视图（含候选列表）。 */
@Data
public class GraphCandidateBatchVO {
    private Long id;
    private Long courseId;
    private String batchKey;
    private Map<String, Object> inputManifest;
    private String extractor;
    private String modelName;
    private String promptVersion;
    private String status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private int pendingCount;
    private int approvedCount;
    private int rejectedCount;
    private int mergedCount;
    private List<GraphCandidateVO> candidates;
}