package com.aicourse.communication.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 通知分类免打扰偏好：一行/用户，缺行等价于全部开启。 */
@TableName("notification_preferences")
@Data
public class NotificationPreference {

    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;

    private Boolean assignmentEnabled;

    private Boolean courseEnabled;

    private Boolean announcementEnabled;

    private LocalDateTime updatedAt;
}
