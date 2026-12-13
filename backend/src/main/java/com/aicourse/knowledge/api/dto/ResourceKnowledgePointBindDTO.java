package com.aicourse.knowledge.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 资源侧知识点整组挂接请求体：一次提交即视为该资源最终挂接的知识点。 */
@Data
@Schema(description = "资源知识点整组挂接请求体")
public class ResourceKnowledgePointBindDTO {

    @Schema(description = "知识点ID列表；空数组表示解绑全部", example = "[20052, 20053]")
    @NotNull(message = "知识点ID列表不能为空")
    @Size(max = 50, message = "一个资源最多挂接 50 个知识点")
    private List<Long> knowledgePointIds;
}
