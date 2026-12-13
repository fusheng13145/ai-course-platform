package com.aicourse.assessment.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 任务自评/互评配置（L0-05）：默认关闭，教师显式启用并配置权重。 */
@TableName("peer_review_configs")
@Data
public class PeerReviewConfig {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private Boolean enabled;

    @TableField("self_weight")
    private BigDecimal selfWeight;

    @TableField("peer_weight")
    private BigDecimal peerWeight;

    private Integer reviewerCount;

    private Boolean anonymous;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
