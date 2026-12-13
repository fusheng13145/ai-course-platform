package com.aicourse.communication.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 学情干预记录（L1-11）：对应数据表 intervention_records（V69）。
 *
 * <p>一次干预只记「谁在什么时候对哪个风险学生做了什么、何时复核、结论是什么」，
 * 风险等级与风险分是发起时快照，不随后续学情变化回写。</p>
 */
@Data
@TableName("intervention_records")
public class InterventionRecord {

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_CLOSED = "CLOSED";

    public static final String ACTION_NOTICE = "NOTICE";
    public static final String ACTION_MEETING = "MEETING";
    public static final String ACTION_PRACTICE = "PRACTICE";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long studentId;

    /** HIGH / MID / LOW */
    private String riskLevel;

    private Integer riskScore;

    /** NOTICE / MEETING / PRACTICE */
    private String actionType;

    private String note;

    /** OPEN / CLOSED */
    private String status;

    private LocalDateTime followUpAt;

    /** 加练题目 ID，逗号分隔；仅 PRACTICE 有值。 */
    private String practiceQuestionIds;

    private Long createdBy;

    private LocalDateTime closedAt;

    private String conclusion;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
