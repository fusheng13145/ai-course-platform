package com.aicourse.ai.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** AI 场景质量/成本阈值（X-06-5）。 */
@Data
@TableName("ai_scene_thresholds")
public class AiSceneThreshold {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("scene")
    private String scene;

    @TableField("min_success_rate")
    private BigDecimal minSuccessRate;

    @TableField("max_avg_duration_ms")
    private Integer maxAvgDurationMs;

    @TableField("max_fallback_rate")
    private BigDecimal maxFallbackRate;

    @TableField("max_daily_cost")
    private BigDecimal maxDailyCost;

    @TableField("enabled")
    private Integer enabled;

    @TableField("updated_by")
    private Long updatedBy;

    @TableField("created_at")
    private LocalDateTime createdAt;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}