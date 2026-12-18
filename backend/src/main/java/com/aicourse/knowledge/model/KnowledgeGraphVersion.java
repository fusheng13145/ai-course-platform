package com.aicourse.knowledge.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 图谱发布版本记录（只增不删，回滚生成新版本并记录来源）。 */
@TableName("knowledge_graph_versions")
@Data
public class KnowledgeGraphVersion {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_SUPERSEDED = "SUPERSEDED";
    public static final String STATUS_ROLLED_BACK = "ROLLED_BACK";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Integer versionNo;
    private String status;
    private Long sourceBatchId;
    private String manifestJson;
    private Integer nodeCount;
    private Integer relationCount;
    private Long createdBy;
    private LocalDateTime publishedAt;
    private Long rolledBackFrom;
    private String note;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}