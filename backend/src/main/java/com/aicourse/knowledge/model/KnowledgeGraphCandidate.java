package com.aicourse.knowledge.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 知识图谱候选（隔离区，审核通过前不进入生产图）。 */
@TableName("knowledge_graph_candidates")
@Data
public class KnowledgeGraphCandidate {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_MERGED = "MERGED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long batchId;
    private Long courseId;
    private String entityType;
    private String candidateKey;
    private String payloadJson;
    private String sourceRefsJson;
    private String extractor;
    private String modelName;
    private String promptVersion;
    private BigDecimal confidence;
    private String dedupKey;
    private Long mergeOf;
    private String reviewStatus;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private String reviewNote;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}