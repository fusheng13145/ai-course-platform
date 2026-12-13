package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程分组学生（V60）。course_id 为冗余列，用于「同课程一个学生只进一个组」的唯一约束。
 */
@TableName("course_group_members")
@Data
public class CourseGroupMember {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long groupId;

    private Long courseId;

    private Long studentId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
