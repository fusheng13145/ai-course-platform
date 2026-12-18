package com.aicourse.communication.domain;


import com.aicourse.shared.web.ApiCode;
import com.aicourse.communication.domain.RealtimePushPhase;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.communication.model.Notification;
import com.aicourse.communication.model.NotificationPreference;
import com.aicourse.communication.model.NotificationUnreadState;
import com.aicourse.communication.domain.NotificationEvent;
import com.aicourse.communication.domain.NotificationEventOutboxPublisher;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.communication.infrastructure.NotificationMapper;
import com.aicourse.communication.infrastructure.NotificationPreferenceMapper;
import com.aicourse.communication.infrastructure.NotificationUnreadStateMapper;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.communication.model.NotificationPreferenceVO;
import com.aicourse.communication.model.NotificationCursorVO;
import com.aicourse.shared.web.websocket.WebSocketSessionManager;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;

/**
 * 消息通知服务实现类
 * 实现通知的发送、查询、已读标记、删除及事件驱动通知等核心逻辑
 */
@Service
@Slf4j
public class NotificationServiceImpl extends ServiceImpl<NotificationMapper, Notification> implements NotificationService {


    private final CourseEnrollmentService courseEnrollmentService;
    private final WebSocketSessionManager webSocketSessionManager;
    private final NotificationPreferenceMapper preferenceMapper;
    private final NotificationUnreadStateMapper unreadStateMapper;
    private final NotificationEventOutboxPublisher eventPublisher;

