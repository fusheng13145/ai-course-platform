package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.LocalDateTime;
import lombok.Data;

/**
 * 章节任务点学习进度实体类
 * 对应数据表：chapter_item_progress（V46）
 *
 * <p>每个学生对每个任务点一行。完成态以本表 {@code completed} 为准；时长类字段由服务端按
 * 真实经过时长累计，客户端上报只作为增量线索。</p>
 */
@Data
@TableName("chapter_item_progress")
public class ChapterItemProgress {

    /** 进度ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 学生ID */
    private Long studentId;

    /** 课程ID */
    private Long courseId;

    /** 章节ID */
    private Long chapterId;

    /** 任务点ID */
    private Long itemId;

    /** 视频有效观看秒数 */
    private Integer watchedSeconds;

    /** 上次播放 / 阅读位置（秒） */
    private Integer lastPosition;

    /** 媒体总时长（秒） */
    private Integer totalDuration;

    /** 图文 / 文档有效停留秒数 */
    private Integer dwellSeconds;

    /** 停留计时锚点：累计停留不得超过自该时刻起的真实秒数加容差（图文 / 文档用） */
    private LocalDateTime dwellAnchor;

    /** 任务点是否完成 */
    @TableField("completed")
    private Boolean completed;

    /** 完成时间 */
    private LocalDateTime completedAt;

    /** 创建时间（自动填充） */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    /** 更新时间（自动填充） */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;

    public void setCompleted(Boolean value) {
        completed = value;
    }
}
