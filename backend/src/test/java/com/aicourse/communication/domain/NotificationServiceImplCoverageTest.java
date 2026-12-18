package com.aicourse.communication.domain;

import com.aicourse.communication.model.NotificationCursorVO;
import com.aicourse.communication.model.NotificationPreference;
import com.aicourse.communication.model.NotificationPreferenceVO;
import com.aicourse.communication.domain.RealtimePushPhase;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.communication.model.Notification;
import com.aicourse.communication.model.NotificationUnreadState;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.communication.infrastructure.NotificationMapper;
import com.aicourse.communication.infrastructure.NotificationPreferenceMapper;
import com.aicourse.communication.infrastructure.NotificationUnreadStateMapper;
import com.aicourse.communication.domain.NotificationEvent;
import com.aicourse.communication.domain.NotificationEventOutboxPublisher;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.shared.web.websocket.WebSocketSessionManager;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * NotificationServiceImpl 覆盖率补测（I-04 第七批）。
 *
 * <p>覆盖批量发送 null、实时推送可空字段与推送异常、已读/删除成功路径、
 * 列表 XSS 转义空值、事件驱动各事件缺字段与 @提及、分类未读分组。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationServiceImplCoverageTest {

    @Mock private NotificationMapper notificationMapper;
    @Mock private NotificationPreferenceMapper preferenceMapper;
    @Mock private NotificationUnreadStateMapper unreadStateMapper;
    @Mock private NotificationEventOutboxPublisher eventPublisher;
    @Mock private CourseEnrollmentService courseEnrollmentService;
    @Mock private WebSocketSessionManager webSocketSessionManager;
    private NotificationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new NotificationServiceImpl(courseEnrollmentService, webSocketSessionManager,
                preferenceMapper, unreadStateMapper, eventPublisher));
        ReflectionTestUtils.setField(service, "baseMapper", notificationMapper);
        lenient().doReturn(true).when(service).saveBatch(any());
        lenient().doNothing().when(webSocketSessionManager).sendToUser(anyLong(), anyMap());
    }

    private Notification notification(Long id, Long userId, String title, String content, String category) {
        Notification n = new Notification();
        n.setId(id);
        n.setUserId(userId);
        n.setTitle(title);
        n.setContent(content);
        n.setCategory(category);
        n.setIsRead(false);
        return n;
    }

    private CourseEnrollment enrollment(Long studentId) {
        CourseEnrollment e = new CourseEnrollment();
        e.setStudentId(studentId);
        return e;
    }

    // ===================== 发送与实时推送 =====================

    @Test
    @DisplayName("批量发送：userIds 为 null 时直接返回")
    void batchSend_nullList() {
        service.batchSendNotifications(null, "t", "c", "C", "T", "L", "/u", null);

        verify(service, never()).saveBatch(any());
        verify(webSocketSessionManager, never()).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("单条发送：userId 为 null 时不推送但仍落库")
    void sendNotification_nullUserIdNoPush() {
        service.sendNotification(null, "t", "c", "C", "T", "L", "/u", null, null, null);

        verify(webSocketSessionManager, never()).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("单条发送：标题/正文/跳转/关联均为 null 且推送异常被吞掉")
    void sendNotification_nullFieldsAndPushFailure() {
        doThrow(new RuntimeException("ws down")).when(webSocketSessionManager)
                .sendToUser(anyLong(), anyMap());

        assertDoesNotThrow(() -> service.sendNotification(
                100L, null, null, null, null, null, null, null, null, null));

        verify(webSocketSessionManager).sendToUser(eq(100L), anyMap());
    }

    @Test
    @DisplayName("实时推送：存在事务时推迟到提交后，回滚不推送")
    void sendNotification_deferredUntilCommit() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            service.sendNotification(100L, "t", "c", "C", "T", "L", "/u", null, null, null);

            verify(webSocketSessionManager, never()).sendToUser(anyLong(), anyMap());

            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                    .forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);
            verify(webSocketSessionManager).sendToUser(eq(100L), anyMap());
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("幂等键：同一用户同一事件已有通知时直接复用，不再落库与推送")
    void sendNotification_dedupeHitSkipsInsertAndPush() {
        Notification existing = notification(5L, 100L, "旧标题", "旧内容", "A");
        existing.setDedupeKey("SUBMISSION_GRADED:9");
        lenient().doReturn(existing).when(service).getOne(any(), eq(false));

        Notification result = service.sendNotification(100L, "新标题", "新内容", "A", "T", "LOW", "/u",
                null, 9L, "SUBMISSION", "SUBMISSION_GRADED:9");

        assertSame(existing, result);
        verify(service, never()).save(any());
        verify(webSocketSessionManager, never()).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("批量幂等：已命中的接收人跳过，其余接收人仍各落一条")
    void batchSend_dedupeSkipsOnlyExistingRecipients() {
        Notification existing = notification(5L, 1L, "旧", "旧", "A");
        existing.setDedupeKey("ANNOUNCEMENT:7");
        lenient().doReturn(List.of(existing)).when(service)
                .list(org.mockito.ArgumentMatchers.<Wrapper<Notification>>any());

        service.batchSendNotifications(List.of(1L, 2L), "开学通知", "正文", "ANNOUNCEMENT",
                "ANNOUNCEMENT", "MEDIUM", "/notifications", "{}", "ANNOUNCEMENT:7");

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<Notification>> captor =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(service).saveBatch(captor.capture());
        assertEquals(1, captor.getValue().size());
        assertEquals(2L, captor.getValue().get(0).getUserId());
        assertEquals("ANNOUNCEMENT:7", captor.getValue().get(0).getDedupeKey());
        verify(webSocketSessionManager, times(1)).sendToUser(eq(2L), anyMap());
    }

    @Test
    @DisplayName("公告 afterCommit 扇出：直接推送，不等待一个不会再触发的提交回调")
    void batchSend_duringAfterCommitFanOut_pushesDirectly() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            RealtimePushPhase.runAfterCommit(() -> service.batchSendNotifications(List.of(9L),
                    "公告", "正文", "ANNOUNCEMENT", "ANNOUNCEMENT", "MEDIUM", "/notifications",
                    "{\"announcementId\": 34}", null));

            @SuppressWarnings("unchecked")
            org.mockito.ArgumentCaptor<List<Notification>> captor =
                    org.mockito.ArgumentCaptor.forClass(List.class);
            verify(service).saveBatch(captor.capture());
            verify(webSocketSessionManager).sendToUser(eq(9L), anyMap());
            assertEquals(1, captor.getValue().size());
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    // ===================== 已读与删除 =====================

    @Test
    @DisplayName("标记已读：归属者本人更新已读与读取时间")
    void markAsRead_success() {
        Notification n = notification(1L, 100L, "t", "c", "A");
        when(notificationMapper.selectById(1L)).thenReturn(n);

        service.markAsRead(1L, 100L);

        assertTrue(n.getIsRead());
        assertNotNull(n.getReadAt());
    }

    @Test
    @DisplayName("删除通知：归属者本人删除；不存在时抛异常")
    void deleteNotification_successAndNotFound() {
        Notification n = notification(2L, 100L, "t", "c", "A");
        when(notificationMapper.selectById(2L)).thenReturn(n);
        when(notificationMapper.selectById(99L)).thenReturn(null);

        service.deleteNotification(2L, 100L);
        assertThrows(BusinessException.class, () -> service.deleteNotification(99L, 100L));

        verify(notificationMapper).deleteById(2L);
    }

    // ===================== 列表与转义 =====================

    @Test
    @DisplayName("用户通知列表：分类非空+已读筛选，标题/正文为 null 不转义")
    void getUserNotifications_filteredAndNullText() {
        Notification n = notification(3L, 100L, null, null, "A");
        Page<Notification> p = new Page<>(1, 10);
        p.setRecords(List.of(n));
        when(notificationMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(p);

        Page<Notification> result = service.getUserNotifications(100L, "A", true, 1, 10);

        assertEquals(1, result.getRecords().size());
        assertNull(result.getRecords().get(0).getTitle());
        assertNull(result.getRecords().get(0).getContent());
    }

    @Test
    @DisplayName("用户通知列表：分类空串不加条件，records 为 null 时安全返回")
    void getUserNotifications_emptyCategoryAndNullRecords() {
        Page<Notification> p = new Page<>(1, 10);
        p.setRecords(null);
        when(notificationMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(p);

        Page<Notification> result = service.getUserNotifications(100L, "", false, 1, 10);

        assertNull(result.getRecords());
    }

    @Test
    @DisplayName("课程通知：records 为 null 时安全返回")
    void getCourseNotifications_nullRecords() {
        Page<Notification> p = new Page<>(1, 10);
        p.setRecords(null);
        when(notificationMapper.selectCourseNotifications(any(Page.class), eq(100L), eq(1L))).thenReturn(p);

        Page<Notification> result = service.getCourseNotifications(100L, 1L, 1, 10);

        assertNull(result.getRecords());
    }

    // ===================== 事件驱动：任务/考试 =====================

    @Test
    @DisplayName("任务创建：courseId 缺失直接返回")
    void taskCreated_missingCourseId() {
        service.onEvent("TASK_CREATED", Map.of());

        verify(courseEnrollmentService, never()).list(any(Wrapper.class));
    }

    @Test
    @DisplayName("任务创建：标题/任务ID 缺失取默认，选课为 null/空均返回")
    void taskCreated_defaultFieldsAndEmptyEnrollments() {
        when(courseEnrollmentService.list(any(Wrapper.class))).thenReturn(null, List.of());

        service.onEvent("TASK_CREATED", Map.of("courseId", 10L));
        service.onEvent("TASK_CREATED", Map.of("courseId", 10L));

        verify(service, never()).saveBatch(any());
    }

    @Test
    @DisplayName("考试发布：courseId 缺失直接返回；标题/考试ID 缺失取默认")
    void examPublished_missingAndDefaultFields() {
        service.onEvent("EXAM_PUBLISHED", Map.of());

        when(courseEnrollmentService.list(any(Wrapper.class))).thenReturn(List.of());

        service.onEvent("EXAM_PUBLISHED", Map.of("courseId", 10L));

        verify(service, never()).saveBatch(any());
    }

    // ===================== 事件驱动：批阅/讨论 =====================

    @Test
    @DisplayName("作业批阅：studentId 缺失直接返回；标题/提交ID 缺失取默认")
    void submissionGraded_missingAndDefaultFields() {
        service.onEvent("SUBMISSION_GRADED", Map.of());
        service.onEvent("SUBMISSION_GRADED", Map.of("studentId", 100L));

        verify(webSocketSessionManager, times(1)).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("讨论回复：recipientId 缺失直接返回；标题/主题/帖子ID 缺失取默认")
    void discussionReplied_missingAndDefaultFields() {
        service.onEvent("DISCUSSION_REPLIED", Map.of());
        service.onEvent("DISCUSSION_REPLIED", Map.of("recipientId", 100L));

        verify(webSocketSessionManager, times(1)).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("讨论@提及：完整事件推送；recipientId 缺失直接返回")
    void discussionMentioned_fullAndMissing() {
        service.onEvent("DISCUSSION_MENTIONED", Map.of());
        service.onEvent("DISCUSSION_MENTIONED", Map.of(
                "recipientId", 100L, "topicId", 1L, "topicTitle", "话题", "postId", 9L));

        verify(webSocketSessionManager, times(1)).sendToUser(eq(100L), anyMap());
    }

    // ===================== 分类未读分组 =====================

    @Test
    @DisplayName("未读分类分组：category 为 null 归入 OTHER")
    void unreadGroupedByCategory() {
        when(notificationMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                notification(1L, 100L, "t", "c", null),
                notification(2L, 100L, "t", "c", "ASSIGNMENT"),
                notification(3L, 100L, "t", "c", "ASSIGNMENT")));

        Map<String, Long> grouped = service.getUnreadGroupedByCategory(100L);

        assertEquals(1L, grouped.get("OTHER"));
        assertEquals(2L, grouped.get("ASSIGNMENT"));
    }

    // ===================== 学生提交/重交通知教师 =====================

    @Test
    @DisplayName("学生提交：完整事件按首次提交文案通知教师")
    void submissionCreated_firstSubmission() {
        doReturn(null).when(service).sendNotification(anyLong(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any());

        service.onEvent("SUBMISSION_CREATED", Map.of(
                "teacherId", 200L,
                "courseId", 10L,
                "taskTitle", "作业一",
                "submissionId", 99L,
                "studentName", "张三",
                "attemptNumber", "2",
                "resubmitted", false));

        verify(service).sendNotification(eq(200L), eq("收到新作业提交"),
                eq("张三 提交了《作业一》（第 2 次），请及时批阅。"), eq("ASSIGNMENT"),
                eq("SUBMISSION_CREATED"), eq("MEDIUM"), eq("/teacher/courses/10/grading"),
                isNull(), eq(99L), eq("SUBMISSION"), isNull());
    }

    @Test
    @DisplayName("学生重交：标题/姓名/次数缺省时取默认文案，无课程走课程列表")
    void submissionCreated_resubmitDefaultsAndNoCourse() {
        doReturn(null).when(service).sendNotification(anyLong(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any());

        service.onEvent("SUBMISSION_CREATED", Map.of(
                "teacherId", 200L,
                "submissionId", 99L,
                "taskTitle", " ",
                "studentName", "",
                "attemptNumber", "",
                "resubmitted", "true"));

        verify(service).sendNotification(eq(200L), eq("学生重交了作业"),
                eq("学生 重交了《作业》（第 1 次），请及时批阅。"), eq("ASSIGNMENT"),
                eq("SUBMISSION_CREATED"), eq("MEDIUM"), eq("/teacher/courses"),
                isNull(), eq(99L), eq("SUBMISSION"), isNull());
    }

    @Test
    @DisplayName("学生提交：teacherId 或 submissionId 缺失时不通知")
    void submissionCreated_missingRequiredIds() {
        service.onEvent("SUBMISSION_CREATED", Map.of("submissionId", 99L));
        service.onEvent("SUBMISSION_CREATED", Map.of("teacherId", 200L));

        verify(service, never()).sendNotification(anyLong(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("学生提交：字段为 null 时全部取默认并保留首次提交文案")
    void submissionCreated_nullFieldsUseDefaults() {
        doReturn(null).when(service).sendNotification(anyLong(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any());
        Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("teacherId", 200L);
        payload.put("submissionId", 99L);
        payload.put("taskTitle", null);
        payload.put("studentName", null);
        payload.put("attemptNumber", null);
        payload.put("resubmitted", null);

        service.onEvent("SUBMISSION_CREATED", payload);

        verify(service).sendNotification(eq(200L), eq("收到新作业提交"),
                eq("学生 提交了《作业》（第 1 次），请及时批阅。"), eq("ASSIGNMENT"),
                eq("SUBMISSION_CREATED"), eq("MEDIUM"), eq("/teacher/courses"),
                isNull(), eq(99L), eq("SUBMISSION"), isNull());
    }

    @Test
    @DisplayName("类型化事件：直接传入学生提交事件时 null 字段同样取默认")
    void submissionCreated_typedEventNullFields() {
        doReturn(null).when(service).sendNotification(anyLong(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any());

        service.handleEvent(new NotificationEvent.SubmissionCreated(
                200L, null, null, 99L, null, null, null));

        verify(service).sendNotification(eq(200L), eq("收到新作业提交"),
                eq("学生 提交了《作业》（第 1 次），请及时批阅。"), eq("ASSIGNMENT"),
                eq("SUBMISSION_CREATED"), eq("MEDIUM"), eq("/teacher/courses"),
                isNull(), eq(99L), eq("SUBMISSION"), isNull());
    }

    @Test
    @DisplayName("类型化事件：null 事件与未知事件类型均安全忽略")
    void handleEvent_nullAndUnknown() {
        service.handleEvent(null);
        service.onEvent("UNKNOWN_EVENT", Map.of());

        verify(service, never()).sendNotification(anyLong(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("未读计数：缺用户返回 0；有计数行时与通知表实际未读对账；计数为空回退 0")
    void getUnreadCount_nullUserAndExistingState() {
        assertEquals(0L, service.getUnreadCount(null));

        NotificationUnreadState counted = new NotificationUnreadState();
        counted.setUserId(100L);
        counted.setUnreadCount(5L);
        when(unreadStateMapper.selectById(100L)).thenReturn(counted);
        lenient().doReturn(5L).when(service).count(any(Wrapper.class));
        assertEquals(5L, service.getUnreadCount(100L));

        NotificationUnreadState emptyCount = new NotificationUnreadState();
        emptyCount.setUserId(100L);
        emptyCount.setUnreadCount(null);
        when(unreadStateMapper.selectById(100L)).thenReturn(emptyCount);
        lenient().doReturn(0L).when(service).count(any(Wrapper.class));
        assertEquals(0L, service.getUnreadCount(100L));
    }

    @Test
    @DisplayName("未读计数：无计数行时按未读通知初始化，无历史通知游标记为 0")
    void getUnreadCount_initializesFromNotifications() {
        when(unreadStateMapper.selectById(100L)).thenReturn(null);
        lenient().doReturn(3L).when(service).count(any(Wrapper.class));
        lenient().doReturn(null).when(service).getOne(any(Wrapper.class), eq(false));

        assertEquals(3L, service.getUnreadCount(100L));
        verify(unreadStateMapper).initIfAbsent(100L, 3L, 0L);
    }

    @Test
    @DisplayName("偏好读取：缺失用户直接返回全开默认值，不查库")
    void getPreferences_nullUserDefaults() {
        com.aicourse.communication.model.NotificationPreferenceVO vo = service.getPreferences(null);

        assertTrue(vo.getAssignmentEnabled());
        assertTrue(vo.getCourseEnabled());
        assertTrue(vo.getAnnouncementEnabled());
        verify(preferenceMapper, never()).selectById(any());
    }

    // ===================== 离线补拉 / 幂等清理 / 偏好 =====================

    @Test
    @DisplayName("离线补拉：limit 越界被收敛，hasMore 时截断并返回末条游标")
    void getSince_clampsLimitAndTruncates() {
        List<Notification> rows = new ArrayList<>();
        for (long id = 1; id <= 201; id++) {
            rows.add(notification(id, 100L, "t", "c", "A"));
        }
        lenient().doReturn(rows).when(service).list(any(Wrapper.class));

        com.aicourse.communication.model.NotificationCursorVO result = service.getSince(100L, null, 1000);

        assertEquals(200, result.getNotifications().size());
        assertTrue(result.getHasMore());
        assertEquals(200L, result.getLatestId());
    }

    @Test
    @DisplayName("离线补拉：空结果保留原游标；limit 为空走默认、非正数收敛为 1")
    void getSince_emptyAndBoundaries() {
        lenient().doReturn(List.of()).when(service).list(any(Wrapper.class));

        com.aicourse.communication.model.NotificationCursorVO empty = service.getSince(100L, 7L, null);
        assertEquals(7L, empty.getLatestId());
        assertFalse(empty.getHasMore());
        assertTrue(empty.getNotifications().isEmpty());

        lenient().doReturn(List.of(notification(1L, 100L, "t", "c", "A")))
                .when(service).list(any(Wrapper.class));
        com.aicourse.communication.model.NotificationCursorVO one = service.getSince(100L, 0L, 0);
        assertEquals(1L, one.getLatestId());
        assertFalse(one.getHasMore());
    }

    @Test
    @DisplayName("按幂等键清理：空键直接 0；未读行回退未读计数")
    void deleteByDedupeKey_blankAndUnreadRollback() {
        assertEquals(0, service.deleteByDedupeKey(null));
        assertEquals(0, service.deleteByDedupeKey(" "));

        Notification unread = notification(1L, 100L, "t", "c", "A");
        unread.setDedupeKey("ANNOUNCEMENT:7");
        Notification noUser = notification(2L, null, "t", "c", "A");
        noUser.setDedupeKey("ANNOUNCEMENT:7");
        lenient().doReturn(List.of(unread, noUser)).when(service).list(any(Wrapper.class));
        when(notificationMapper.delete(any(Wrapper.class))).thenReturn(2);

        assertEquals(2, service.deleteByDedupeKey("ANNOUNCEMENT:7"));
        verify(unreadStateMapper).addDelta(eq(100L), eq(-1L), eq(0L));
    }

    @Test
    @DisplayName("偏好更新：缺用户报错；缺行插入默认；existing 行按变更覆盖")
    void updatePreferences_insertAndUpdate() {
        assertThrows(BusinessException.class, () -> service.updatePreferences(null, null));

        when(preferenceMapper.selectById(100L)).thenReturn(null);
        com.aicourse.communication.model.NotificationPreferenceVO inserted = service.updatePreferences(100L, null);
        assertTrue(inserted.getAssignmentEnabled());
        assertTrue(inserted.getCourseEnabled());
        assertTrue(inserted.getAnnouncementEnabled());
        verify(preferenceMapper).insert(any(com.aicourse.communication.model.NotificationPreference.class));

        com.aicourse.communication.model.NotificationPreference existing = new com.aicourse.communication.model.NotificationPreference();
        existing.setUserId(100L);
        existing.setAssignmentEnabled(true);
        existing.setCourseEnabled(true);
        existing.setAnnouncementEnabled(true);
        when(preferenceMapper.selectById(100L)).thenReturn(existing);
        com.aicourse.communication.model.NotificationPreferenceVO changes = new com.aicourse.communication.model.NotificationPreferenceVO();
        changes.setAssignmentEnabled(false);
        changes.setCourseEnabled(null);
        changes.setAnnouncementEnabled(false);

        com.aicourse.communication.model.NotificationPreferenceVO updated = service.updatePreferences(100L, changes);
        assertFalse(updated.getAssignmentEnabled());
        assertTrue(updated.getCourseEnabled());
        assertFalse(updated.getAnnouncementEnabled());
        verify(preferenceMapper).updateById(existing);
    }
}
