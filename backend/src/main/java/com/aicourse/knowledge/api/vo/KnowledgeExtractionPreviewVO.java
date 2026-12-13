package com.aicourse.knowledge.api.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * AI 建图预览：只读候选，不落库。
 *
 * <p>节点带 {@code existing} 标记，关系带 {@code valid}/{@code duplicate} 标记，
 * 前端据此默认勾选“可新增且不重复”的候选，教师逐条确认后再调用 apply。</p>
 */
@Data
@Schema(description = "AI 建图候选预览")
public class KnowledgeExtractionPreviewVO {

    private Long courseId;

    private int rawNodeCount;

    private int rawRelationCount;

    private int newNodeCount;

    private int existingNodeCount;

    private int validRelationCount;

    private int invalidRelationCount;

    private List<Node> nodes = new ArrayList<>();

    private List<Relation> relations = new ArrayList<>();

    @Data
    @Schema(description = "候选知识点")
    public static class Node {

        private String name;

        private String content;

        /** CONCEPT / PRINCIPLE / METHOD / FACT */
        private String type;

        /** 课程中已存在同名节点：不会重复创建。 */
        private boolean existing;

        private Long existingId;
    }

    @Data
    @Schema(description = "候选关系")
    public static class Relation {

        private String source;

        private String target;

        /** 归一后的领域编码，如 PREREQUISITE / CONTAINS / RELATED / FOLLOW_UP。 */
        private String relationType;

        /** 端点是否都能在当前课程中解析到。 */
        private boolean valid;

        /** 课程中是否已存在同向同类型关系。 */
        private boolean duplicate;

        private String note;
    }
}
