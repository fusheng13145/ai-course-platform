package com.aicourse.communication.domain;

import lombok.extern.slf4j.Slf4j;

/** 通知事件类型；新增类型必须同时补 {@link NotificationEvent} 的载荷与处理器穷尽分支。 */
@Slf4j
public enum NotificationEventType {
    TASK_CREATED,
    EXAM_PUBLISHED,
    SUBMISSION_GRADED,
    SUBMISSION_CREATED,
    SUBMISSION_RETURNED,
    DISCUSSION_REPLIED,
    DISCUSSION_MENTIONED;

    /** 未知字符串返回 null，由调用方决定告警/忽略。 */
    public static NotificationEventType fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        try {
            return valueOf(code.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            log.warn("[notification-event] 未知事件类型 code={}，按非法事件处理", code);
            return null;
        }
    }
}
