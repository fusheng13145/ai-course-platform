package com.aicourse.communication.domain;

import com.aicourse.communication.model.NoticeVOs;
import com.aicourse.communication.model.Announcement;
import com.aicourse.communication.model.AnnouncementAttachment;
import com.aicourse.communication.model.AnnouncementRead;
import com.aicourse.identity.model.AdminClass;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.communication.model.Notification;
import com.aicourse.course.model.Task;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.communication.domain.RealtimePushPhase;
import com.aicourse.identity.infrastructure.AdminClassMapper;
import com.aicourse.communication.infrastructure.AnnouncementAttachmentMapper;
import com.aicourse.communication.infrastructure.AnnouncementMapper;
import com.aicourse.communication.infrastructure.AnnouncementReadMapper;
import com.aicourse.enrollment.infrastructure.TeachingClassMapper;
import com.aicourse.communication.domain.AnnouncementService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.identity.domain.UserService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 公告服务实现（WP8，V16）。
 * <p>
 * 扇出口径（验收 1）：受众 = 目标人群 ∪ 发布人，按 userId 去重后一次
 * {@code batchSendNotifications}（既有 saveBatch 通道，category=ANNOUNCEMENT），
 * 扇出条数 = 去重人数。验收 2：详情对非受众抛 403，不存在抛 404——两者语义分开，
 * 不把「别人的公告」伪装成「不存在」给可枚举探测留面。验收 3：不迁移历史
 * notifications，收件箱继续读既有表（本服务从不写历史行）。
 */
