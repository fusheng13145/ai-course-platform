package com.aicourse.learning.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 随堂练习活动（L1-05）：对应 classroom_quiz_activities（V70）。
 *
 * <p>活动创建即开放，教师手动关闭；只有 {@link #STATUS_CLOSED} 的活动才进入成绩方案
 * {@code CLASSROOM_QUIZ} 来源，避免进行中的作答把总评提前改掉。</p>
 */
@Data
@TableName("classroom_quiz_activities")
public class ClassroomQuizActivity {

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_CLOSED = "CLOSED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long teacherId;

    private String title;

    /** 题目ID JSON 数组，顺序即展示顺序 */
    private String questionIds;

    /** 限时（秒） */
    private Integer timeLimitSeconds;

    private String status;

    private LocalDateTime startedAt;

    private LocalDateTime closedAt;

    private LocalDateTime createdAt;
}
