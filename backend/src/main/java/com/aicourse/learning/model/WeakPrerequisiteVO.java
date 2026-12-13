package com.aicourse.learning.model;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 薄弱前置知识点归因。
 *
 * <p>只在「当前知识点本身已判弱」且「直接前置知识点也判弱」时返回，用于把
 * 「这个点没掌握」落到图谱里的可解释原因。这里只处理直接 PREREQUISITE 边，
 * 不做多跳推断，也不改写掌握度分数。</p>
 */
@Data
public class WeakPrerequisiteVO {

    /** 前置知识点 ID */
    private Long id;

    /** 前置知识点名称 */
    private String name;

    /** 前置知识点掌握度（0-100） */
    private BigDecimal score;

    /** 前置知识点掌握等级 */
    private String level;
}
