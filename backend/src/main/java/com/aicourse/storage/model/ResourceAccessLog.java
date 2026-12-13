package com.aicourse.storage.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 课程资料访问日志实体。
 * 对应数据表：resource_access_logs（V52）。
 * 只记录站内预览与下载，用于教师端统计资料热度；不参与任何权限判定。
 */
@Data
@TableName("resource_access_logs")
public class ResourceAccessLog {

    public static final String ACTION_VIEW = "VIEW";
    public static final String ACTION_DOWNLOAD = "DOWNLOAD";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 资源ID */
    private Long resourceId;

    /** 课程ID（冗余存储，按课程聚合时免联表） */
    private Long courseId;

    /** 访问人ID；无法识别身份时为 NULL */
    private Long userId;

    /** 动作：VIEW / DOWNLOAD */
    private String action;

    /** 发生时间 */
    private LocalDateTime createdAt;
}