@Slf4j
@Service
public class AnnouncementServiceImpl extends ServiceImpl<AnnouncementMapper, Announcement>
        implements AnnouncementService {

    private final CourseService courseService;
    private final CourseEnrollmentService enrollmentService;
    private final UserService userService;
    private final NotificationService notificationService;
    private final TaskService taskService;
    private final ExamPaperService examPaperService;
    private final TeachingClassMapper teachingClassMapper;
    private final AdminClassMapper adminClassMapper;
    private final AnnouncementAttachmentMapper attachmentMapper;
    private final AnnouncementReadMapper readMapper;

    public AnnouncementServiceImpl(CourseService courseService,
                                   CourseEnrollmentService enrollmentService,
                                   UserService userService,
                                   NotificationService notificationService,
                                   TaskService taskService,
                                   ExamPaperService examPaperService,
                                   TeachingClassMapper teachingClassMapper,
                                   AdminClassMapper adminClassMapper,
                                   AnnouncementAttachmentMapper attachmentMapper,
                                   AnnouncementReadMapper readMapper) {
        this.courseService = courseService;
        this.enrollmentService = enrollmentService;
        this.userService = userService;
        this.notificationService = notificationService;
        this.taskService = taskService;
        this.examPaperService = examPaperService;
        this.teachingClassMapper = teachingClassMapper;
        this.adminClassMapper = adminClassMapper;
        this.attachmentMapper = attachmentMapper;
        this.readMapper = readMapper;
    }

    private static final int MAX_ATTACHMENTS = 5;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement publish(Long courseId, Long teachingClassId, Long adminClassId,
                                String title, String content, Long publisherId, String publisherRole) {
        return publish(courseId, teachingClassId, adminClassId, title, content, publisherId, publisherRole,
                null, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement publish(Long courseId, Long teachingClassId, Long adminClassId,
                                String title, String content, Long publisherId, String publisherRole,
                                LocalDateTime publishAt, Boolean pinned) {
        return publish(courseId, teachingClassId, adminClassId, title, content, publisherId, publisherRole,
                publishAt, pinned, List.of());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement publish(Long courseId, Long teachingClassId, Long adminClassId,
                                String title, String content, Long publisherId, String publisherRole,
                                LocalDateTime publishAt, Boolean pinned,
                                List<AnnouncementAttachment> attachments) {
        return publish(courseId, teachingClassId, adminClassId, title, content, publisherId, publisherRole,
                publishAt, pinned, attachments, null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement publish(Long courseId, Long teachingClassId, Long adminClassId,
                                String title, String content, Long publisherId, String publisherRole,
                                LocalDateTime publishAt, Boolean pinned,
                                List<AnnouncementAttachment> attachments,
                                String relatedType, Long relatedId) {
        int targets = (courseId != null ? 1 : 0) + (teachingClassId != null ? 1 : 0)
                + (adminClassId != null ? 1 : 0);
        if (targets != 1) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "公告目标必须且只能指定课程/教学班/行政班之一");
        }
        if (title == null || title.isBlank() || content == null || content.isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "公告标题与正文不能为空");
        }

        LocalDateTime now = LocalDateTime.now();
        boolean scheduled = publishAt != null && publishAt.isAfter(now);

        Announcement announcement = new Announcement();
        announcement.setCourseId(courseId);
        announcement.setTeachingClassId(teachingClassId);
        announcement.setAdminClassId(adminClassId);
        applyRelated(announcement, relatedType, relatedId);
        announcement.setTitle(title.trim());
        announcement.setContent(content);
        announcement.setPublisherId(publisherId);
        announcement.setPublisherRole(publisherRole);
        announcement.setStatus(scheduled ? Announcement.STATUS_SCHEDULED : Announcement.STATUS_PUBLISHED);
        announcement.setPinned(Boolean.TRUE.equals(pinned));
        announcement.setPublishAt(scheduled ? publishAt : now);
        this.save(announcement);
        saveAttachments(announcement.getId(), attachments);

        if (scheduled) {
            log.info("[announcement] id={} 定时发布，计划时间={}", announcement.getId(), publishAt);
            return announcement;
        }
        registerFanOut(announcement.getId(), courseId, teachingClassId, adminClassId,
                title.trim(), content, publisherId);
        return announcement;
    }

    /** 公告先独立落库，扇出放到事务提交之后：扇出失败不会把已发布公告一起回滚。 */
    private void registerFanOut(Long announcementId, Long courseId, Long teachingClassId, Long adminClassId,
                                String title, String content, Long publisherId) {
        Runnable deferred = () -> fanOut(announcementId, courseId, teachingClassId, adminClassId,
                title, content, publisherId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    RealtimePushPhase.runAfterCommit(deferred);
                }
            });
        } else {
            deferred.run();
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement updateContent(Long id, String title, String content, Long actorId) {
        return updateContentInternal(id, title, content, actorId, null, null, null, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement updateContent(Long id, String title, String content, Long actorId,
                                      List<AnnouncementAttachment> attachments) {
        return updateContentInternal(id, title, content, actorId, attachments, null, null, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement updateContent(Long id, String title, String content, Long actorId,
                                      List<AnnouncementAttachment> attachments,
                                      String relatedType, Long relatedId) {
        return updateContentInternal(id, title, content, actorId, attachments, relatedType, relatedId, true);
    }

    private Announcement updateContentInternal(Long id, String title, String content, Long actorId,
                                               List<AnnouncementAttachment> attachments,
                                               String relatedType, Long relatedId, boolean replaceRelated) {
        if (title == null || title.isBlank() || content == null || content.isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "公告标题与正文不能为空");
        }
        Announcement announcement = this.getById(id);
        if (announcement == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
        }
        if (Announcement.STATUS_WITHDRAWN.equals(announcement.getStatus())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "公告已撤回，不能编辑");
        }
        if (replaceRelated) {
            applyRelated(announcement, relatedType, relatedId);
        }
        announcement.setTitle(title.trim());
        announcement.setContent(content);
        announcement.setUpdatedBy(actorId);
        this.updateById(announcement);
        if (attachments != null) {
            replaceAttachments(announcement.getId(), attachments);
        }
        return announcement;
    }

    /** 关联业务白名单：仅支持可稳定落到课程页签的作业与考试。 */
    private static final Set<String> RELATED_TYPES = Set.of("TASK", "EXAM");

    /**
     * 校验并写入关联业务；relatedType/relatedId 必须同时为空或同时有值，
     * 且业务必须存在并属于公告所在课程（跨课程关联会跳到别的课，直接拒绝）。
     */
    private void applyRelated(Announcement announcement, String relatedType, Long relatedId) {
        boolean noType = relatedType == null || relatedType.isBlank();
        if (noType && relatedId == null) {
            announcement.setRelatedType(null);
            announcement.setRelatedId(null);
            return;
        }
        if (noType || relatedId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "关联业务类型与业务ID必须同时提供");
        }
        String type = relatedType.trim().toUpperCase();
        if (!RELATED_TYPES.contains(type)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "关联业务仅支持作业（TASK）或考试（EXAM）");
        }
        Long courseId = announcement.getCourseId();
        if (courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "只有课程公告可以关联作业或考试");
        }
        if ("TASK".equals(type)) {
            Task task = taskService.getById(relatedId);
            if (task == null || !courseId.equals(task.getCourseId())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "关联作业不存在或不属于该课程");
            }
        } else {
            ExamPaper paper = examPaperService.getById(relatedId);
            if (paper == null || !courseId.equals(paper.getCourseId())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "关联考试不存在或不属于该课程");
            }
        }
        announcement.setRelatedType(type);
        announcement.setRelatedId(relatedId);
    }

    /** 通知跳转地址：有可定位的业务就落到课程页签，否则回消息中心。 */
    private String announcementActionUrl(Announcement announcement) {
        if (announcement == null || announcement.getCourseId() == null) {
            return "/notifications";
        }
        if ("TASK".equals(announcement.getRelatedType())) {
            return "/student/courses/" + announcement.getCourseId() + "/tasks";
        }
        if ("EXAM".equals(announcement.getRelatedType())) {
            return "/student/courses/" + announcement.getCourseId() + "/exams";
        }
        return "/notifications";
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public com.aicourse.communication.model.NoticeVOs.AnnouncementRemindResultVO remindUnread(Long announcementId) {
        Announcement announcement = this.getById(announcementId);
        if (announcement == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
        }
        if (!Announcement.STATUS_PUBLISHED.equals(announcement.getStatus())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "公告尚未发布或已撤回，不能提醒");
        }
        Set<Long> audience = resolveAudience(announcement.getCourseId(), announcement.getTeachingClassId(),
                announcement.getAdminClassId());
        // 发布人不需要被提醒自己发的公告
        if (announcement.getPublisherId() != null) {
            audience.remove(announcement.getPublisherId());
        }
        Set<Long> readIds = new LinkedHashSet<>();
        for (AnnouncementRead read : readMapper.selectList(new LambdaQueryWrapper<AnnouncementRead>()
                .eq(AnnouncementRead::getAnnouncementId, announcementId))) {
            if (read.getUserId() != null && audience.contains(read.getUserId())) {
                readIds.add(read.getUserId());
            }
        }
        List<Long> unread = audience.stream().filter(userId -> !readIds.contains(userId))
                .sorted().toList();

        String dedupeKey = "ANNOUNCEMENT_REMIND:" + announcementId + ":" + LocalDate.now();
        long before = notificationService.count(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getDedupeKey, dedupeKey));
        if (!unread.isEmpty() && before == 0) {
            notificationService.batchSendNotifications(unread,
                    "公告提醒：" + announcement.getTitle(),
                    "你有一条未读公告，请及时查看：" + announcement.getTitle(),
                    "ANNOUNCEMENT", "ANNOUNCEMENT_REMIND", "MEDIUM",
                    announcementActionUrl(announcement),
                    "{\"announcementId\":" + announcementId + ",\"remind\":true}",
                    dedupeKey);
        }
        long after = notificationService.count(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getDedupeKey, dedupeKey));

        com.aicourse.communication.model.NoticeVOs.AnnouncementRemindResultVO result =
                new com.aicourse.communication.model.NoticeVOs.AnnouncementRemindResultVO();
        result.setAnnouncementId(announcementId);
        result.setUnreadCount(unread.size());
        result.setNotifiedCount((int) Math.max(0, after - before));
        result.setAlreadyReminded(before > 0);
        result.setDedupeKey(dedupeKey);
        log.info("[announcement] id={} 提醒未读：未读={} 实发={} 幂等命中={}",
                announcementId, unread.size(), Math.max(0, after - before), before > 0);
        return result;
    }

    private void saveAttachments(Long announcementId, List<AnnouncementAttachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return;
        }
        replaceAttachments(announcementId, attachments);
    }

    private void replaceAttachments(Long announcementId, List<AnnouncementAttachment> attachments) {
        List<AnnouncementAttachment> normalized = normalizeAttachments(attachments);
        attachmentMapper.delete(new LambdaQueryWrapper<AnnouncementAttachment>()
                .eq(AnnouncementAttachment::getAnnouncementId, announcementId));
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < normalized.size(); i++) {
            AnnouncementAttachment attachment = normalized.get(i);
            attachment.setId(null);
            attachment.setAnnouncementId(announcementId);
            attachment.setSortOrder(i);
            long fileSize = 0L;
            if (attachment.getFileSize() != null) {
                fileSize = attachment.getFileSize();
            }
            attachment.setFileSize(fileSize);
            attachment.setCreatedAt(now);
            attachmentMapper.insert(attachment);
        }
    }

    private List<AnnouncementAttachment> normalizeAttachments(List<AnnouncementAttachment> attachments) {
        if (attachments == null) {
            return List.of();
        }
        List<AnnouncementAttachment> result = new ArrayList<>();
        for (AnnouncementAttachment attachment : attachments) {
            if (attachment == null || attachment.getFileName() == null || attachment.getFileName().isBlank()) {
                continue;
            }
            String fileName = attachment.getFileName().trim();
            String fileUrl = attachment.getFileUrl() == null ? "" : attachment.getFileUrl().trim();
            if (fileName.length() > 255 || fileUrl.length() > 500) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "附件文件名或地址过长");
            }
            if (!fileUrl.startsWith("/uploads/") || fileUrl.contains("..")) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "附件地址必须是本站 /uploads/ 资源");
            }
            AnnouncementAttachment normalized = new AnnouncementAttachment();
            normalized.setFileName(fileName);
            normalized.setFileUrl(fileUrl);
            long fileSize = 0L;
            if (attachment.getFileSize() != null && attachment.getFileSize() >= 0) {
                fileSize = attachment.getFileSize();
            }
            normalized.setFileSize(fileSize);
            result.add(normalized);
        }
        if (result.size() > MAX_ATTACHMENTS) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "每条公告最多 " + MAX_ATTACHMENTS + " 个附件");
        }
        return result;
    }

    @Override
    public List<AnnouncementAttachment> listAttachments(Long announcementId) {
        if (announcementId == null) {
            return List.of();
        }
        return attachmentMapper.selectList(new LambdaQueryWrapper<AnnouncementAttachment>()
                .eq(AnnouncementAttachment::getAnnouncementId, announcementId)
                .orderByAsc(AnnouncementAttachment::getSortOrder)
                .orderByAsc(AnnouncementAttachment::getId));
    }

    @Override
    public Map<Long, List<AnnouncementAttachment>> attachmentsByAnnouncementIds(Collection<Long> announcementIds) {
        if (announcementIds == null || announcementIds.isEmpty()) {
            return Map.of();
        }
        List<AnnouncementAttachment> attachments = attachmentMapper.selectList(
                new LambdaQueryWrapper<AnnouncementAttachment>()
                        .in(AnnouncementAttachment::getAnnouncementId, announcementIds)
                        .orderByAsc(AnnouncementAttachment::getSortOrder)
                        .orderByAsc(AnnouncementAttachment::getId));
        Map<Long, List<AnnouncementAttachment>> grouped = new HashMap<>();
        for (AnnouncementAttachment attachment : attachments) {
            grouped.computeIfAbsent(attachment.getAnnouncementId(), key -> new ArrayList<>()).add(attachment);
        }
        return grouped;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markRead(Long announcementId, Long userId) {
        if (announcementId == null || userId == null || isRead(announcementId, userId)) {
            return;
        }
        AnnouncementRead read = new AnnouncementRead();
        read.setAnnouncementId(announcementId);
        read.setUserId(userId);
        read.setReadAt(LocalDateTime.now());
        try {
            readMapper.insert(read);
        } catch (DuplicateKeyException ignored) {
            // 并发首读：唯一索引兜底，后到请求视为已读，不报错。
            log.debug("[announcement] 并发标记已读，忽略重复写入 announcementId={} userId={}", announcementId, userId);
        }
    }

    @Override
    public com.aicourse.communication.model.NoticeVOs.AnnouncementReadStatsVO readStats(Long announcementId) {
        Announcement announcement = announcementId == null ? null : this.getById(announcementId);
        if (announcement == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
        }
        // 应读口径与发布扇出完全一致（受众 ∪ 发布人），否则「已读 3/2」这类分母漂移会直接暴露给教师
        Set<Long> audience = resolveAudience(announcement.getCourseId(), announcement.getTeachingClassId(),
                announcement.getAdminClassId());
        if (announcement.getPublisherId() != null) {
            audience.add(announcement.getPublisherId());
        }

        Map<Long, LocalDateTime> readAtByUser = new HashMap<>();
        for (AnnouncementRead read : readMapper.selectList(new LambdaQueryWrapper<AnnouncementRead>()
                .eq(AnnouncementRead::getAnnouncementId, announcementId))) {
            if (read != null && read.getUserId() != null && audience.contains(read.getUserId())) {
                readAtByUser.put(read.getUserId(), read.getReadAt());
            }
        }

        List<Long> unreadIds = new ArrayList<>();
        for (Long userId : audience) {
            if (!readAtByUser.containsKey(userId)) {
                unreadIds.add(userId);
            }
        }
        Set<Long> nameIds = new LinkedHashSet<>(audience);
        Map<Long, String> names = resolveNames(nameIds);

        List<com.aicourse.communication.model.NoticeVOs.AnnouncementReaderVO> readUsers = new ArrayList<>();
        for (Map.Entry<Long, LocalDateTime> entry : readAtByUser.entrySet()) {
            readUsers.add(com.aicourse.communication.model.NoticeVOs.AnnouncementReaderVO.of(
                    entry.getKey(), names.get(entry.getKey()), entry.getValue()));
        }
        readUsers.sort((a, b) -> Long.compare(a.getUserId(), b.getUserId()));
        List<com.aicourse.communication.model.NoticeVOs.AnnouncementReaderVO> unreadUsers = new ArrayList<>();
        unreadIds.sort(Long::compare);
        for (Long userId : unreadIds) {
            unreadUsers.add(com.aicourse.communication.model.NoticeVOs.AnnouncementReaderVO.of(userId, names.get(userId), null));
        }

        com.aicourse.communication.model.NoticeVOs.AnnouncementReadStatsVO stats =
                new com.aicourse.communication.model.NoticeVOs.AnnouncementReadStatsVO();
        stats.setAnnouncementId(announcementId);
        stats.setAudienceCount(audience.size());
        stats.setReadCount(readAtByUser.size());
        stats.setUnreadCount(unreadUsers.size());
        stats.setReadUsers(readUsers);
        stats.setUnreadUsers(unreadUsers);
        return stats;
    }

    /** 批量取用户展示名：全名优先，其次账号，最后「用户{id}」兜底（已注销/脏数据不让名单缺行）。 */
    private Map<Long, String> resolveNames(Collection<Long> userIds) {
        Map<Long, String> names = new HashMap<>();
        if (userIds == null || userIds.isEmpty()) {
            return names;
        }
        List<User> users = userService.listByIds(userIds);
        if (users != null) {
            for (User user : users) {
                if (user == null || user.getId() == null) {
                    continue;
                }
                String name = user.getFullName();
                if (name == null || name.isBlank()) {
                    name = user.getUsername();
                }
                names.put(user.getId(), name == null || name.isBlank()
                        ? "用户" + user.getId() : name.trim());
            }
        }
        for (Long id : userIds) {
            names.putIfAbsent(id, "用户" + id);
        }
        return names;
    }

    @Override
    public boolean isRead(Long announcementId, Long userId) {
        if (announcementId == null || userId == null) {
            return false;
        }
        return readMapper.selectCount(new LambdaQueryWrapper<AnnouncementRead>()
                .eq(AnnouncementRead::getAnnouncementId, announcementId)
                .eq(AnnouncementRead::getUserId, userId)) > 0;
    }

    @Override
    public Set<Long> readIds(Long userId, Collection<Long> announcementIds) {
        if (userId == null || announcementIds == null || announcementIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (AnnouncementRead read : readMapper.selectList(new LambdaQueryWrapper<AnnouncementRead>()
                .eq(AnnouncementRead::getUserId, userId)
                .in(AnnouncementRead::getAnnouncementId, announcementIds))) {
            ids.add(read.getAnnouncementId());
        }
        return ids;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement setPinned(Long id, boolean pinned, Long actorId) {
        Announcement announcement = this.getById(id);
        if (announcement == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
        }
        if (Announcement.STATUS_WITHDRAWN.equals(announcement.getStatus())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "公告已撤回，不能置顶");
        }
        announcement.setPinned(pinned);
        announcement.setUpdatedBy(actorId);
        this.updateById(announcement);
        return announcement;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Announcement withdraw(Long id, Long actorId) {
        Announcement announcement = this.getById(id);
        if (announcement == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
        }
        if (Announcement.STATUS_WITHDRAWN.equals(announcement.getStatus())) {
            return announcement;
        }
        announcement.setStatus(Announcement.STATUS_WITHDRAWN);
        announcement.setPinned(false);
        announcement.setWithdrawnAt(LocalDateTime.now());
        announcement.setWithdrawnBy(actorId);
        this.updateById(announcement);
        notificationService.deleteByDedupeKey("ANNOUNCEMENT:" + id);
        return announcement;
    }

    @Override
    public int publishDueScheduled() {
        LocalDateTime now = LocalDateTime.now();
        List<Announcement> due = this.list(new LambdaQueryWrapper<Announcement>()
                .eq(Announcement::getStatus, Announcement.STATUS_SCHEDULED)
                .le(Announcement::getPublishAt, now)
                .orderByAsc(Announcement::getPublishAt)
                .last("LIMIT 20"));
        int published = 0;
        for (Announcement announcement : due) {
            int claimed = baseMapper.update(null, new LambdaUpdateWrapper<Announcement>()
                    .eq(Announcement::getId, announcement.getId())
                    .eq(Announcement::getStatus, Announcement.STATUS_SCHEDULED)
                    .set(Announcement::getStatus, Announcement.STATUS_PUBLISHED)
                    .set(Announcement::getUpdatedAt, now));
            if (claimed != 1) {
                continue;
            }
            fanOut(announcement.getId(), announcement.getCourseId(), announcement.getTeachingClassId(),
                    announcement.getAdminClassId(), announcement.getTitle(), announcement.getContent(),
                    announcement.getPublisherId());
            published++;
        }
        if (published > 0) {
            log.info("[announcement] 定时发布完成 {} 条", published);
        }
        return published;
    }

    /** 提交后扇出：受众解析与通知落库各自失败都不影响公告本体。 */
    private void fanOut(Long announcementId, Long courseId, Long teachingClassId, Long adminClassId,
                        String title, String content, Long publisherId) {
        try {
            Set<Long> audience = resolveAudience(courseId, teachingClassId, adminClassId);
            if (publisherId != null) {
                audience.add(publisherId);
            }
            Announcement current = this.getById(announcementId);
            notificationService.batchSendNotifications(List.copyOf(audience),
                    title, content, "ANNOUNCEMENT", "ANNOUNCEMENT", "MEDIUM",
                    announcementActionUrl(current), "{\"announcementId\":" + announcementId + "}",
                    "ANNOUNCEMENT:" + announcementId);
            log.info("[announcement] id={} 目标 course={} tc={} adminClass={} 扇出={} 人",
                    announcementId, courseId, teachingClassId, adminClassId, audience.size());
        } catch (RuntimeException e) {
            log.error("[announcement] id={} 扇出失败，公告已发布但通知未送达：{}",
                    announcementId, e.getMessage(), e);
        }
    }

    /** 按互斥目标解析受众 userId 集合（去重、去空）。 */
    private Set<Long> resolveAudience(Long courseId, Long teachingClassId, Long adminClassId) {
        Set<Long> audience = new LinkedHashSet<>();
        if (courseId != null) {
            audience.addAll(enrollmentService.list(new LambdaQueryWrapper<CourseEnrollment>()
                            .eq(CourseEnrollment::getCourseId, courseId)
                            .eq(CourseEnrollment::getApprovalStatus, "APPROVED")
                            .eq(CourseEnrollment::getIsActive, true))
                    .stream().map(CourseEnrollment::getStudentId).toList());
            Course course = courseService.getById(courseId);
            if (course != null && course.getTeacherId() != null) {
                audience.add(course.getTeacherId());
            }
        } else if (teachingClassId != null) {
            audience.addAll(enrollmentService.list(new LambdaQueryWrapper<CourseEnrollment>()
                            .eq(CourseEnrollment::getTeachingClassId, teachingClassId)
                            .eq(CourseEnrollment::getApprovalStatus, "APPROVED")
                            .eq(CourseEnrollment::getIsActive, true))
                    .stream().map(CourseEnrollment::getStudentId).toList());
            TeachingClass tc = teachingClassMapper.selectById(teachingClassId);
            if (tc != null && tc.getLeadTeacherId() != null) {
                audience.add(tc.getLeadTeacherId());
            }
        } else {
            audience.addAll(userService.list(new LambdaQueryWrapper<User>()
                            .eq(User::getAdminClassId, adminClassId)
                            .eq(User::getIsActive, true))
                    .stream().map(User::getId).toList());
            AdminClass adminClass = adminClassMapper.selectById(adminClassId);
            if (adminClass != null && adminClass.getAdvisorTeacherId() != null) {
                audience.add(adminClass.getAdvisorTeacherId());
            }
        }
        audience.remove(null);
        return audience;
    }

    @Override
    public IPage<Announcement> pageVisible(long page, long size, Long userId) {
        AudienceScope scope = audienceScopeOf(userId);
        // 三个维度都无归属 ⇒ 空页直返；否则空 and() 会让 WHERE 退化消失、变成全表可见
        if (scope.courseIds.isEmpty() && scope.teachingClassIds.isEmpty() && scope.adminClassIds.isEmpty()) {
            return new Page<>(page, size);
        }
        LambdaQueryWrapper<Announcement> wrapper = new LambdaQueryWrapper<Announcement>()
                .eq(Announcement::getStatus, Announcement.STATUS_PUBLISHED)
                .and(w -> {
                    if (!scope.courseIds.isEmpty()) {
                        w.or().in(Announcement::getCourseId, scope.courseIds);
                    }
                    if (!scope.teachingClassIds.isEmpty()) {
                        w.or().in(Announcement::getTeachingClassId, scope.teachingClassIds);
                    }
                    if (!scope.adminClassIds.isEmpty()) {
                        w.or().in(Announcement::getAdminClassId, scope.adminClassIds);
                    }
                })
                .orderByDesc(Announcement::getPinned)
                .orderByDesc(Announcement::getPublishAt)
                .orderByDesc(Announcement::getCreatedAt);
        return this.page(new Page<>(page, size), wrapper);
    }

    @Override
    public Announcement getVisible(Long id, Long userId) {
        Announcement announcement = this.getById(id);
        if (announcement == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "公告不存在");
        }
        if (announcement.getStatus() != null
                && !Announcement.STATUS_PUBLISHED.equals(announcement.getStatus())) {
            throw new BusinessException(ApiCode.NOT_FOUND, "公告已撤回或尚未发布");
        }
        AudienceScope scope = audienceScopeOf(userId);
        boolean inCourse = announcement.getCourseId() != null && scope.courseIds.contains(announcement.getCourseId());
        boolean inTeachingClass = announcement.getTeachingClassId() != null
                && scope.teachingClassIds.contains(announcement.getTeachingClassId());
        boolean inAdminClass = announcement.getAdminClassId() != null
                && scope.adminClassIds.contains(announcement.getAdminClassId());
        if (!inCourse && !inTeachingClass && !inAdminClass) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权查看该公告");
        }
        return announcement;
    }

    /** 当前用户在三个目标维度上的归属集合（选课 → 课程/教学班；行政班 → 班级）。 */
    private AudienceScope audienceScopeOf(Long userId) {
        AudienceScope scope = new AudienceScope();
        if (userId == null) {
            return scope;
        }
        List<CourseEnrollment> enrollments = enrollmentService.list(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getStudentId, userId)
                .eq(CourseEnrollment::getApprovalStatus, "APPROVED")
                .eq(CourseEnrollment::getIsActive, true));
        for (CourseEnrollment enrollment : enrollments) {
            if (enrollment.getCourseId() != null) {
                scope.courseIds.add(enrollment.getCourseId());
            }
            if (enrollment.getTeachingClassId() != null) {
                scope.teachingClassIds.add(enrollment.getTeachingClassId());
            }
        }
        for (Course course : courseService.list(new LambdaQueryWrapper<Course>()
                .eq(Course::getTeacherId, userId))) {
            scope.courseIds.add(course.getId());
        }
        for (TeachingClass tc : teachingClassMapper.selectList(new LambdaQueryWrapper<TeachingClass>()
                .eq(TeachingClass::getLeadTeacherId, userId))) {
            scope.teachingClassIds.add(tc.getId());
        }
        User user = userService.getById(userId);
        if (user != null && user.getAdminClassId() != null) {
            scope.adminClassIds.add(user.getAdminClassId());
        }
        for (AdminClass adminClass : adminClassMapper.selectList(new LambdaQueryWrapper<AdminClass>()
                .eq(AdminClass::getAdvisorTeacherId, userId))) {
            scope.adminClassIds.add(adminClass.getId());
        }
        return scope;
    }

    /** 三个目标维度的归属集合（LinkedHashSet 兼作去重）。 */
    private static class AudienceScope {
        final Set<Long> courseIds = new LinkedHashSet<>();
        final Set<Long> teachingClassIds = new LinkedHashSet<>();
        final Set<Long> adminClassIds = new LinkedHashSet<>();
    }
}
