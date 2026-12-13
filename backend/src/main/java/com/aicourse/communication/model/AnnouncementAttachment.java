package com.aicourse.communication.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 公告附件（阶段 2-⑥）：文件先经 /common/upload 落库，此处只保存公告与文件元数据关联。 */
@TableName("announcement_attachments")
@Data
public class AnnouncementAttachment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long announcementId;

    private String fileName;

    private String fileUrl;

    private Long fileSize;

    private Integer sortOrder;

    private LocalDateTime createdAt;
}
