package com.aicourse.communication.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 讨论举报（阶段 2-④）：用户举报 → 管理审核队列。 */
@Data
@TableName("discussion_reports")
public class DiscussionReport {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RESOLVED = "RESOLVED";
    public static final String STATUS_DISMISSED = "DISMISSED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long postId;
    private Long topicId;
    private Long reporterId;
    private String reason;
    private String status;
    private Long handledBy;
    private LocalDateTime handledAt;
    private String resolution;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
