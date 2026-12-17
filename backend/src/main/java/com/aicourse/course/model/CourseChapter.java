package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 课程章节实体类
 * 对应数据表：course_chapters
 */
@TableName("course_chapters")
@Data
public class CourseChapter {

    /**
     * 主键ID
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 课程ID
     */
    private Long courseId;

    /**
     * 父章节ID（0表示一级章节）
     */
    private Long parentId;

    /**
     * 章节标题
     */
    @NotBlank(message = "章节标题不能为空")
    private String title;

    /**
     * 章节内容
     */
    private String content;

    /**
     * 排序序号
     */
    private Integer orderIndex;

    /**
     * 时长（单位：分钟）
     */
    private Integer duration;

    /**
     * 是否发布
     */
    @TableField("is_published")
    private Boolean isPublished;

    /**
     * 顺序解锁下本章是否免锁（L0-03，V64）。默认 false。
     */
    @TableField("unlock_exempt")
    private Boolean unlockExempt;

    /**
     * 章节解锁方式（V83 L2-01）：OPEN / SEQUENTIAL / MASTERY；为空时回退课程级
     * {@code sequential_unlock}（开→SEQUENTIAL，关→OPEN）。
     */
    @TableField("unlock_mode")
    private String unlockMode;

    /**
     * MASTERY 模式的掌握度阈值（0–100，V83 L2-01）；为空时按 60。
     */
    @TableField("unlock_threshold")
    private BigDecimal unlockThreshold;

    /**
     * 创建时间（自动填充）
     */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    /**
     * 更新时间（自动填充）
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    public void setIsPublished(Boolean published) {
        isPublished = published;
    }

}