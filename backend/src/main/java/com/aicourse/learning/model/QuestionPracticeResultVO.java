package com.aicourse.learning.model;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 学生题库练习判分结果（P0-A1）。
 * correctAnswer / explanation 只在学生提交答案后返回。
 */
@Schema(description = "学生题库练习判分结果")
public class QuestionPracticeResultVO {

    @Schema(description = "题目ID", example = "101")
    private Long questionId;

    @Schema(description = "是否答对", example = "true")
    private boolean correct;

    @Schema(description = "正确答案（已转为纯文本，如 A 或 A,B）", example = "A")
    private String correctAnswer;

    @Schema(description = "题目解析", example = "Java 的基本数据类型包括 int 等。")
    private String explanation;

    @Schema(description = "本次练习绑定的知识点ID；未指定时为空", example = "7100045")
    private Long knowledgePointId;

    @Schema(description = "提交后重新计算的知识点最新掌握度；仅学生指定知识点时返回")
    private MasteryVO mastery;

    @Schema(description = "提交前该知识点的掌握度快照；仅学生指定知识点时返回")
    private MasteryVO previousMastery;

    @Schema(description = "本次练习带来的掌握度变化（提交后减提交前，分值 0-100）；任一侧无分数时为空")
    private java.math.BigDecimal masteryDelta;

    @Schema(description = "再测结论：BASELINE/IMPROVED/DECLINED/UNCHANGED/UNKNOWN")
    private String retestOutcome;

    public QuestionPracticeResultVO() {
    }

    public QuestionPracticeResultVO(Long questionId, boolean correct, String correctAnswer, String explanation) {
        this.questionId = questionId;
        this.correct = correct;
        this.correctAnswer = correctAnswer;
        this.explanation = explanation;
    }

    public Long getQuestionId() {
        return questionId;
    }

    public void setQuestionId(Long questionId) {
        this.questionId = questionId;
    }

    public boolean isCorrect() {
        return correct;
    }

    public void setCorrect(boolean correct) {
        this.correct = correct;
    }

    public String getCorrectAnswer() {
        return correctAnswer;
    }

    public void setCorrectAnswer(String correctAnswer) {
        this.correctAnswer = correctAnswer;
    }

    public String getExplanation() {
        return explanation;
    }

    public void setExplanation(String explanation) {
        this.explanation = explanation;
    }

    public Long getKnowledgePointId() {
        return knowledgePointId;
    }

    public void setKnowledgePointId(Long knowledgePointId) {
        this.knowledgePointId = knowledgePointId;
    }

    public MasteryVO getMastery() {
        return mastery;
    }

    public void setMastery(MasteryVO mastery) {
        this.mastery = mastery;
    }

    public MasteryVO getPreviousMastery() {
        return previousMastery;
    }

    public void setPreviousMastery(MasteryVO previousMastery) {
        this.previousMastery = previousMastery;
    }

    public java.math.BigDecimal getMasteryDelta() {
        return masteryDelta;
    }

    public void setMasteryDelta(java.math.BigDecimal masteryDelta) {
        this.masteryDelta = masteryDelta;
    }

    public String getRetestOutcome() {
        return retestOutcome;
    }

    public void setRetestOutcome(String retestOutcome) {
        this.retestOutcome = retestOutcome;
    }
}
