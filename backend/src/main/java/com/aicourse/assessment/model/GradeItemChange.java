package com.aicourse.assessment.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 成绩手动调整留痕实体。对应数据表：grade_item_changes（V53）。
 * 只由教师手工录入/改分产生；自动汇总改分不写本表。
 */
@Data
@TableName("grade_item_changes")
public class GradeItemChange {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long itemId;

    private Long policyId;

    private Long courseId;

    private Long studentId;

    private String componentKey;

    /** 调整前分数；首次录入为 null */
    private BigDecimal oldScore;

    /** 调整后分数 */
    private BigDecimal newScore;

    private Long operatorId;

    private String reason;

    private LocalDateTime createdAt;
}
