package com.aicourse.assessment.model;

import lombok.Data;

import java.util.List;

/**
 * 试卷知识点学情回流（L0-04）。
 *
 * <p>数据源固定为已阅卷会话的 {@code question_scores} 与题库题目的知识点标签；
 * 未作答、未阅卷、无知识点标签的题目都不计入，且结果中显式给出未计入题数，
 * 避免把“没有数据”误读成“学生已掌握”。</p>
 */
@Data
public class ExamKnowledgeAnalysisVO {

    private Long paperId;

    private String paperTitle;

    /** 已阅卷会话数（回流分母） */
    private Integer gradedSessionCount;

    /** 卷面题目总数 */
    private Integer questionCount;

    /** 未标注知识点的题目数（这些题不进入回流） */
    private Integer unmappedQuestionCount;

    /** 逐知识点统计，按得分率升序（薄弱点在前） */
    private List<ExamKnowledgePointStatVO> knowledgePoints;
}
