package com.aicourse.knowledge.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师确认后落库的 AI 建图候选。
 *
 * <p>只接受预览里出现过的名称/关系，服务端仍会重新解析课程内既有节点与关系，
 * 不信任前端传来的 ID 或“是否已存在”标记。</p>
 */
@Data
@Schema(description = "AI 建图确认落库请求")
public class KnowledgeExtractionApplyDTO {

    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    /** 可选：把本次确认的节点挂到该章节；不传则不建立章节映射。 */
    private Long chapterId;

    @Valid
    @NotNull(message = "节点列表不能为空")
    @Size(max = 100, message = "一次最多确认 100 个知识点")
    private List<Node> nodes = new ArrayList<>();

    @Valid
    @NotNull(message = "关系列表不能为空")
    @Size(max = 300, message = "一次最多确认 300 条关系")
    private List<Relation> relations = new ArrayList<>();

    @Data
    @Schema(description = "待落库知识点")
    public static class Node {

        @NotBlank(message = "知识点名称不能为空")
        @Size(max = 120, message = "知识点名称不能超过 120 字")
        private String name;

        @Size(max = 1000, message = "知识点说明不能超过 1000 字")
        private String content;

        @Size(max = 20, message = "知识点类型不合法")
        private String type;
    }

    @Data
    @Schema(description = "待落库关系")
    public static class Relation {

        @NotBlank(message = "关系起点不能为空")
        @Size(max = 120, message = "关系起点不能超过 120 字")
        private String source;

        @NotBlank(message = "关系终点不能为空")
        @Size(max = 120, message = "关系终点不能超过 120 字")
        private String target;

        @Size(max = 30, message = "关系类型不能超过 30 字")
        private String relationType;
    }
}
