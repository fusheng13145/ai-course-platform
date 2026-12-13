package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 章节任务点实体类
 * 对应数据表：chapter_items（V46）
 *
 * <p>章节内的一个学习单元：图文 / 视频 / 文档 / 章节测验 / 作业。
 * 类型与载荷列的对应关系见 {@link #itemType}；资源与作业只在载荷列里引用，不复制内容。</p>
 */
@Data
@TableName("chapter_items")
public class ChapterItem {

    /** 图文 */
    public static final String TYPE_PAGE = "PAGE";
    /** 视频 */
    public static final String TYPE_VIDEO = "VIDEO";
    /** 文档 */
    public static final String TYPE_DOCUMENT = "DOCUMENT";
    /** 章节测验 */
    public static final String TYPE_QUIZ = "QUIZ";
    /** 作业 */
    public static final String TYPE_ASSIGNMENT = "ASSIGNMENT";

    /** 任务点ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属章节ID */
    private Long chapterId;

    /** 课程ID（冗余：权限校验与按课程聚合） */
    private Long courseId;

    /** 类型：PAGE / VIDEO / DOCUMENT / QUIZ / ASSIGNMENT */
    private String itemType;

    /** 任务点标题 */
    private String title;

    /** 图文正文 HTML（仅 PAGE） */
    private String content;

    /** 资源ID（VIDEO / DOCUMENT） */
    private Long resourceId;

    /** 作业ID（ASSIGNMENT） */
    private Long taskId;

    /** QUIZ 题目ID有序数组（JSON 字符串） */
    private String questionIds;

    /** QUIZ 每题分值 {questionId: score}（JSON 字符串） */
    private String questionScores;

    /** QUIZ 最多次数；0 表示不限 */
    private Integer maxAttempts;

    /**
     * QUIZ 限时（分钟）：0 表示不限时；到点由前端自动交卷，服务端按 time_spent 做超时兜底。
     */
    @TableField("time_limit")
    private Integer timeLimit;

    /** 是否计入任务点 */
    @TableField("is_task_point")
    private Boolean isTaskPoint;

    /** 完成阈值：VIDEO 为观看百分比；PAGE / DOCUMENT 为停留秒数 */
    private Integer requiredValue;

    /** 章节内排序 */
    private Integer orderIndex;

    /** 是否发布；未发布对学生隐藏 */
    @TableField("is_published")
    private Boolean isPublished;

    /** 由章节旧正文一次性迁入 */
    @TableField("from_legacy_content")
    private Boolean fromLegacyContent;

    /** 创建教师ID */
    private Long createdBy;

    /** 创建时间（自动填充） */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    /** 更新时间（自动填充） */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    public void setIsTaskPoint(Boolean taskPoint) {
        isTaskPoint = taskPoint;
    }

    public void setIsPublished(Boolean published) {
        isPublished = published;
    }

    public void setFromLegacyContent(Boolean legacy) {
        fromLegacyContent = legacy;
    }
}
