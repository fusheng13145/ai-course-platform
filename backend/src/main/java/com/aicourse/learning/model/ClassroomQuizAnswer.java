package com.aicourse.learning.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 随堂练习作答（L1-05）：对应 classroom_quiz_answers（V70）。
 *
 * <p>同一活动每人只保留一条作答，提交后不可改答；{@code result} 是逐题判分快照，
 * 供关闭后回看，不在读取时重新判分，避免题库答案后续修改改变历史结果。</p>
 */
@Data
@TableName("classroom_quiz_answers")
public class ClassroomQuizAnswer {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long activityId;

    private Long studentId;

    /** 作答 JSON：questionId -> answer */
    private String answers;

    /** 逐题判分结果 JSON */
    private String result;

    private BigDecimal score;

    private BigDecimal fullScore;

    private Integer correctCount;

    private Integer questionCount;

    private LocalDateTime submittedAt;
}
