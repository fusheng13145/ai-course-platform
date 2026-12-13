package com.aicourse.governance.model;

import lombok.Data;

import java.time.LocalDateTime;

/** 管理端举报队列条目：举报信息 + 被举报回复快照。 */
@Data
public class ModerationReportVO {

    private Long id;
    private Long postId;
    private Long topicId;
    private Long reporterId;
    private String reporterName;
    private String reason;
    private String status;
    private String resolution;
    private LocalDateTime createdAt;
    private LocalDateTime handledAt;
    private Long handledBy;

    /** 被举报回复内容与作者（举报时的当前快照）。 */
    private String postContent;
    private Long postAuthorId;
    private String postAuthorName;
    private String postModerationStatus;
}
