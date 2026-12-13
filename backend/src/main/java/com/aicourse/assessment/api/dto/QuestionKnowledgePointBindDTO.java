package com.aicourse.assessment.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 题目知识点整组绑定请求体：一次提交即视为该题最终归属。 */
@Data
@Schema(description = "题目知识点整组绑定请求体")
public class QuestionKnowledgePointBindDTO {

    @Schema(description = "知识点ID列表；空数组表示解绑全部", example = "[20052, 20053]")
    @NotNull(message = "知识点ID列表不能为空")
    @Size(max = 50, message = "一道题最多绑定 50 个知识点")
    private List<Long> knowledgePointIds;
}
