package com.aicourse.assessment.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 分组任务提交（V61）：一个课程分组对一份任务只有一条记录。 */
@TableName("group_task_submissions")
@Data
public class GroupTaskSubmission {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private Long courseId;

    private Long groupId;

    private String content;

    /** DRAFT / SUBMITTED / GRADED */
    private String status;

    private BigDecimal score;

    private String feedback;

    private Long submittedBy;

    private LocalDateTime submittedAt;

    private Long gradedBy;

    private LocalDateTime gradedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
