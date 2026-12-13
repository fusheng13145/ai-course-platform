package com.aicourse.knowledge.api.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识图谱概览统计 VO。
 * <p>
 * 由 {@code KnowledgeController.overview}（GET /api/knowledge/overview）产出：
 * 知识点总数、关系总数、核心知识点数、覆盖度与课程过滤维度。字段名与历史 Map 返回保持一致，
 * 前端消费无需改动（2026-08-30 由 Map 裸返回收敛为结构化出参）。
 * snapshotVersion/generatedAt 为阶段 3 新增的数据集标识，旧前端可安全忽略。
 * </p>
 */
@Data
public class KnowledgeOverviewVO {

    /** 知识点总数（courseId 为空时为全平台口径） */
    private Long totalPoints;

    /** 关系总数（两端均落在统计口径的知识点集合内） */
    private Long totalRelations;

    /** 核心知识点数（重要度 ≥ 8） */
    private Long corePoints;

    /** 覆盖度：至少被一条关系覆盖的知识点占比（0-1 小数） */
    private Double coverageRate;

    /** 课程过滤维度（可空：全平台口径） */
    private Long courseId;

    private String snapshotVersion;
    private LocalDateTime generatedAt;

    public KnowledgeOverviewVO() {
    }

    public KnowledgeOverviewVO(Long totalPoints, Long totalRelations, Long corePoints,
                               Double coverageRate, Long courseId) {
        this.totalPoints = totalPoints;
        this.totalRelations = totalRelations;
        this.corePoints = corePoints;
        this.coverageRate = coverageRate;
        this.courseId = courseId;
    }

    public KnowledgeOverviewVO(Long totalPoints, Long totalRelations, Long corePoints,
                               Double coverageRate, Long courseId,
                               String snapshotVersion, LocalDateTime generatedAt) {
        this(totalPoints, totalRelations, corePoints, coverageRate, courseId);
        this.snapshotVersion = snapshotVersion;
        this.generatedAt = generatedAt;
    }
}
