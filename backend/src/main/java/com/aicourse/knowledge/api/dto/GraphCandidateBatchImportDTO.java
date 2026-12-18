package com.aicourse.knowledge.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;
import java.util.Map;

/** 一次图谱候选影子包导入请求。 */
@Data
public class GraphCandidateBatchImportDTO {
    private String contractVersion;
    @NotNull(message = "课程 ID 不能为空")
    private Long courseId;
    @NotBlank(message = "批次键不能为空")
    private String batchKey;
    @NotNull(message = "输入清单不能为空")
    private Map<String, Object> inputManifest;
    @NotBlank(message = "抽取器不能为空")
    private String extractor;
    private String modelName;
    private String promptVersion;
    @NotEmpty(message = "候选列表不能为空")
    @Valid
    private List<GraphCandidateImportItemDTO> candidates;
}