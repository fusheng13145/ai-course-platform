package com.aicourse.communication.model;

import com.aicourse.communication.model.Announcement;
import com.aicourse.communication.model.Reminder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 提醒与公告出参。
 *
 * <p>字段与实体一一对应、零删减。提醒端点是「本人提醒」，公告按可见范围过滤
 * （`pageVisible` / `getVisible`），两者都是行级权限，不靠序列化层裁剪。
 */
public final class NoticeVOs {

    private NoticeVOs() {
    }

    /** 提醒出参。 */
    @Data
    public static class ReminderVO {
        private Long id;
        private String reminderType;
        private String status;
        private Long userId;
        private Long taskId;
        private Long courseId;
        private String title;
        private String message;
        private LocalDateTime dueDate;
        private Integer triggerDay;
        private LocalDateTime scheduledAt;
        private LocalDateTime sentAt;
        private LocalDateTime createdAt;

        public static ReminderVO from(Reminder reminder) {
            if (reminder == null) {
                return null;
            }
            ReminderVO vo = new ReminderVO();
            vo.setId(reminder.getId());
            vo.setReminderType(reminder.getReminderType());
            vo.setStatus(reminder.getStatus());
            vo.setUserId(reminder.getUserId());
            vo.setTaskId(reminder.getTaskId());
            vo.setCourseId(reminder.getCourseId());
            vo.setTitle(reminder.getTitle());
            vo.setMessage(reminder.getMessage());
            vo.setDueDate(reminder.getDueDate());
            vo.setTriggerDay(reminder.getTriggerDay());
            vo.setScheduledAt(reminder.getScheduledAt());
            vo.setSentAt(reminder.getSentAt());
            vo.setCreatedAt(reminder.getCreatedAt());
            return vo;
        }

        public static List<ReminderVO> from(List<Reminder> reminders) {
            return reminders == null ? List.of() : reminders.stream().map(ReminderVO::from).toList();
        }
    }

    /** 公告附件出参。 */
    @Data
    public static class AnnouncementAttachmentVO {
        private Long id;
        private String fileName;
        private String fileUrl;
        private Long fileSize;
        private Integer sortOrder;

        public static AnnouncementAttachmentVO from(com.aicourse.communication.model.AnnouncementAttachment attachment) {
            if (attachment == null) {
                return null;
            }
            AnnouncementAttachmentVO vo = new AnnouncementAttachmentVO();
            vo.setId(attachment.getId());
            vo.setFileName(attachment.getFileName());
            vo.setFileUrl(attachment.getFileUrl());
            vo.setFileSize(attachment.getFileSize());
            vo.setSortOrder(attachment.getSortOrder());
            return vo;
        }

        public static List<AnnouncementAttachmentVO> from(
                List<com.aicourse.communication.model.AnnouncementAttachment> attachments) {
            return attachments == null ? List.of() : attachments.stream().map(AnnouncementAttachmentVO::from).toList();
        }
    }

    /** 公告已读回执：参与统计的读者。 */
    @Data
    public static class AnnouncementReaderVO {
        private Long userId;
        private String name;
        private LocalDateTime readAt;

        public static AnnouncementReaderVO of(Long userId, String name, LocalDateTime readAt) {
            AnnouncementReaderVO vo = new AnnouncementReaderVO();
            vo.setUserId(userId);
            vo.setName(name);
            vo.setReadAt(readAt);
            return vo;
        }
    }

    /** 一键提醒未读结果（L1-09）。 */
    @Data
    public static class AnnouncementRemindResultVO {
        private Long announcementId;
        /** 未读人数（受众 − 已读，不含发布人） */
        private Integer unreadCount;
        /** 本批实际新增的通知条数（免打扰/幂等跳过不计） */
        private Integer notifiedCount;
        /** 今天已提醒过（幂等命中），本次未新增 */
        private Boolean alreadyReminded;
        /** 幂等键：同一公告同一自然日固定 */
        private String dedupeKey;
    }

    /**
     * 公告已读回执统计（发布人/管理员）。
     *
     * <p>口径：应读人数 = 该公告当前受众（与发布扇出同一解析规则，含发布人）；
     * 已读只统计「受众内」的 {@code announcement_reads} 行，范围外的手工标记不会污染分母；
     * 未读 = 应读 − 已读（两者都按 userId 去重）。</p>
     */
    @Data
    public static class AnnouncementReadStatsVO {

        private Long announcementId;
        private Integer audienceCount;
        private Integer readCount;
        private Integer unreadCount;
        /** 已读名单（只含受众，按用户ID升序）。 */
        private List<AnnouncementReaderVO> readUsers;
        /** 未读名单（按用户ID升序，前端可只展示前 N 个）。 */
        private List<AnnouncementReaderVO> unreadUsers;
    }

    /** 公告出参。 */
    @Data
    public static class AnnouncementVO {
        private Long id;
        private Long courseId;
        private Long teachingClassId;
        private Long adminClassId;
        private String relatedType;
        private Long relatedId;
        private String title;
        private String content;
        private Long publisherId;
        private String publisherRole;
        private String status;
        private Boolean pinned;
        private LocalDateTime publishAt;
        private Long updatedBy;
        private LocalDateTime withdrawnAt;
        private Long withdrawnBy;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        /** 当前查看者是否已读（详情/可见列表按用户填充；管理端全量列表恒 false）。 */
        private Boolean read;

        /** 公告附件（按 sortOrder 升序）。 */
        private List<AnnouncementAttachmentVO> attachments;

        public static AnnouncementVO from(Announcement announcement) {
            if (announcement == null) {
                return null;
            }
            AnnouncementVO vo = new AnnouncementVO();
            vo.setId(announcement.getId());
            vo.setCourseId(announcement.getCourseId());
            vo.setTeachingClassId(announcement.getTeachingClassId());
            vo.setAdminClassId(announcement.getAdminClassId());
            vo.setRelatedType(announcement.getRelatedType());
            vo.setRelatedId(announcement.getRelatedId());
            vo.setTitle(announcement.getTitle());
            vo.setContent(announcement.getContent());
            vo.setPublisherId(announcement.getPublisherId());
            vo.setPublisherRole(announcement.getPublisherRole());
            vo.setStatus(announcement.getStatus());
            vo.setPinned(announcement.getPinned());
            vo.setPublishAt(announcement.getPublishAt());
            vo.setUpdatedBy(announcement.getUpdatedBy());
            vo.setWithdrawnAt(announcement.getWithdrawnAt());
            vo.setWithdrawnBy(announcement.getWithdrawnBy());
            vo.setCreatedAt(announcement.getCreatedAt());
            vo.setUpdatedAt(announcement.getUpdatedAt());
            return vo;
        }

        public static List<AnnouncementVO> from(List<Announcement> announcements) {
            return announcements == null ? List.of() : announcements.stream().map(AnnouncementVO::from).toList();
        }
    }
}
