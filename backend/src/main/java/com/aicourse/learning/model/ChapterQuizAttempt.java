package com.aicourse.learning.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 章节测验作答实体类
 * 对应数据表：chapter_quiz_attempts（V46）
 */
@Data
@TableName("chapter_quiz_attempts")
public class ChapterQuizAttempt {

    /** 作答ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 章节测验任务点ID */
    private Long itemId;

    /** 课程ID */
    private Long courseId;

    /** 章节ID */
    private Long chapterId;

    /** 学生ID */
    private Long studentId;

    /** 第几次作答 */
    private Integer attemptNo;

    /** 学生答案 {questionId: "A" | "A,B"}（JSON 字符串） */
    private String answers;

    /** 判分明细 [{questionId, studentAnswer, correctAnswer, correct, score}]（JSON 字符串） */
    private String result;

    /** 本次得分 */
    private BigDecimal totalScore;

    /** 满分 */
    private BigDecimal fullScore;

    /** 答对题数 */
    private Integer correctCount;

    /** 题目总数 */
    private Integer questionCount;

    /** 作答用时（秒） */
    private Integer timeSpent;

    /** 提交时间 */
    private LocalDateTime submittedAt;
}
