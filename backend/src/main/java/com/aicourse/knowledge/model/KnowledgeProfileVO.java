package com.aicourse.knowledge.model;

import com.aicourse.learning.model.WrongQuestionGroupVO;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 错题知识点画像条目。
 *
 * <p>与 {@link WrongQuestionGroupVO}（按知识点列错题）互补：这里只给聚合读数，
 * 用「错题数 / 已掌握 / 掌握率 / 薄弱级别」回答「我最差的知识点是哪几个」，
 * 不携带题目明细，避免画像页把整本错题本拉进浏览器。</p>
 */
@Data
public class KnowledgeProfileVO {

    /** 知识点ID；题库未打标签或名称匹配不到时为 null */
    private Long knowledgePointId;

    /** 知识点名称 */
    private String knowledgePointName;

    /** 该知识点关联的错题数（一道题可关联多个知识点，故各组之和可能大于错题总数） */
    private long totalCount;

    /** 其中已标记掌握的题数 */
    private long masteredCount;

    /** 待掌握题数 */
    private long unmasteredCount;

    /** 掌握率（0–100，保留 1 位小数） */
    private double masteryRate;

    /** 最近一次答错时间 */
    private LocalDateTime lastWrongAt;

    /** 薄弱级别：WEAK（掌握率 < 50）/ ATTENTION（50–79.9）/ GOOD（≥ 80） */
    private String level;
}
