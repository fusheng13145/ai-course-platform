package com.aicourse.assessment.model;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 单知识点作答回流统计（L0-04）。
 *
 * <p>只统计已阅卷（GRADED）会话；一道题关联多个知识点时，该题分值分别计入每个知识点，
 * 因此各知识点“满分合计”不可相加当作卷面总分。{@code scoreRate} 为按作答人次加权的得分率，
 * 低于 60 视为薄弱点，仅作教学提示，不自动改成绩、不自动改掌握度。</p>
 */
@Data
public class ExamKnowledgePointStatVO {

    /** 知识点名称（取自题库 Question.knowledgePoints 的逗号分词） */
    private String knowledgePoint;

    /** 该知识点覆盖的不同题目数 */
    private Integer questionCount;

    /** 计入的作答人次（题 × 已阅卷会话） */
    private Integer attemptCount;

    /** 作答人次口径下的满分合计 */
    private BigDecimal totalPoints;

    /** 作答人次口径下的实得合计 */
    private BigDecimal earnedPoints;

    /** 得分率（百分制，1 位小数） */
    private BigDecimal scoreRate;

    /** 是否薄弱点（scoreRate < 60） */
    private Boolean weak;
}
