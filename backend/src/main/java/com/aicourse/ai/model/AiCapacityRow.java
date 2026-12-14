package com.aicourse.ai.model;

import lombok.Data;

/**
 * 容量看板的当日聚合读数（数据源 {@code ai_call_logs}）。
 */
@Data
public class AiCapacityRow {
    private Long calls;
    private Long tokens;
    private Long activeUsers;
    private Long successCalls;
    private Long avgDurationMs;
    private Long maxDurationMs;
}