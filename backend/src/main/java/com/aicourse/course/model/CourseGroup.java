package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程固定分组（V60）。
 *
 * <p>PBL/协作学习的基础数据：教师先建组、再把课程在读学生分进组；当前版本只做固定分组，
 * 不含学生自选、组长建组、随机分组任务与组间互评。</p>
 */
@TableName("course_groups")
@Data
public class CourseGroup {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private String name;

    private Integer sortOrder;

    private Long createdBy;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
