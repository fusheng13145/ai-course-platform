package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程负责人移交流水（V80 / SC-09）。
 *
 * <p>只增不改：每次 {@code POST /courses/{id}/handover} 追加一行，记录移交前后负责人、
 * 原因、随移交的教学班数量与操作人。课程行上的 {@code courses.teacher_id} 是当前快照，
 * 本表是可追溯的历史。</p>
 */
@TableName("course_handover_records")
@Data
public class CourseHandoverRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 课程ID */
    private Long courseId;

    /** 移交前负责人 */
    private Long fromTeacherId;

    /** 移交后负责人 */
    private Long toTeacherId;

    /** 移交原因 */
    private String reason;

    /** 随移交给新负责人的教学班数量（原负责人任主讲的教学班） */
    private Integer transferredClasses;

    /** 操作人（负责人本人或管理员） */
    private Long operatorId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}