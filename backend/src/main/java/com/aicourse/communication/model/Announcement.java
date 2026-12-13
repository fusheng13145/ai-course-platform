package com.aicourse.communication.model;

import lombok.Data;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;

/**
 * 公告实体（B-12／P-08 WP8，V16）。
 * <p>
 * 三种投放目标互斥（发布时必须且只能指定一个）：课程（教师）、教学班（教师/主讲）、
 * 行政班（班主任）。发布后按受众<b>扇出</b>到 {@code notifications}（category=ANNOUNCEMENT），
 * 用户收件箱继续走既有通知通道；本表是公告的事实源，历史站内信不迁移、不伪造成公告
 * （拆包方案 WP8「不做」条款）。
 */
@TableName("announcements")
@Data
public class Announcement {

    /** 主键ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 课程公告目标（与 teachingClassId / adminClassId 互斥） */
    private Long courseId;

    /** 教学班公告目标（与 courseId / adminClassId 互斥） */
    private Long teachingClassId;

    /** 行政班公告目标（与 courseId / teachingClassId 互斥，班主任发布） */
    private Long adminClassId;

    /** 关联业务类型（L1-09）：TASK / EXAM / RESOURCE，可空 */
    private String relatedType;

    /** 关联业务ID；与 relatedType 同时为空或同时有值 */
    private Long relatedId;

    /** 公告标题 */
    private String title;

    /** 公告正文 */
    private String content;

    /** 发布人ID */
    private Long publisherId;

    /** 发布人角色（TEACHER / ADVISOR / ADMIN） */
    private String publisherRole;

    /** 发布状态：PUBLISHED-已发布；SCHEDULED-待定时发布；WITHDRAWN-已撤回。 */
    private String status;

    /** 是否置顶：置顶公告在可见列表与治理列表中优先展示。 */
    private Boolean pinned;

    /** 生效的发布时间（立即发布=创建时间；定时发布=计划时间）。 */
    private LocalDateTime publishAt;

    /** 最近一次内容编辑人（发布人/管理员）。 */
    private Long updatedBy;

    /** 撤回时间与操作人；撤回后非管理员不可见。 */
    private LocalDateTime withdrawnAt;
    private Long withdrawnBy;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    // ===================== 常量 =====================
    public static final String ROLE_TEACHER = "TEACHER";
    public static final String ROLE_ADVISOR = "ADVISOR";
    public static final String ROLE_ADMIN = "ADMIN";

    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_SCHEDULED = "SCHEDULED";
    public static final String STATUS_WITHDRAWN = "WITHDRAWN";
}
