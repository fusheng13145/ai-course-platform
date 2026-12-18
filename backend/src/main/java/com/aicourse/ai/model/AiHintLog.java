package com.aicourse.ai.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 分层提示使用日志（X-05）。 */
@TableName("ai_hint_logs")
@Data
public class AiHintLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    @TableField("course_id")
    private Long courseId;

    private String question;

    /** 1=思路 2=关键步骤 3=完整解析 */
    private Integer level;

    @TableField("created_at")
    private LocalDateTime createdAt;
}