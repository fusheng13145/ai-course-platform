package com.aicourse.learning.api.dto;

import lombok.Data;

/** 推荐动作事件上报（X-04）。 */
@Data
public class RecommendationEventDTO {
    private Long courseId;
    private String actionKey;
    private String actionType;
    private Long targetId;
    /** VIEW / CLICK / COMPLETE */
    private String eventType;
}