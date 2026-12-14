package com.aicourse.assessment.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 答案归一化工具单测。
 * 归一化口径是判分（题库练习 + 章节测验）的共同前提，改动必须两处同时生效。
 */
@DisplayName("答案归一化工具")
class AnswerNormalizerTest {

    @Test
    @DisplayName("大小写、空白与分隔符差异一律等价")
    void normalize_unifiesVariants() {
        assertEquals(AnswerNormalizer.normalize("b,a"), AnswerNormalizer.normalize("A，B"));
        assertEquals(AnswerNormalizer.normalize("a;B"), AnswerNormalizer.normalize("B,A"));
        assertEquals("A,B", AnswerNormalizer.normalize(" b , a "));
    }

    @Test
    @DisplayName("空值与空片段被丢弃，不产生多余的逗号")
    void normalize_dropsEmpty() {
        assertEquals("", AnswerNormalizer.normalize(null));
        assertEquals("", AnswerNormalizer.normalize("   "));
        assertEquals("A", AnswerNormalizer.normalize("A,,;"));
    }

    @Test
    @DisplayName("多选答案按集合比较：顺序不影响结果")
    void normalize_isOrderInsensitive() {
        assertEquals(AnswerNormalizer.normalize("A,C,B"), AnswerNormalizer.normalize("B,A,C"));
        assertEquals("A,B,C", AnswerNormalizer.normalize("c,b,a"));
    }
}
