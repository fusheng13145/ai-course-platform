package com.aicourse.assessment.domain;

import com.aicourse.learning.domain.QuestionPracticeServiceImpl;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 答案归一化的<b>唯一实现</b>（判分口径只有这一份）。
 *
 * <p>判分散落在题库练习（{@code QuestionPracticeServiceImpl}）与章节测验
 * （{@code ChapterQuizComponent}）两条链路上，两边必须给出同一个结果，否则
 * 「练习判对、章节测验判错」会成为无法解释的现象。两边共用本工具后，
 * 口径只有这一份。</p>
 *
 * <p>归一化规则：按中英文逗号／分号切分 → 去首尾空白 → 转大写 → 排序 → 以英文逗号连接。
 * 因此 {@code "b,a"}、{@code "A，B"}、{@code "a;B"} 三者等价。</p>
 *
 * <p>本类无状态、纯函数，且不依赖 service／controller／mapper（架构护栏约束）。</p>
 */
public final class AnswerNormalizer {

    private AnswerNormalizer() {
    }

    /** 答案归一化：分隔符切分 + 大写 + 排序（支持中英文逗号／分号）。 */
    public static String normalize(String s) {
        if (s == null) {
            return "";
        }
        return Arrays.stream(s.split("[,，;；]"))
                .map(t -> t.trim().toUpperCase())
                .filter(t -> !t.isEmpty())
                .sorted()
                .collect(Collectors.joining(","));
    }
}
