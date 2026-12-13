package com.aicourse.communication.model;

import com.aicourse.assessment.model.Question;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 干预加练题目出参（L1-11）。
 *
 * <p>刻意不返回 {@code correctAnswers} / {@code explanation}：学生作答前不能看到答案，
 * 判分仍走 {@code /question-practice/check}。</p>
 */
@Data
public class InterventionPracticeQuestionVO {

    private Long id;

    private String type;

    private String content;

    private String options;

    private String difficulty;

    private BigDecimal score;

    private String knowledgePoints;

    public static InterventionPracticeQuestionVO from(Question question) {
        if (question == null) {
            return null;
        }
        InterventionPracticeQuestionVO vo = new InterventionPracticeQuestionVO();
        vo.setId(question.getId());
        vo.setType(question.getType());
        vo.setContent(question.getContent());
        vo.setOptions(question.getOptions());
        vo.setDifficulty(question.getDifficulty());
        vo.setScore(question.getScore());
        vo.setKnowledgePoints(question.getKnowledgePoints());
        return vo;
    }

    public static List<InterventionPracticeQuestionVO> from(List<Question> questions) {
        return questions == null ? List.of() : questions.stream().map(InterventionPracticeQuestionVO::from).toList();
    }
}
