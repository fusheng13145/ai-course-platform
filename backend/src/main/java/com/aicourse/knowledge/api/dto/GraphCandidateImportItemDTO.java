package com.aicourse.knowledge.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 隔离区候选导入条目。 */
@Data
public class GraphCandidateImportItemDTO {
    @NotBlank(message = "候选键不能为空")
    private String candidateKey;
    @NotBlank(message = "实体类型不能为空")
    private String entityType;
    @NotNull(message = "候选载荷不能为空")
    private Map<String, Object> payload;
    @NotEmpty(message = "候选必须携带至少一条证据")
    @Valid
    private List<GraphCandidateSourceRefDTO> sourceRefs;
    private String extractor;
    private String modelName;
    private String promptVersion;
    private BigDecimal confidence;
    @NotBlank(message = "去重键不能为空")
    private String dedupKey;
    private Long mergeOf;
}