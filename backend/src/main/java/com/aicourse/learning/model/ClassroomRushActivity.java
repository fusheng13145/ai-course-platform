package com.aicourse.learning.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 课堂抢答活动实体。对应数据表：classroom_rush_activities（V54）。
 *
 * <p>只记录活动与首个抢答成功的学生：抢答的本质是「谁先」，失败者的点击不改变业务状态，
 * 因此不建响应明细表，避免为每次点击写一行无消费方的流水。</p>
 */
@Data
@TableName("classroom_rush_activities")
public class ClassroomRushActivity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long creatorId;

    private String question;

    /** 状态：OPEN / CLOSED */
    private String status;

    /** 抢答成功的学生ID；null 表示尚无人抢到 */
    private Long winnerId;

    private LocalDateTime winnerAt;

    private LocalDateTime createdAt;

    private LocalDateTime closedAt;

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_CLOSED = "CLOSED";
}
