package com.aicourse.assessment.model.command;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 自动组卷请求参数
 */
@Data
public class AutoComposeDTO {

    private Long courseId;

    /**
     * 组卷范围：COURSE（整门课程，默认）/ CHAPTER（按章节知识点优先）。
     * CHAPTER 时必须同时传 chapterId；知识点名称由服务端从章节映射解析。
     */
    private String scope;

    /** 章节 ID（scope=CHAPTER 时生效；必须属于 courseId） */
    private Long chapterId;

    private String title;
    private String description;
    private BigDecimal totalScore;
    private Integer duration;
    private String status;
    private Integer questionCount;
    private Boolean shuffleQuestions;
    private Boolean shuffleOptions;
    private Boolean showScore;
    private Boolean showCorrectAnswer;
    private Integer maxAttempts;
    private Integer timeLimit;
    private Boolean allowReview;

    /**
     * 组卷规则: {"SINGLE_CHOICE": 10, "MULTIPLE_CHOICE": 5, "TRUE_FALSE": 5, "SHORT_ANSWER": 3}
     */
    private Map<String, Integer> typeRules;

    /**
     * 难度分布: {"EASY": 30, "MEDIUM": 50, "HARD": 20} 百分比
     */
    private Map<String, Integer> difficultyRatio;

    /**
     * 分值规则: {"SINGLE_CHOICE": 2, "MULTIPLE_CHOICE": 3, "TRUE_FALSE": 1, "SHORT_ANSWER": 10}
     */
    private Map<String, BigDecimal> scoreRules;

    /**
     * 指定覆盖的知识点名称列表（可选）。
     * 不传则从题库中随机选题；传入后优先选择标记为这些知识点的题目，确保试卷知识点覆盖度。
     */
    private List<String> knowledgePointNames;

    /** 试卷题目最低区分度（可选；如 0.3，仅保留 discrimination >= 阈值的题目，无统计值的题不入选） */
    private BigDecimal minDiscrimination;

    // Getters and Setters

}
