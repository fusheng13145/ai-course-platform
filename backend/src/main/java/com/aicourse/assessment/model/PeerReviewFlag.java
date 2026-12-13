package com.aicourse.assessment.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 互评质量异常（L0-05）：偏离、评语过短、评价过快。仅提示，不自动作废。 */
@TableName("peer_review_flags")
@Data
public class PeerReviewFlag {

    public static final String DEVIATION = "DEVIATION";
    public static final String TOO_SHORT = "TOO_SHORT";
    public static final String TOO_FAST = "TOO_FAST";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long assignmentId;

    private String flagType;

    private String detail;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
