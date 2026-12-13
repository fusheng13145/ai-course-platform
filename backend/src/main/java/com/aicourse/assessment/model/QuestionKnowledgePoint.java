package com.aicourse.assessment.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 题目 ↔ 知识点显式绑定。
 *
 * <p>与 {@code questions.knowledge_points} 的名称 JSON 列并存：名称列回答“历史标签写了什么”，
 * 本表回答“这道题确实考哪个知识点”。读路径优先本表，只有本表没有记录时才回退名称匹配。</p>
 */
@TableName("question_knowledge_points")
@Data
public class QuestionKnowledgePoint {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 题目ID（questions.id） */
    private Long questionId;

    /** 知识点ID（knowledge_points.id） */
    private Long knowledgePointId;

    /** 显式绑定教师ID（users.id）；迁移回填为空 */
    private Long createdBy;

    /** 绑定时间 */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
