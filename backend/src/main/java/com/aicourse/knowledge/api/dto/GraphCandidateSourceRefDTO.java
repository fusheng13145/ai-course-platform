package com.aicourse.knowledge.api.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 候选证据引用：必须能指向冻结原文并携带可复验引文。 */
@Data
public class GraphCandidateSourceRefDTO {
    private String documentId;
    private Long chapterId;
    @NotBlank(message = "证据引文不能为空")
    private String quote;
}