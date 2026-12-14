package com.aicourse.communication.domain;

import com.aicourse.communication.model.NoticeVOs;
import com.aicourse.communication.model.Announcement;
import com.aicourse.communication.model.AnnouncementAttachment;
import com.baomidou.mybatisplus.core.metadata.IPage;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 公告服务（B-12／P-08 WP8，V16）。
 * <p>发布（互斥目标 + 按受众扇出到 notifications）、按用户可见分页、详情访问控制。
 * 判据：拆包方案 WP8 验收 1–4。</p>
 */
public interface AnnouncementService extends com.baomidou.mybatisplus.extension.service.IService<Announcement> {

    /**
     * 发布公告并按受众扇出站内通知。
     *
     * @param courseId        课程目标（与 teachingClassId / adminClassId 互斥，可空）
     * @param teachingClassId 教学班目标（互斥，可空）
     * @param adminClassId    行政班目标（互斥，可空）
     * @param title           标题（非空）
     * @param content         正文（非空）
     * @param publisherId     发布人（控制器已做过对象级 ACL；本方法做目标唯一性兜底）
     * @param publisherRole   发布人角色（TEACHER / ADVISOR / ADMIN）
     * @return 落库后的公告（含扇出使用的主键）
     */
    Announcement publish(Long courseId, Long teachingClassId, Long adminClassId,
                         String title, String content, Long publisherId, String publisherRole);

    /**
     * 发布公告（支持置顶与定时）：publishAt 在未来则落 SCHEDULED，不扇出；
     * 到点由 {@link #publishDueScheduled()} 转为 PUBLISHED 并扇出。
     */
    Announcement publish(Long courseId, Long teachingClassId, Long adminClassId,
                         String title, String content, Long publisherId, String publisherRole,
                         LocalDateTime publishAt, Boolean pinned);

    /** 发布公告并保存附件（附件已由 /common/upload 落盘，最多 5 个）。 */
    Announcement publish(Long courseId, Long teachingClassId, Long adminClassId,
                         String title, String content, Long publisherId, String publisherRole,
                         LocalDateTime publishAt, Boolean pinned,
                         List<AnnouncementAttachment> attachments);

    /**
     * 发布公告并绑定一条站内业务（L1-09）：relatedType 仅支持 TASK / EXAM，
     * 且公告必须是课程目标（业务需能定位到课程页签）；扇出的通知 actionUrl 指向该业务页。
     */
    Announcement publish(Long courseId, Long teachingClassId, Long adminClassId,
                         String title, String content, Long publisherId, String publisherRole,
                         LocalDateTime publishAt, Boolean pinned,
                         List<AnnouncementAttachment> attachments,
                         String relatedType, Long relatedId);

    /** 编辑公告标题/正文（已撤回不可编辑），并记录更新人。 */
    Announcement updateContent(Long id, String title, String content, Long actorId);

    /**
     * 编辑公告标题/正文；attachments 为 null 时保留原附件，非 null 时整体替换（空列表即清空）。
     */
    Announcement updateContent(Long id, String title, String content, Long actorId,
                               List<AnnouncementAttachment> attachments);

    /**
     * 编辑公告并把关联业务整体替换为指定值（null/空 = 解除关联；不支持部分保留）。
     */
    Announcement updateContent(Long id, String title, String content, Long actorId,
                               List<AnnouncementAttachment> attachments,
                               String relatedType, Long relatedId);

    /** 按公告读取附件，按 sortOrder 升序。 */
    List<AnnouncementAttachment> listAttachments(Long announcementId);

    /** 批量读取附件，避免列表页 N+1。 */
    Map<Long, List<AnnouncementAttachment>> attachmentsByAnnouncementIds(Collection<Long> announcementIds);

    /** 标记公告已读（幂等；调用方负责先做可见性校验）。 */
    void markRead(Long announcementId, Long userId);

    /** 当前用户是否已读该公告。 */
    boolean isRead(Long announcementId, Long userId);

    /** 批量查询当前用户已读的公告 id。 */
    Set<Long> readIds(Long userId, Collection<Long> announcementIds);

    /**
     * 公告已读回执统计（发布人/管理员）。
     *
     * <p>应读人数按公告当前受众解析（与发布扇出同一口径，含发布人）；
     * 已读只统计受众内的 {@code announcement_reads} 行，未读 = 应读 − 已读。
     * 返回已读/未读名单，供发布人判断是否需要二次提醒。</p>
     *
     * @throws com.aicourse.shared.web.exception.BusinessException 公告不存在 → 404
     */
    com.aicourse.communication.model.NoticeVOs.AnnouncementReadStatsVO readStats(Long announcementId);

    /**
     * 一键提醒未读（L1-09）：只对「受众 − 已读」发站内通知，发布人不提醒自己；
     * 同一公告同一自然日至多一批（dedupeKey = ANNOUNCEMENT_REMIND:{id}:{yyyy-MM-dd}）。
     *
     * @throws com.aicourse.shared.web.exception.BusinessException 公告不存在 → 404；未发布 → 400
     */
    com.aicourse.communication.model.NoticeVOs.AnnouncementRemindResultVO remindUnread(Long announcementId);

    /** 设置/取消置顶。 */
    Announcement setPinned(Long id, boolean pinned, Long actorId);

    /** 撤回公告：非管理员不可见，并清理对应站内通知。 */
    Announcement withdraw(Long id, Long actorId);

    /**
     * 将到点的 SCHEDULED 公告原子转为 PUBLISHED 并扇出；返回本轮成功发布条数。
     * 调度器每分钟调用，多实例下由条件更新保证同一条只被一个实例领取。
     */
    int publishDueScheduled();

    /**
     * 当前用户可见的公告分页（本人课程 / 教学班 / 行政班三个目标维度的并集）。
     */
    IPage<Announcement> pageVisible(long page, long size, Long userId);

    /**
     * 读取单条公告，非受众用户拒绝（拆包方案 WP8 验收 2：列表与详情均不可见）。
     *
     * @throws com.aicourse.shared.web.exception.BusinessException 公告不存在 → 404；非受众 → 403
     */
    Announcement getVisible(Long id, Long userId);
}
