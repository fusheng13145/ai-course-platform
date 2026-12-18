package com.aicourse.ai.model;

import lombok.Data;

/** 场景阈值评估用：某场景在时间窗内“纯客户端取消”的请求数（trace 级）。 */
@Data
public class AiSceneCancelledRow {

    private String scene;
    private Long cancelledCalls;
}