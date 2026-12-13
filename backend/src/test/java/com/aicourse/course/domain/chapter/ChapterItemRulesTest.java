package com.aicourse.course.domain.chapter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 章节任务点领域规则（V46）：完成阈值、默认任务点、视频识别、题型归一。
 * 这些口径被教师端保存、学生端判完成、对账三处共用，分叉即「教师设 80% 学生 60% 就完成」。
 */
class ChapterItemRulesTest {

    @Test
    @DisplayName("完成阈值-视频取百分比并夹到 [50, 100]，缺省 90")
    void requiredValue_video() {
        assertEquals(90, ChapterItemRules.normalizeRequiredValue("VIDEO", null));
        assertEquals(80, ChapterItemRules.normalizeRequiredValue("VIDEO", 80));
        assertEquals(50, ChapterItemRules.normalizeRequiredValue("VIDEO", 30), "低于下限按 50%");
        assertEquals(100, ChapterItemRules.normalizeRequiredValue("VIDEO", 150), "超过上限按 100%");
    }

    @Test
    @DisplayName("完成阈值-图文 / 文档取停留秒数并夹到 [1, 3600]，缺省 60")
    void requiredValue_pageAndDocument() {
        assertEquals(60, ChapterItemRules.normalizeRequiredValue("PAGE", null));
        assertEquals(60, ChapterItemRules.normalizeRequiredValue("DOCUMENT", null));
        assertEquals(120, ChapterItemRules.normalizeRequiredValue("PAGE", 120));
        assertEquals(1, ChapterItemRules.normalizeRequiredValue("DOCUMENT", 0));
        assertEquals(3600, ChapterItemRules.normalizeRequiredValue("PAGE", 99999));
    }

    @Test
    @DisplayName("完成阈值-章节测验 / 作业以提交为准，恒为 null")
    void requiredValue_submissionBasedIsNull() {
        assertNull(ChapterItemRules.normalizeRequiredValue("QUIZ", 80));
        assertNull(ChapterItemRules.normalizeRequiredValue("ASSIGNMENT", 80));
        assertNull(ChapterItemRules.normalizeRequiredValue(null, 80));
    }

    @Test
    @DisplayName("任务点默认-视频 / 测验 / 作业计入，测验与作业不可关闭")
    void taskPointDefaults() {
        assertTrue(ChapterItemRules.defaultTaskPoint("VIDEO"));
        assertTrue(ChapterItemRules.defaultTaskPoint("QUIZ"));
        assertTrue(ChapterItemRules.defaultTaskPoint("ASSIGNMENT"));
        assertFalse(ChapterItemRules.defaultTaskPoint("PAGE"));
        assertFalse(ChapterItemRules.defaultTaskPoint("DOCUMENT"));
        assertTrue(ChapterItemRules.taskPointForced("QUIZ"));
        assertTrue(ChapterItemRules.taskPointForced("ASSIGNMENT"));
        assertFalse(ChapterItemRules.taskPointForced("VIDEO"), "视频任务点允许教师取消");
    }

    @Test
    @DisplayName("视频识别-按 MIME、类型标记或扩展名，文档与空值不是视频")
    void isVideo() {
        assertTrue(ChapterItemRules.isVideo("video/mp4", null));
        assertTrue(ChapterItemRules.isVideo("video", null));
        assertTrue(ChapterItemRules.isVideo(" VIDEO/MP4 ", null));
        assertTrue(ChapterItemRules.isVideo(null, "讲座.MP4"));
        assertTrue(ChapterItemRules.isVideo(null, "demo.webm"));
        assertTrue(ChapterItemRules.isVideo(null, "clip.mov"));
        assertFalse(ChapterItemRules.isVideo("application/pdf", "讲义.pdf"));
        assertTrue(ChapterItemRules.isVideo("application/octet-stream", "clip.mp4"), "通用类型时看扩展名");
        assertTrue(ChapterItemRules.isVideo("text/plain", "clip.mp4"), "类型没说是视频但扩展名是，仍按视频归入（可播放为准）");
        assertFalse(ChapterItemRules.isVideo(null, "讲义.docx"));
        assertFalse(ChapterItemRules.isVideo(null, "无扩展名"));
        assertFalse(ChapterItemRules.isVideo(null, "以点结尾."));
        assertFalse(ChapterItemRules.isVideo(null, "video.mp4.txt"), "只看最后一个点之后");
        assertFalse(ChapterItemRules.isVideo(null, null));
    }

    @Test
    @DisplayName("题型归一-兼容两套命名，主观题返回 null（章节测验不收）")
    void quizTypeOf() {
        assertEquals(ChapterItemRules.QUIZ_TYPE_SINGLE, ChapterItemRules.quizTypeOf("SINGLE_CHOICE"));
        assertEquals(ChapterItemRules.QUIZ_TYPE_SINGLE, ChapterItemRules.quizTypeOf(" single "));
        assertEquals(ChapterItemRules.QUIZ_TYPE_MULTIPLE, ChapterItemRules.quizTypeOf("MULTIPLE_CHOICE"));
        assertEquals(ChapterItemRules.QUIZ_TYPE_JUDGE, ChapterItemRules.quizTypeOf("TRUE_FALSE"));
        assertEquals(ChapterItemRules.QUIZ_TYPE_JUDGE, ChapterItemRules.quizTypeOf("judge"));
        assertEquals(ChapterItemRules.QUIZ_TYPE_FILL, ChapterItemRules.quizTypeOf("FILL_BLANK"));
        assertNull(ChapterItemRules.quizTypeOf("ESSAY"));
        assertNull(ChapterItemRules.quizTypeOf("SHORT_ANSWER"));
        assertNull(ChapterItemRules.quizTypeOf(null));
    }
}
