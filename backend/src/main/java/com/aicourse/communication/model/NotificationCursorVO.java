package com.aicourse.communication.model;

import com.aicourse.communication.model.Notification;
import lombok.Data;

import java.util.List;

/** 离线补拉出参：通知按 id 升序，latestId 作为下次游标。 */
@Data
public class NotificationCursorVO {
    private List<Notification> notifications;
    private Long latestId;
    private Boolean hasMore;
}
