package com.aicourse.enrollment.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 教学班邀请码操作与使用留痕。 */
@TableName("teaching_class_invite_logs")
@Data
public class TeachingClassInviteLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long teachingClassId;
    private String inviteCode;
    /** GENERATE / REVOKE / JOIN */
    private String action;
    private Long operatorId;
    private Long studentId;
    private String ip;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
