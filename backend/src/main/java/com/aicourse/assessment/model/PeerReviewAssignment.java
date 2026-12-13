package com.aicourse.assessment.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 自评/互评分派与评价记录（L0-05）：一份提交 × 一个评价人唯一。 */
@TableName("peer_review_assignments")
@Data
public class PeerReviewAssignment {

    public static final String PENDING = "PENDING";
    public static final String SUBMITTED = "SUBMITTED";
    public static final String VOIDED = "VOIDED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private Long submissionId;

    private Long reviewerId;

    private Long submitterId;

    @TableField("is_self")
    private Boolean isSelf;

    private String status;

    private BigDecimal score;

    private String comment;

    private Integer timeSpentSeconds;

    private LocalDateTime submittedAt;

    private String voidReason;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