    public NotificationServiceImpl(CourseEnrollmentService courseEnrollmentService,
                                   WebSocketSessionManager webSocketSessionManager,
                                   NotificationPreferenceMapper preferenceMapper,
                                   NotificationUnreadStateMapper unreadStateMapper,
                                   NotificationEventOutboxPublisher eventPublisher) {
        this.courseEnrollmentService = courseEnrollmentService;
        this.webSocketSessionManager = webSocketSessionManager;
        this.preferenceMapper = preferenceMapper;
        this.unreadStateMapper = unreadStateMapper;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 构建通知实体（不落库）
     * 供单条发送与批量插入复用，避免重复拼接字段
     */
    private Notification buildNotification(Long userId, String title, String content, String category,
                                            String type, String priority, String actionUrl, String data,
                                            Long relatedId, String relatedType) {
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setTitle(title);
        notification.setContent(content);
        notification.setCategory(category);
        notification.setType(type);
        notification.setPriority(priority);
        notification.setActionUrl(actionUrl);
        notification.setData(data);
        notification.setRelatedId(relatedId);
        notification.setRelatedType(relatedType);
        notification.setIsRead(false);
        notification.setCreatedAt(LocalDateTime.now());
        return notification;
    }

    /**
     * 发送单条通知
     * 创建通知实体并保存，默认未读状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Notification sendNotification(Long userId, String title, String content, String category,
                                        String type, String priority, String actionUrl, String data,
                                        Long relatedId, String relatedType) {
        return sendNotification(userId, title, content, category, type, priority, actionUrl, data,
                relatedId, relatedType, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Notification sendNotification(Long userId, String title, String content, String category,
                                         String type, String priority, String actionUrl, String data,
                                         Long relatedId, String relatedType, String dedupeKey) {
        log.info("发送通知");

        if (!isCategoryEnabled(userId, category)) {
            log.info("[notification] 分类免打扰 userId={} category={} 跳过发送", userId, category);
            return null;
        }

        if (userId != null && dedupeKey != null && !dedupeKey.isBlank()) {
            Notification existing = this.getOne(new LambdaQueryWrapper<Notification>()
                    .eq(Notification::getUserId, userId)
                    .eq(Notification::getDedupeKey, dedupeKey)
                    .last("LIMIT 1"), false);
            if (existing != null) {
                log.info("[notification] 幂等命中 userId={} key={} 跳过重复发送", userId, dedupeKey);
                return existing;
            }
        }

        Notification notification = buildNotification(userId, title, content, category, type, priority, actionUrl, data, relatedId, relatedType);
        if (dedupeKey != null && !dedupeKey.isBlank()) {
            notification.setDedupeKey(dedupeKey);
        }
        this.save(notification);
        adjustUnread(notification.getUserId(), 1L, notification.getId());
        pushRealtimeAfterCommit(List.of(notification));
        return notification;
    }

    /**
     * 批量发送通知
     * 构建通知列表后一次性 saveBatch 批量插入，避免逐条 save 产生的 N 次单条 INSERT
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchSendNotifications(List<Long> userIds, String title, String content, String category,
                                       String type, String priority, String actionUrl, String data) {
        batchSendNotifications(userIds, title, content, category, type, priority, actionUrl, data, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchSendNotifications(List<Long> userIds, String title, String content, String category,
                                       String type, String priority, String actionUrl, String data,
                                       String dedupeKey) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        Set<Long> muted = mutedRecipients(userIds, category);
        Set<Long> skipped = new LinkedHashSet<>();
        if (dedupeKey != null && !dedupeKey.isBlank()) {
            List<Notification> existing = this.list(new LambdaQueryWrapper<Notification>()
                    .eq(Notification::getDedupeKey, dedupeKey)
                    .in(Notification::getUserId, userIds));
            for (Notification row : existing) {
                if (row.getUserId() != null) {
                    skipped.add(row.getUserId());
                }
            }
        }
        List<Notification> notifications = new ArrayList<>(userIds.size() - skipped.size());
        for (Long userId : userIds) {
            if (skipped.contains(userId) || muted.contains(userId)) {
                continue;
            }
            Notification notification = buildNotification(userId, title, content, category, type, priority,
                    actionUrl, data, null, null);
            if (dedupeKey != null && !dedupeKey.isBlank()) {
                notification.setDedupeKey(dedupeKey);
            }
            notifications.add(notification);
        }
        if (notifications.isEmpty()) {
            log.info("[notification] 批量无有效接收人 key={} 接收人={} 免打扰={}", dedupeKey, userIds.size(), muted.size());
            return;
        }
        this.saveBatch(notifications);
        for (Notification notification : notifications) {
            adjustUnread(notification.getUserId(), 1L, notification.getId());
        }
        pushRealtimeAfterCommit(notifications);
    }

    /**
     * 事务提交后再推送实时消息。
     * <p>
     * 事务内提前推送会让收件人在落库提交前收到通知：一旦后续步骤回滚，
     * 客户端已弹出的「新消息」在服务端并不存在（公告发布尤甚）。存在事务时
     * 注册 afterCommit 回调，回滚即自然丢弃；无事务时保持同步推送。
     */
    private void pushRealtimeAfterCommit(List<Notification> notifications) {
        if (notifications == null || notifications.isEmpty()) {
            return;
        }
        if (!RealtimePushPhase.isAfterCommit()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            List<Notification> pending = List.copyOf(notifications);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    pending.forEach(NotificationServiceImpl.this::pushRealtime);
                }
            });
            return;
        }
        // 公告扇出发生在原事务的 afterCommit 中：此时同步器仍注册但真实事务已结束，
        // 再注册 afterCommit 永远不会触发。此处必须直接推送，否则通知落库而实时帧丢失。
        notifications.forEach(this::pushRealtime);
    }

    /**
     * 实时推送单条通知到收件人在线连接（Best-Effort）。
     * 令牌已在握手阶段校验，此处仅做尽力推送；失败不影响通知落库。
     */
    private void pushRealtime(Notification notification) {
        if (notification == null || notification.getUserId() == null) {
            return;
        }
        try {
            Map<String, Object> data = new HashMap<>();
            data.put("id", notification.getId());
            data.put("title", notification.getTitle() != null ? notification.getTitle() : "");
            data.put("content", notification.getContent() != null ? notification.getContent() : "");
            data.put("category", notification.getCategory());
            data.put("type", notification.getType());
            data.put("priority", notification.getPriority());
            data.put("isRead", Boolean.TRUE.equals(notification.getIsRead()));
            if (notification.getActionUrl() != null) data.put("actionUrl", notification.getActionUrl());
            if (notification.getRelatedId() != null) data.put("relatedId", notification.getRelatedId());
            if (notification.getRelatedType() != null) data.put("relatedType", notification.getRelatedType());
            Long announcementId = extractAnnouncementId(notification.getData());
            if (announcementId != null) data.put("announcementId", announcementId);
            if (notification.getCreatedAt() != null) data.put("createdAt", notification.getCreatedAt().toString());

            Map<String, Object> payload = new HashMap<>();
            payload.put("type", "notification.new");
            payload.put("data", data);

            webSocketSessionManager.sendToUser(notification.getUserId(), payload);
        } catch (Exception e) {
            log.warn("实时推送通知失败: notificationId={}, userId={}", notification.getId(), notification.getUserId(), e);
        }
    }

    /**
     * 从通知 data JSON 中取 announcementId（公告扇出只把公告 ID 放在 data 里，
     * 实时帧若不带出，学生点开推送会落到通知中心而不是公告详情）。
     */
    private Long extractAnnouncementId(String data) {
        if (data == null || data.isBlank()) {
            return null;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\"announcementId\"\\s*:\\s*(\\d+)")
                .matcher(data);
        return matcher.find() ? Long.valueOf(matcher.group(1)) : null;
    }

    /**
     * 标记单条通知为已读
     * 校验通知归属权后更新已读状态和读取时间
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markAsRead(Long notificationId, Long userId) {
        Notification notification = this.getById(notificationId);
        if (notification == null) {
            throw new BusinessException("通知不存在");
        }
        if (!notification.getUserId().equals(userId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作该通知");
        }
        boolean wasUnread = !Boolean.TRUE.equals(notification.getIsRead());
        notification.setIsRead(true);
        notification.setReadAt(LocalDateTime.now());
        boolean updated = this.updateById(notification);
        if (updated && wasUnread) {
            adjustUnread(userId, -1L, 0L);
        }
    }

    /**
     * 将用户所有未读通知批量标记为已读
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markAllAsRead(Long userId) {
        this.lambdaUpdate()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, false)
                .set(Notification::getIsRead, true)
                .set(Notification::getReadAt, LocalDateTime.now())
                .update();
        ensureUnreadState(userId);
        unreadStateMapper.resetUnread(userId);
    }

    /**
     * 获取用户未读通知数量。
     *
     * <p>未读状态行只是派生缓存：历史批量落库/外部写入可能绕过增量维护导致漂移，
     * 因此读取时以通知表真实未读数对账并自愈状态行，保证未读接口与列表口径一致。</p>
     */
    @Override
    public Long getUnreadCount(Long userId) {
        if (userId == null) {
            return 0L;
        }
        long actual = countUnread(userId);
        NotificationUnreadState state = unreadStateMapper.selectById(userId);
        if (state == null) {
            unreadStateMapper.initIfAbsent(userId, actual, latestNotificationId(userId));
            return actual;
        }
        long cached = state.getUnreadCount() == null ? 0L : state.getUnreadCount();
        if (cached != actual) {
            log.warn("[notification] 未读数漂移自愈 userId={} cached={} actual={}", userId, cached, actual);
            unreadStateMapper.repairUnread(userId, cached, actual);
        }
        return actual;
    }

    private long countUnread(Long userId) {
        return this.count(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, false));
    }

    private long latestNotificationId(Long userId) {
        Notification latest = this.getOne(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .orderByDesc(Notification::getId)
                .last("LIMIT 1"), false);
        return latest == null || latest.getId() == null ? 0L : latest.getId();
    }

    /**
     * 分页获取用户通知列表（支持分类和已读状态筛选）
     */
    @Override
    public Page<Notification> getUserNotifications(Long userId, String category, Boolean isRead, int page, int size) {
        Page<Notification> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Notification> queryWrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(category != null && !category.isEmpty(), Notification::getCategory, category)
                .eq(isRead != null, Notification::getIsRead, isRead)
                .orderByDesc(Notification::getCreatedAt);
        Page<Notification> result = this.page(pageParam, queryWrapper);
        return result;
    }

    /**
     * 分页获取当前用户在指定课程下的通知（课程页「通知」数据源）。
     */
    @Override
    public Page<Notification> getCourseNotifications(Long userId, Long courseId, int page, int size) {
        Page<Notification> result = baseMapper.selectCourseNotifications(
                new Page<>(page, size), userId, courseId);
        return result;
    }

    /**
     * 删除通知（校验归属权）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteNotification(Long notificationId, Long userId) {
        log.info("删除通知");

        Notification notification = this.getById(notificationId);
        if (notification == null) {
            throw new BusinessException("通知不存在");
        }
        if (!notification.getUserId().equals(userId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权删除该通知");
        }
        boolean wasUnread = !Boolean.TRUE.equals(notification.getIsRead());
        this.removeById(notificationId);
        if (wasUnread) {
            adjustUnread(userId, -1L, 0L);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteByDedupeKey(String dedupeKey) {
        if (dedupeKey == null || dedupeKey.isBlank()) {
            return 0;
        }
        List<Notification> unread = this.list(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getDedupeKey, dedupeKey)
                .eq(Notification::getIsRead, false));
        int removed = baseMapper.delete(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getDedupeKey, dedupeKey));
        for (Notification row : unread) {
            if (row.getUserId() != null) {
                adjustUnread(row.getUserId(), -1L, 0L);
            }
        }
        log.info("按幂等键清理通知: dedupeKey={}, removed={}", dedupeKey, removed);
        return removed;
    }

    /** 增量调整未读计数；用户/通知为空时跳过。 */
    private void adjustUnread(Long userId, long delta, Long lastId) {
        if (userId == null) {
            return;
        }
        try {
            unreadStateMapper.addDelta(userId, delta, lastId == null ? 0L : Math.max(lastId, 0L));
        } catch (RuntimeException e) {
            // 计数是派生数据：写失败不能影响通知主流程，下一次读取会走兜底初始化。
            log.warn("[notification] 未读计数更新失败 userId={} delta={}: {}", userId, delta, e.getMessage());
        }
    }

    /** 兼容历史用户：无计数行时按通知表初始化一次并返回初始值，之后只走增量。 */
    private long ensureUnreadState(Long userId) {
        if (userId == null) {
            return 0L;
        }
        NotificationUnreadState existing = unreadStateMapper.selectById(userId);
        if (existing != null) {
            return existing.getUnreadCount() == null ? 0L : existing.getUnreadCount();
        }
        long count = this.count(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, false));
        Notification latest = this.getOne(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .orderByDesc(Notification::getId)
                .last("LIMIT 1"), false);
        long lastId = latest == null || latest.getId() == null ? 0L : latest.getId();
        unreadStateMapper.initIfAbsent(userId, count, lastId);
        return count;
    }

    /**
     * 兼容入口：历史生产者仍用字符串事件；统一转成类型化事件后走同一条处理链。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void onEvent(String eventType, Map<String, Object> eventData) {
        NotificationEvent event;
        try {
            event = NotificationEvent.fromPayload(eventType, eventData);
        } catch (IllegalArgumentException e) {
            log.warn("[notification] 忽略未知事件类型: {}", eventType);
            return;
        }
        handleEvent(event);
    }

    @Override
    public void publishEvent(NotificationEvent event, String dedupeKey) {
        eventPublisher.publish(event, dedupeKey);
    }

    /**
     * 穷尽处理所有事件类型：新增 sealed 事件后漏写分支会编译失败，不会静默吞掉。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handleEvent(NotificationEvent event) {
        if (event == null) {
            return;
        }
        switch (event) {
            case NotificationEvent.TaskCreated e -> handleTaskCreated(e);
            case NotificationEvent.ExamPublished e -> handleExamPublished(e);
            case NotificationEvent.SubmissionGraded e -> handleSubmissionGraded(e);
            case NotificationEvent.SubmissionCreated e -> handleSubmissionCreated(e);
            case NotificationEvent.SubmissionReturned e -> handleSubmissionReturned(e);
            case NotificationEvent.DiscussionReplied e -> handleDiscussionReplied(e);
            case NotificationEvent.DiscussionMentioned e -> handleDiscussionMentioned(e);
        }
    }

    private void handleTaskCreated(NotificationEvent.TaskCreated event) {
        Long courseId = event.courseId();
        String taskTitle = event.taskTitle();
        Long taskId = event.taskId();
        if (courseId == null) {
            return;
        }
        List<CourseEnrollment> enrollments = courseEnrollmentService.list(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getApprovalStatus, "APPROVED")
                        .eq(CourseEnrollment::getIsActive, true)
        );
        if (enrollments == null || enrollments.isEmpty()) {
            return;
        }
        List<Notification> notifications = new ArrayList<>(enrollments.size());
        for (CourseEnrollment enrollment : enrollments) {
            notifications.add(buildNotification(
                    enrollment.getStudentId(),
                    "新作业发布",
                    "课程发布了新作业：" + taskTitle + "，请及时完成提交。",
                    "ASSIGNMENT",
                    "TASK_CREATED",
                    "MEDIUM",
                    "/tasks/" + taskId,
                    null,
                    taskId,
                    "TASK"
            ));
        }
        this.saveBatch(notifications);
        for (Notification notification : notifications) {
            adjustUnread(notification.getUserId(), 1L, notification.getId());
        }
        pushRealtimeAfterCommit(notifications);
    }

    /**
     * T-12：学生提交/重交作业 → 一次性通知课程教师及时批阅。
     *
     * <p>重交沿用同一条提交记录，故不写去重键，保证每次重交都能再次提醒教师。</p>
     */
    private void handleSubmissionCreated(NotificationEvent.SubmissionCreated event) {
        Long teacherId = event.teacherId();
        Long submissionId = event.submissionId();
        Long courseId = event.courseId();
        if (teacherId == null || submissionId == null) {
            return;
        }
        String taskTitle = event.taskTitle() == null || event.taskTitle().isBlank()
                ? "作业" : event.taskTitle();
        String studentName = event.studentName() == null || event.studentName().isBlank()
                ? "学生" : event.studentName();
        String attempt = event.attemptNumber() == null || event.attemptNumber().isBlank()
                ? "1" : event.attemptNumber();
        boolean resubmitted = Boolean.TRUE.equals(event.resubmitted());
        sendNotification(
                teacherId,
                resubmitted ? "学生重交了作业" : "收到新作业提交",
                studentName + (resubmitted ? " 重交了《" : " 提交了《") + taskTitle
                        + "》（第 " + attempt + " 次），请及时批阅。",
                "ASSIGNMENT",
                "SUBMISSION_CREATED",
                "MEDIUM",
                courseId != null ? "/teacher/courses/" + courseId + "/grading" : "/teacher/courses",
                null,
                submissionId,
                "SUBMISSION",
                null
        );
    }

    /**
     * 作业被退回 → 通知学生按意见修改后重交。
     *
     * <p>与「批阅完成」不同，退回是<b>待办型</b>提醒：不写去重键，允许教师二次退回再次提醒；
     * 原因原文来自教师填写（可能为空），空时给固定文案，避免出现「退回原因：null」。</p>
     */
    private void handleSubmissionReturned(NotificationEvent.SubmissionReturned event) {
        Long studentId = event.studentId();
        if (studentId == null) {
            return;
        }
        String taskTitle = event.taskTitle() == null || event.taskTitle().isBlank()
                ? "作业" : event.taskTitle();
        String reason = event.reason() == null || event.reason().isBlank()
                ? "未填写退回原因" : event.reason().trim();
        Long taskId = event.taskId();
        sendNotification(
                studentId,
                "作业被退回",
                "您的作业《" + taskTitle + "》被退回，请按意见修改后重新提交。退回原因：" + reason,
                "ASSIGNMENT",
                "SUBMISSION_RETURNED",
                "HIGH",
                taskId != null ? "/assignment/" + taskId : "/submissions/" + event.submissionId(),
                null,
                event.submissionId(),
                "SUBMISSION",
                null
        );
    }

    private void handleExamPublished(NotificationEvent.ExamPublished event) {
        Long courseId = event.courseId();
        String examTitle = event.examTitle();
        Long examId = event.examId();
        if (courseId == null) {
            return;
        }
        // 受众口径与公告/成绩一致：只发在读且审批通过的选课学生；退课与待审批学生不该被考试通知打扰
        List<CourseEnrollment> enrollments = courseEnrollmentService.list(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getApprovalStatus, "APPROVED")
                        .eq(CourseEnrollment::getIsActive, true)
        );
        if (enrollments == null || enrollments.isEmpty()) {
            return;
        }
        List<Notification> notifications = new ArrayList<>(enrollments.size());
        for (CourseEnrollment enrollment : enrollments) {
            notifications.add(buildNotification(
                    enrollment.getStudentId(),
                    "新考试通知",
                    "课程发布了新考试：" + examTitle + "，请提前做好准备。",
                    "EXAM",
                    "EXAM_PUBLISHED",
                    "HIGH",
                    "/exams/" + examId,
                    null,
                    examId,
                    "EXAM"
            ));
        }
        this.saveBatch(notifications);
        for (Notification notification : notifications) {
            adjustUnread(notification.getUserId(), 1L, notification.getId());
        }
        pushRealtimeAfterCommit(notifications);
    }

    private void handleSubmissionGraded(NotificationEvent.SubmissionGraded event) {
        Long studentId = event.studentId();
        String taskTitle = event.taskTitle();
        Long submissionId = event.submissionId();
        if (studentId == null) {
            return;
        }
        sendNotification(
                studentId,
                "作业批阅完成",
                "您的作业《" + taskTitle + "》已完成批阅，请查看评分和反馈。",
                "ASSIGNMENT",
                "SUBMISSION_GRADED",
                "MEDIUM",
                "/submissions/" + submissionId,
                null,
                submissionId,
                "SUBMISSION",
                "SUBMISSION_GRADED:" + submissionId
        );
    }

    private void handleDiscussionReplied(NotificationEvent.DiscussionReplied event) {
        Long recipientId = event.recipientId();
        Long topicId = event.topicId();
        String topicTitle = event.topicTitle();
        Long postId = event.postId();
        if (recipientId == null) {
            return;
        }
        sendNotification(
                recipientId,
                "收到新的讨论回复",
                "您在讨论《" + topicTitle + "》中收到了新的回复，点击查看详情。",
                "DISCUSSION",
                "DISCUSSION_REPLIED",
                "MEDIUM",
                "/discussion/topic/" + topicId,
                null,
                postId,
                "DISCUSSION_POST",
                "DISCUSSION_REPLIED:" + postId
        );
    }

    private void handleDiscussionMentioned(NotificationEvent.DiscussionMentioned event) {
        Long recipientId = event.recipientId();
        Long topicId = event.topicId();
        String topicTitle = event.topicTitle();
        Long postId = event.postId();
        if (recipientId == null) {
            return;
        }
        sendNotification(
                recipientId,
                "有人在讨论中@了你",
                "您在讨论《" + topicTitle + "》中被提及，点击查看详情。",
                "DISCUSSION",
                "DISCUSSION_MENTIONED",
                "MEDIUM",
                "/discussion/topic/" + topicId,
                null,
                postId,
                "DISCUSSION_POST",
                "DISCUSSION_MENTIONED:" + postId + ":" + recipientId
        );
    }

    /**
     * 按分类分组获取用户未读通知数
     */
    @Override
    public Map<String, Long> getUnreadGroupedByCategory(Long userId) {
        // 查询用户所有未读通知
        LambdaQueryWrapper<Notification> queryWrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, false);
        List<Notification> unreadNotifications = this.list(queryWrapper);

        // 按category分组统计
        Map<String, Long> grouped = unreadNotifications.stream()
                .collect(Collectors.groupingBy(
                        n -> n.getCategory() != null ? n.getCategory() : "OTHER",
                        Collectors.counting()
                ));

        return grouped;
    }

    @Override
    public NotificationCursorVO getSince(Long userId, Long lastId, Integer limit) {
        int size = limit == null ? 50 : Math.min(Math.max(limit, 1), 200);
        long cursor = 0L;
        if (lastId != null && lastId > 0L) {
            cursor = lastId;
        }
        List<Notification> rows = this.list(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .gt(Notification::getId, cursor)
                .orderByAsc(Notification::getId)
                .last("LIMIT " + (size + 1)));
        boolean hasMore = rows.size() > size;
        if (hasMore) {
            rows = rows.subList(0, size);
        }
        NotificationCursorVO vo = new NotificationCursorVO();
        vo.setNotifications(rows);
        vo.setHasMore(hasMore);
        Long latestId = cursor;
        if (!rows.isEmpty()) {
            latestId = rows.get(rows.size() - 1).getId();
        }
        vo.setLatestId(latestId);
        return vo;
    }

    @Override
    public NotificationPreferenceVO getPreferences(Long userId) {
        if (userId == null) {
            return NotificationPreferenceVO.defaults();
        }
        return NotificationPreferenceVO.from(preferenceMapper.selectById(userId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public NotificationPreferenceVO updatePreferences(Long userId, NotificationPreferenceVO changes) {
        if (userId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "缺少用户信息");
        }
        NotificationPreference preference = preferenceMapper.selectById(userId);
        boolean insert = preference == null;
        if (insert) {
            preference = new NotificationPreference();
            preference.setUserId(userId);
            preference.setAssignmentEnabled(true);
            preference.setCourseEnabled(true);
            preference.setAnnouncementEnabled(true);
        }
        if (changes != null) {
            if (changes.getAssignmentEnabled() != null) {
                preference.setAssignmentEnabled(changes.getAssignmentEnabled());
            }
            if (changes.getCourseEnabled() != null) {
                preference.setCourseEnabled(changes.getCourseEnabled());
            }
            if (changes.getAnnouncementEnabled() != null) {
                preference.setAnnouncementEnabled(changes.getAnnouncementEnabled());
            }
        }
        preference.setUpdatedAt(LocalDateTime.now());
        if (insert) {
            preferenceMapper.insert(preference);
        } else {
            preferenceMapper.updateById(preference);
        }
        return NotificationPreferenceVO.from(preference);
    }

    @Override
    public boolean isCategoryEnabled(Long userId, String category) {
        String key = categoryKey(category);
        if (userId == null || key == null) {
            return true;
        }
        return enabledFor(preferenceMapper.selectById(userId), key);
    }

    /** 批量查询免打扰接收人，避免逐用户查库。 */
    private Set<Long> mutedRecipients(Collection<Long> userIds, String category) {
        String key = categoryKey(category);
        if (key == null || userIds == null || userIds.isEmpty()) {
            return Set.of();
        }
        List<Long> ids = userIds.stream().filter(id -> id != null).distinct().toList();
        if (ids.isEmpty()) {
            return Set.of();
        }
        List<NotificationPreference> preferences = preferenceMapper.selectBatchIds(ids);
        if (preferences == null || preferences.isEmpty()) {
            return Set.of();
        }
        Set<Long> muted = new LinkedHashSet<>();
        for (NotificationPreference preference : preferences) {
            if (preference.getUserId() != null && !enabledFor(preference, key)) {
                muted.add(preference.getUserId());
            }
        }
        return muted;
    }

    private static boolean enabledFor(NotificationPreference preference, String key) {
        if (preference == null) {
            return true;
        }
        Boolean value = switch (key) {
            case "COURSE" -> preference.getCourseEnabled();
            case "ANNOUNCEMENT" -> preference.getAnnouncementEnabled();
            case "ASSIGNMENT" -> preference.getAssignmentEnabled();
            default -> true;
        };
        return value == null || value;
    }

    private static String categoryKey(String category) {
        if (category == null || category.isBlank()) {
            return null;
        }
        String key = category.trim().toUpperCase(Locale.ROOT);
        return ("COURSE".equals(key) || "ANNOUNCEMENT".equals(key) || "ASSIGNMENT".equals(key)) ? key : null;
    }
}
