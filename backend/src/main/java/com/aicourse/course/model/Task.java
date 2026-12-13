package com.aicourse.course.model;

import lombok.Data;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 作业任务实体类
 * 对应数据表：tasks
 */
@TableName("tasks")
@Data
public class Task {

    /**
     * 主键ID
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 作业标题
     */
    private String title;

    /**
     * 作业描述
     */
    private String description;

    /**
     * 作业类型
     */
    private String taskType;

    /**
     * 所属课程ID
     */
    private Long courseId;

    /**
     * 创建人ID
     */
    private Long creatorId;

    /**
     * 关联章节ID（章节任务点绑定，PRD 4.3）
     */
    @TableField("chapter_id")
    private Long chapterId;

    /**
     * 截止时间
     */
    private LocalDateTime dueDate;

    /**
     * 满分分值
     */
    private BigDecimal maxScore;

    /**
     * 逾期每天扣分比例（百分比，如 10 表示 10%/天；null 表示使用默认 10%）
     * 替代原先硬编码的 10%/天，支持按课程/教师配置（对标超星可配逾期策略）
     */
    private BigDecimal latePenaltyPerDay;

    /**
     * 最大提交次数（0 或 null 表示不限；>0 时超过即禁止再提交，对标超星提交次数上限）
     */
    private Integer maxSubmissions;

    /**
     * 状态
     */
    private String status;

    /**
     * 可见范围（V15 / WP6）：COURSE-课程全部教学班（默认），CLASSES-仅目标教学班
     */
    private String visibility;

    /**
     * 目标教学班ID（非本表字段）：表单提交/详情回显用，落库到 task_teaching_classes
     */
    @TableField(exist = false)
    private java.util.List<Long> teachingClassIds;

    /**
     * 是否发布
     */
    @TableField("is_published")
    private Boolean isPublished;

    /**
     * 提交格式（逗号分隔的允许形式：文件后缀如 PDF,DOCX，或 TEXT 表示允许在线文本；空=不限）
     */
    private String submissionFormat;

    /**
     * 是否允许逾期提交：缺省视为允许（历史作业保持可交），教师显式关闭后过期即拒收。
     */
    @TableField("allow_late")
    private Boolean allowLate;

    /**
     * 分数公布时间：NULL 表示批改后立即可见；设置后学生在该时间前看不到分数与评语。
     */
    @TableField("score_visible_at")
    private LocalDateTime scoreVisibleAt;

    /**
     * 答案与解析公布时间：NULL 表示提交后立即可见；设置后学生在该时间前看不到正确答案与解析。
     */
    @TableField("answer_visible_at")
    private LocalDateTime answerVisibleAt;

    /**
     * 及格分：NULL 表示不启用自动打回；教师评分低于该分时自动置为 RETURNED。
     */
    @TableField("pass_score")
    private BigDecimal passScore;

    /**
     * 作业要求
     */
    private String requirements;

    /**
     * 挂题ID有序数组（JSON 原文，与 {@code chapter_items.question_ids} 同构）。
     *
     * <p>非空即「题目化作业」：学生按题作答，客观题提交后自动判分并给出正确答案与解析，
     * 主观题由 AI 出建议、最终分由教师给。空则为传统纯文本/附件作业。</p>
     */
    private String questionIds;

    /**
     * 附件地址
     */
    private String attachmentUrl;

    /**
     * 开始时间
     */
    private LocalDateTime startDate;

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

}