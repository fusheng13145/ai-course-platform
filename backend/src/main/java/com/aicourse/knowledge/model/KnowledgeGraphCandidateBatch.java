package com.aicourse.knowledge.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 图谱候选审核批次（隔离区，不直接写生产图）。 */
@TableName("knowledge_graph_candidate_batches")
@Data
public class KnowledgeGraphCandidateBatch {

    public static final String STATUS_CREATED = "CREATED";
    public static final String STATUS_REVIEWING = "REVIEWING";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_PUBLISHED = "PUBLISHED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private String batchKey;
    private String inputManifestJson;
    private String extractor;
    private String modelName;
    private String promptVersion;
    private String status;
    private Long createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}