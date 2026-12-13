package com.aicourse.communication.model;

import com.aicourse.communication.model.NotificationPreference;
import lombok.Data;

import java.time.LocalDateTime;

/** 通知免打扰偏好出参；缺省行返回全部 true。 */
@Data
public class NotificationPreferenceVO {

    private Boolean assignmentEnabled;
    private Boolean courseEnabled;
    private Boolean announcementEnabled;
    private LocalDateTime updatedAt;

    public static NotificationPreferenceVO defaults() {
        NotificationPreferenceVO vo = new NotificationPreferenceVO();
        vo.setAssignmentEnabled(true);
        vo.setCourseEnabled(true);
        vo.setAnnouncementEnabled(true);
        return vo;
    }

    public static NotificationPreferenceVO from(NotificationPreference preference) {
        if (preference == null) {
            return defaults();
        }
        NotificationPreferenceVO vo = new NotificationPreferenceVO();
        vo.setAssignmentEnabled(preference.getAssignmentEnabled() == null || preference.getAssignmentEnabled());
        vo.setCourseEnabled(preference.getCourseEnabled() == null || preference.getCourseEnabled());
        vo.setAnnouncementEnabled(preference.getAnnouncementEnabled() == null || preference.getAnnouncementEnabled());
        vo.setUpdatedAt(preference.getUpdatedAt());
        return vo;
    }
}
