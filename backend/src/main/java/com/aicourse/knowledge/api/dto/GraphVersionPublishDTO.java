package com.aicourse.knowledge.api.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 发布批次备注（可选）。 */
@Data
public class GraphVersionPublishDTO {
    @Size(max = 512, message = "发布备注过长")
    private String note;
}