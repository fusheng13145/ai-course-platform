package com.aicourse.assessment.model;

import java.util.List;

/**
 * 题目引用面（L1-07）：一题被哪些作业 / 章节测验 / 试卷引用。
 *
 * <p>引用**不建副本表**，直接从三类真实来源派生（{@code exam_questions}、
 * {@code tasks.question_ids}、{@code chapter_items.question_ids}），
 * 因此永远与真实编排一致，不存在第四份需要同步的清单。</p>
 */
public record QuestionUsagesVO(long total,
                               long taskCount,
                               long chapterQuizCount,
                               long examPaperCount,
                               List<Item> items) {

    public static final String SOURCE_TASK = "TASK";
    public static final String SOURCE_CHAPTER_QUIZ = "CHAPTER_QUIZ";
    public static final String SOURCE_EXAM_PAPER = "EXAM_PAPER";

    /** 一条引用：来源类型 + 来源ID + 标题 + 课程 + 一句状态描述。 */
    public record Item(String sourceType,
                       Long sourceId,
                       String sourceTitle,
                       Long courseId,
                       String courseName,
                       String detail) {
    }
}
