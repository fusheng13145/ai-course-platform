package com.aicourse.knowledge.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识点 ↔ 课程资源显式挂接。
 *
 * <p>与 {@code resources.chapter_id} 的章节归属并存：章节归属回答“资源属于哪一章”，
 * 本表回答“教师确认这个资源讲哪个知识点”。同一知识点可挂多个资源，同一资源也可
 * 服务多个知识点。</p>
 */
@TableName("knowledge_point_resources")
@Data
public class KnowledgePointResource {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 知识点ID（knowledge_points.id） */
    private Long knowledgePointId;

    /** 资源ID（resources.id） */
    private Long resourceId;

    /** 绑定教师ID（users.id） */
    private Long createdBy;

    /** 绑定时间 */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
