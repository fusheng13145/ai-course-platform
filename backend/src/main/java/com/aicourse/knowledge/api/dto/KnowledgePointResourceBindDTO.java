package com.aicourse.knowledge.api.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 教师给知识点批量绑定课程资源。 */
@Data
public class KnowledgePointResourceBindDTO {

    @NotEmpty(message = "至少选择一个资源")
    @Size(max = 200, message = "一次最多绑定 200 个资源")
    private List<Long> resourceIds;
}
