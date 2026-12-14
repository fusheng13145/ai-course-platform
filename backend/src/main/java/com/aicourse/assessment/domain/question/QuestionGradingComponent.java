package com.aicourse.assessment.domain.question;

import com.aicourse.assessment.domain.AnswerNormalizer;
import com.aicourse.shared.persistence.JsonColumnNormalizer;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * 客观题答案判定的共享组件。
 *
 * <p>判分口径此前只存在于 {@code ChapterQuizComponent}（章节测验），作业题目化需要同一套口径
 * ——若各自实现一份，答案归一规则迟早分叉（判断题中英文写法、多选分隔符、大小写）。
 * 故把「答案归一 + 比较」收敛到此，章节测验与作业判题共用。</p>
 *
 * <p>口径：答案先经 {@link JsonColumnNormalizer#toPlainAnswer} 把 JSON 数组转成纯文本
 * （多选用 {@code ,} 连接），再按分隔符切分、大写、排序后比较；判断题额外归一
 * 「对 / 正确 / T / true」这类写法。</p>
 */
@Component
public class QuestionGradingComponent {

    /**
     * 判定学生答案是否与标准答案一致。
     *
     * @param correctAnswer 标准答案（可为 JSON 数组或裸文本）
     * @param studentAnswer  学生作答
     * @return 一致为 true；任一方为空一律 false（空答不是「对」）
     */
    public boolean sameAnswer(String correctAnswer, String studentAnswer) {
        String expected = correctAnswer == null ? "" : correctAnswer.trim();
        String actual = studentAnswer == null ? "" : studentAnswer.trim();
        if (expected.isEmpty() || actual.isEmpty()) {
            return false;
        }
        if (isBooleanKey(expected)) {
            return boolToken(expected).equals(boolToken(actual));
        }
        return AnswerNormalizer.normalize(expected).equals(AnswerNormalizer.normalize(actual));
    }

    /**
     * 取标准答案的纯文本形态（JSON 数组 → {@code ,} 连接）。
     *
     * @param correctAnswer 标准答案原文
     * @return 纯文本答案；无值时返回空串
     */
    public String plainCorrectAnswer(String correctAnswer) {
        return JsonColumnNormalizer.toPlainAnswer(correctAnswer);
    }

    /** 判断题：标准答案归一后是否为 TRUE / FALSE。 */
    private boolean isBooleanKey(String answer) {
        String token = boolToken(answer);
        return "TRUE".equals(token) || "FALSE".equals(token);
    }

    /** 判断题写法归一：中文/符号/数字写法统一为 TRUE / FALSE。 */
    private String boolToken(String answer) {
        String value = answer.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "TRUE", "T", "对", "正确", "√", "是", "1", "RIGHT", "Y" -> "TRUE";
            case "FALSE", "F", "错", "错误", "×", "否", "0", "WRONG", "N" -> "FALSE";
            default -> value;
        };
    }
}
