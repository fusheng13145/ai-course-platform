package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 章节图文标注实体类
 * 对应数据表：chapter_annotations（V46）
 */
@Data
@TableName("chapter_annotations")
public class ChapterAnnotation {

    /** 标注ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 学生ID */
    private Long studentId;

    /** 课程ID */
    private Long courseId;

    /** 章节ID */
    private Long chapterId;

    /** 标注所在任务点 */
    private Long itemId;

    /** 被标注的原文 */
    private String quote;

    /** 原文前文片段（定位辅助） */
    private String prefix;

    /** 原文后文片段（定位辅助） */
    private String suffix;

    /** 标注批注 */
    private String note;

    /** yellow / green / blue / pink */
    private String color;

    /** 创建时间（自动填充） */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    /** 更新时间（自动填充） */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
