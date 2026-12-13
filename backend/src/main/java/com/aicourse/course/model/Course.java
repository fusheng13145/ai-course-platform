package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 课程实体类
 * 对应数据表：courses
 */
@TableName("courses")
@Data
public class Course {

    /**
     * 主键ID
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 课程名称
     */
    private String name;

    /**
     * 课程编号
     */
    private String code;

    /**
     * 课程描述
     */
    private String description;

    /**
     * 学分
     */
    private BigDecimal credits;

    /**
     * 授课教师ID
     */
    private Long teacherId;

    /**
     * 所属学院ID（V13 起由课程负责人学院回填，未回填时回退教师学院）
     */
    private Long collegeId;

    /**
     * 学期
     */
    private String semester;

    /**
     * 学年
     */
    private Integer year;

    /**
     * 课程状态
     */
    private String status;

    /**
     * 审核状态
     */
    private String approvalStatus;

    /**
     * 选课类型
     */
    private String enrollmentType;

    /**
     * 最大选课人数
     */
    private Integer maxStudents;

    /**
     * 是否启用
     */
    @TableField("is_active")
    private Boolean isActive;

    /**
     * 课程分类
     */
    private String category;

    /**
     * 难度等级
     */
    private String difficulty;

    /**
     * 课程价格
     */
    private BigDecimal price;

    /**
     * 课程标签
     */
    private String tags;

    /**
     * 开课时间
     */
    private LocalDateTime startDate;

    /**
     * 结课时间
     */
    private LocalDateTime endDate;

    /**
     * 封面图片地址
     */
    private String coverImage;

    /**
     * 审核时间
     */
    private LocalDateTime approvalTime;

    /**
     * 审核人ID
     */
    private Long approvedBy;

    /**
     * 审核意见
     */
    private String approvalComment;

    /**
     * 课程大纲链接
     */
    private String syllabusUrl;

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

    /**
     * 所属学期（4A，V17）：课程编号在学期内唯一的前提字段。
     * 创建时由 {@code CourseServiceImpl} 解析为当前 ACTIVE 学期；V17 回填后收紧 NOT NULL。
     */
    private Long semesterId;

    /**
     * 学生题库刷题开关（P0-A1，V23）。
     * 默认关闭；教师可在课程设置中开放，学生课程「刷题」页签只在开启后可用。
     */
    @TableField("question_practice_enabled")
    private Boolean questionPracticeEnabled;

    /**
     * 章节顺序解锁开关（L0-03，V64）。
     * 默认关闭；开启后同一父章节下的后续章节需前一章节任务点全部完成才可进入。
     */
    @TableField("sequential_unlock")
    private Boolean sequentialUnlock;

    /**
     * 图谱先修约束模式（L0-03，V71）：OFF / WARN / LOCK。
     * 默认 WARN，只在学生查看知识点时提示未掌握的先修，不阻断学习。
     */
    @TableField("prerequisite_mode")
    private String prerequisiteMode;

    /**
     * 课程库定义ID（V28）：courses 是开课任务，定义层只保存跨学期稳定的课程身份。
     */
    private Long definitionId;

    /**
     * 计划教学班数（V28）：审批通过后按此生成教学班占位。
     */
    private Integer plannedSections;

    /**
     * 结课/归档时间（V28）。
     */
    private LocalDateTime completedAt;

    public void setIsActive(Boolean active) {
        isActive = active;
    }

}