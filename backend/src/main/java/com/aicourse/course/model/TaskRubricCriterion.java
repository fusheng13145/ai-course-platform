package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 任务评分量规分项（L0-05）。
 * 同一任务的各分项满分之和必须等于任务满分，保证总分口径唯一。
 */
@Data
@TableName("task_rubric_criteria")
public class TaskRubricCriterion {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private String name;

    private String description;

    private BigDecimal maxScore;

    private Integer sortOrder;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
