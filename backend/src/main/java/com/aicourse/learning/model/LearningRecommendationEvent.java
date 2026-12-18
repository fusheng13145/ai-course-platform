package com.aicourse.learning.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 推荐动作事件（X-04）：按学生+动作键+事件类型幂等记录。 */
@TableName("learning_recommendation_events")
@Data
public class LearningRecommendationEvent {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    private Long courseId;
    private String actionKey;
    private String actionType;
    private Long targetId;
    /** VIEW / CLICK / COMPLETE */
    private String eventType;
    private String dedupKey;
    private BigDecimal overallMastery;
    private LocalDateTime createdAt;
}