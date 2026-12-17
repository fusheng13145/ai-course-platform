package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程协作者（V80 / SC-09）。
 *
 * <p>协作者只获得「可编辑该课程内容」的授权（章节、资源、任务、题库、图谱语料等走
 * {@code CourseAccessControl.assertCanManageCourse} 的门面），不获得负责人专属治理权：
 * 移交、删除、结课/撤销、启停、重新提交、审批流水、教学班名单与成绩仍只归负责人（或管理员）。</p>
 */
@TableName("course_collaborators")
@Data
public class CourseCollaborator {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 课程ID */
    private Long courseId;

    /** 协作者用户ID（仅教师账号） */
    private Long userId;

    /** 授予人（课程负责人/管理员） */
    private Long grantedBy;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}