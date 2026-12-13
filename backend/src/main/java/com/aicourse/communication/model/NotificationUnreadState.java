package com.aicourse.communication.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 用户通知未读计数与增量游标；缺行时由服务端按现有数据初始化。 */
@TableName("notification_unread_state")
@Data
public class NotificationUnreadState {

    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;

    private Long unreadCount;

    private Long lastNotificationId;

    private LocalDateTime updatedAt;
}
