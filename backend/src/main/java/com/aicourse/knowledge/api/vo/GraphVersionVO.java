package com.aicourse.knowledge.api.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/** 图谱发布版本视图。 */
@Data
public class GraphVersionVO {
    private Long id;
    private Long courseId;
    private Integer versionNo;
    private String status;
    private Long sourceBatchId;
    private Integer nodeCount;
    private Integer relationCount;
    private Long createdBy;
    private LocalDateTime publishedAt;
    private Long rolledBackFrom;
    private String note;
    private LocalDateTime createdAt;
    private Map<String, Object> manifest;
}