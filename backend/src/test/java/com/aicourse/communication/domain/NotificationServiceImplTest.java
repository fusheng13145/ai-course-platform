package com.aicourse.communication.domain;

import com.aicourse.communication.model.NotificationUnreadState;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.communication.model.Notification;
import com.aicourse.communication.model.NotificationPreference;
import com.aicourse.communication.model.NotificationPreferenceVO;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.communication.infrastructure.NotificationMapper;
import com.aicourse.communication.infrastructure.NotificationPreferenceMapper;
import com.aicourse.communication.infrastructure.NotificationUnreadStateMapper;
import com.aicourse.communication.domain.NotificationEventOutboxPublisher;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.shared.web.websocket.WebSocketSessionManager;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 通知服务单元测试。
 *
 * <p>使用 @Spy 替代 @InjectMocks，以便对 saveBatch / lambdaUpdate 等
 * 需要真实 MyBatis 基础设施的方法进行 stub，绕过 Mockito 对 Mapper 代理的限制。
 */
@ExtendWith(MockitoExtension.class)
class NotificationServiceImplTest {

    @Mock private NotificationMapper notificationMapper;
    @Mock private NotificationPreferenceMapper preferenceMapper;
    @Mock private NotificationUnreadStateMapper unreadStateMapper;
    @Mock private NotificationEventOutboxPublisher eventPublisher;
    @Mock private CourseEnrollmentService courseEnrollmentService;
    @Mock private WebSocketSessionManager webSocketSessionManager;
    private NotificationServiceImpl notificationService;

    @BeforeEach
    void setUp() {
        // NotificationServiceImpl 无无参构造器，@Spy 无法直接初始化，
        // 改为在 setUp 中用 mocked 依赖手动创建 spy。
        notificationService = spy(new NotificationServiceImpl(courseEnrollmentService, webSocketSessionManager,
                preferenceMapper, unreadStateMapper, eventPublisher));

        // 通过反射将 mock mapper 注入到 ServiceImpl 的 baseMapper 字段，
        // 使 selectById / selectList / selectPage 等简单委托方法可用。
        org.springframework.test.util.ReflectionTestUtils.setField(notificationService, "baseMapper", notificationMapper);

        // 手动注入构造器依赖（Spy 不自动处理 InjectMocks）
        org.springframework.test.util.ReflectionTestUtils.setField(notificationService, "courseEnrollmentService", courseEnrollmentService);
        org.springframework.test.util.ReflectionTestUtils.setField(notificationService, "webSocketSessionManager", webSocketSessionManager);

        // WebSocket push 默认无操作
        lenient().doNothing().when(webSocketSessionManager).sendToUser(anyLong(), anyMap());

        // saveBatch 需要真实 MyBatis 代理；Spy 拦截返回默认值（不影响测试断言）
        lenient().doReturn(true).when(notificationService).saveBatch(any());
    }

    @Test
    @DisplayName("发送单条通知 - 调用 sendToUser")
    void testSendNotification() {
        clearInvocations(webSocketSessionManager);
        notificationService.sendNotification(100L, "标题", "内容", "A", "T", "LOW", "/u", null, 1L, "T");
        verify(webSocketSessionManager).sendToUser(eq(100L), anyMap());
    }

    @Test
    @DisplayName("批量发送 - 空列表安全")
    void testBatchSend_empty() {
        notificationService.batchSendNotifications(List.of(), "t", "c", "C", "T", "L", "/u", null);
        // 空列表应直接返回：不触发批量落库，也不做任何 WebSocket 推送
        verify(notificationService, never()).saveBatch(any());
        verify(webSocketSessionManager, never()).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("批量发送多用户 - 逐个 WebSocket 推送")
    void testBatchSend_multiUser() {
        notificationService.batchSendNotifications(List.of(1L, 2L), "t", "c", "C", "T", "L", "/u", null);
        verify(webSocketSessionManager, times(2)).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("标记已读 - 无权限抛异常")
    void testMarkAsRead_notOwner() {
        Notification n = new Notification(); n.setId(1L); n.setUserId(100L);
        when(notificationMapper.selectById(1L)).thenReturn(n);
        assertThrows(BusinessException.class, () -> notificationService.markAsRead(1L, 999L));
    }

    @Test
    @DisplayName("标记已读 - 通知不存在抛异常")
    void testMarkAsRead_notFound() {
        when(notificationMapper.selectById(99L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> notificationService.markAsRead(99L, 100L));
    }

    @Test
    @DisplayName("全标已读 - 构建更新链并执行 update")
    void testMarkAllAsRead() {
        // lambdaUpdate 链需要 MyBatis-Plus 实体缓存，无法在纯 Mockito 环境真实执行；
        // 用 mock 的 LambdaUpdateChainWrapper 验证条件与更新动作被正确组装并执行。
        @SuppressWarnings("unchecked")
        LambdaUpdateChainWrapper<Notification> chain = mock(LambdaUpdateChainWrapper.class);
        doReturn(chain).when(notificationService).lambdaUpdate();
        when(chain.eq(any(), any())).thenReturn(chain);
        when(chain.set(any(), any())).thenReturn(chain);
        when(chain.update()).thenReturn(true);

        notificationService.markAllAsRead(100L);

        verify(chain).eq(any(), eq(100L));
        verify(chain).eq(any(), eq(false));
        verify(chain).set(any(), eq(true));
        verify(chain).update();
    }

    @Test
    @DisplayName("发送单条通知 - 未读计数 +1")
    void testSendNotification_incrementsUnread() {
        notificationService.sendNotification(100L, "标题", "内容", "A", "T", "LOW", "/u", null, 1L, "T");
        verify(unreadStateMapper).addDelta(eq(100L), eq(1L), anyLong());
    }

    @Test
    @DisplayName("标记已读 - 未读通知计数 -1，重复标记不再扣减")
    void testMarkAsRead_decrementsUnreadOnlyOnce() {
        Notification unread = new Notification();
        unread.setId(1L);
        unread.setUserId(100L);
        unread.setIsRead(false);
        when(notificationMapper.selectById(1L)).thenReturn(unread);
        doReturn(true).when(notificationService).updateById(any(Notification.class));

        notificationService.markAsRead(1L, 100L);
        verify(unreadStateMapper).addDelta(100L, -1L, 0L);

        clearInvocations(unreadStateMapper);
        Notification read = new Notification();
        read.setId(1L);
        read.setUserId(100L);
        read.setIsRead(true);
        when(notificationMapper.selectById(1L)).thenReturn(read);
        notificationService.markAsRead(1L, 100L);
        verify(unreadStateMapper, never()).addDelta(anyLong(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("全部已读 - 清零计数并推进游标")
    void testMarkAllAsRead_resetsUnread() {
        @SuppressWarnings("unchecked")
        LambdaUpdateChainWrapper<Notification> chain = mock(LambdaUpdateChainWrapper.class);
        doReturn(chain).when(notificationService).lambdaUpdate();
        when(chain.eq(any(), any())).thenReturn(chain);
        when(chain.set(any(), any())).thenReturn(chain);
        when(chain.update()).thenReturn(true);
        when(unreadStateMapper.selectById(100L)).thenReturn(new com.aicourse.communication.model.NotificationUnreadState());

        notificationService.markAllAsRead(100L);

        verify(unreadStateMapper).resetUnread(100L);
    }

    @Test
    @DisplayName("未读数 - 与状态行一致时直接返回对账结果，不触发修复")
    void testGetUnreadCount_consistentStateNoRepair() {
        com.aicourse.communication.model.NotificationUnreadState state = new com.aicourse.communication.model.NotificationUnreadState();
        state.setUserId(100L);
        state.setUnreadCount(7L);
        when(unreadStateMapper.selectById(100L)).thenReturn(state);
        when(notificationMapper.selectCount(any(Wrapper.class))).thenReturn(7L);

        assertEquals(7L, notificationService.getUnreadCount(100L));
        verify(unreadStateMapper, never()).repairUnread(anyLong(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("未读数 - 状态行漂移时按通知表真实值返回并自愈修复")
    void testGetUnreadCount_repairsDriftedState() {
        com.aicourse.communication.model.NotificationUnreadState state = new com.aicourse.communication.model.NotificationUnreadState();
        state.setUserId(100L);
        state.setUnreadCount(4L);
        when(unreadStateMapper.selectById(100L)).thenReturn(state);
        when(notificationMapper.selectCount(any(Wrapper.class))).thenReturn(9L);

        assertEquals(9L, notificationService.getUnreadCount(100L));
        verify(unreadStateMapper).repairUnread(100L, 4L, 9L);
    }

    @Test
    @DisplayName("获取未读数 - 无状态行时按通知表 count 初始化")
    void testGetUnreadCount() {
        when(notificationMapper.selectCount(any(Wrapper.class))).thenReturn(5L);
        assertEquals(5L, notificationService.getUnreadCount(100L));
        verify(unreadStateMapper).initIfAbsent(eq(100L), eq(5L), anyLong());
    }

    @Test
    @DisplayName("分页通知 - 原文下发（不再服务端转义）")
    void testGetUserNotifications() {
        Notification n1 = new Notification();
        n1.setUserId(100L); n1.setIsRead(false);
        n1.setTitle("<script>alert</script>");
        n1.setContent("<b>bold</b>");
        Page<Notification> p = new Page<>(1, 20);
        p.setRecords(List.of(n1));
        p.setTotal(1);
        when(notificationMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(p);
        Page<Notification> r = notificationService.getUserNotifications(100L, null, null, 1, 20);
        assertEquals("<script>alert</script>", r.getRecords().get(0).getTitle());
    }

    @Test
    @DisplayName("课程维度通知 - 委托 mapper，标题/正文原文返回")
    void testGetCourseNotifications() {
        Notification n = new Notification();
        n.setUserId(100L);
        n.setTitle("<script>alert</script>");
        n.setContent("<b>bold</b>");
        Page<Notification> p = new Page<>(1, 20);
        p.setRecords(List.of(n));
        p.setTotal(1);
        when(notificationMapper.selectCourseNotifications(any(Page.class), eq(100L), eq(4178L)))
                .thenReturn(p);

        Page<Notification> r = notificationService.getCourseNotifications(100L, 4178L, 1, 20);

        assertEquals("<script>alert</script>", r.getRecords().get(0).getTitle());
        assertEquals("<b>bold</b>", r.getRecords().get(0).getContent());
        verify(notificationMapper).selectCourseNotifications(any(Page.class), eq(100L), eq(4178L));
    }

    @Test
    @DisplayName("删除通知 - 非归属者抛异常")
    void testDeleteNotification_notOwner() {
        Notification n = new Notification(); n.setId(1L); n.setUserId(100L);
        when(notificationMapper.selectById(1L)).thenReturn(n);
        assertThrows(BusinessException.class, () -> notificationService.deleteNotification(1L, 999L));
    }

    @Test
    @DisplayName("事件驱动 - 任务创建查找选课学生")
    void testOnEvent_taskCreated() {
        CourseEnrollment e = new CourseEnrollment(); e.setStudentId(101L);
        when(courseEnrollmentService.list(any(Wrapper.class))).thenReturn(List.of(e));
        notificationService.onEvent("TASK_CREATED", Map.of("courseId", 10L, "taskTitle", "作业1", "taskId", 1L));
        verify(courseEnrollmentService).list(any(Wrapper.class));
        verify(unreadStateMapper).addDelta(eq(101L), eq(1L), anyLong());
        verify(webSocketSessionManager).sendToUser(eq(101L), anyMap());
    }

    @Test
    @DisplayName("事件驱动 - 考试发布查找选课学生")
    void testOnEvent_examPublished() {
        CourseEnrollment e = new CourseEnrollment(); e.setStudentId(101L);
        when(courseEnrollmentService.list(any(Wrapper.class))).thenReturn(List.of(e));
        notificationService.onEvent("EXAM_PUBLISHED", Map.of("courseId", 10L, "examTitle", "期中", "examId", 5L));
        verify(courseEnrollmentService).list(any(Wrapper.class));
        verify(unreadStateMapper).addDelta(eq(101L), eq(1L), anyLong());
        verify(webSocketSessionManager).sendToUser(eq(101L), anyMap());
    }

    @Test
    @DisplayName("事件驱动 - 作业批阅完成触发 WebSocket")
    void testOnEvent_submissionGraded() {
        clearInvocations(webSocketSessionManager);
        notificationService.onEvent("SUBMISSION_GRADED",
                Map.of("studentId", 100L, "taskTitle", "作业", "submissionId", 99L));
        verify(webSocketSessionManager).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("事件驱动 - 作业退回通知学生（带回退原因与作业跳转）")
    void testOnEvent_submissionReturned() {
        clearInvocations(webSocketSessionManager);
        notificationService.onEvent("SUBMISSION_RETURNED",
                Map.of("studentId", 100L, "taskId", 7L, "taskTitle", "实验一",
                        "submissionId", 99L, "reason", "缺少结论"));
        verify(webSocketSessionManager).sendToUser(anyLong(), anyMap());
        verify(notificationService).save(org.mockito.ArgumentMatchers.argThat(n ->
                "作业被退回".equals(n.getTitle())
                        && n.getContent() != null && n.getContent().contains("缺少结论")
                        && "/assignment/7".equals(n.getActionUrl())));
    }

    @Test
    @DisplayName("事件驱动 - 讨论回复通知")
    void testOnEvent_discussionReplied() {
        clearInvocations(webSocketSessionManager);
        notificationService.onEvent("DISCUSSION_REPLIED",
                Map.of("recipientId", 100L, "topicId", 1L, "topicTitle", "话题", "postId", 99L));
        verify(webSocketSessionManager).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("事件驱动 - 未知事件不查选课表")
    void testOnEvent_unknown() {
        notificationService.onEvent("UNKNOWN", Map.of());
        verify(courseEnrollmentService, never()).list(any(Wrapper.class));
    }

    @Test
    @DisplayName("免打扰 - 单条课程通知被跳过，不落库不推送")
    void testSingleNotification_mutedCategorySkipped() {
        NotificationPreference preference = new NotificationPreference();
        preference.setUserId(100L);
        preference.setCourseEnabled(false);
        when(preferenceMapper.selectById(100L)).thenReturn(preference);
        clearInvocations(webSocketSessionManager);

        Notification result = notificationService.sendNotification(100L, "课程更新", "内容", "COURSE",
                "COURSE_UPDATED", "LOW", "/courses/1", null, 1L, "COURSE");

        assertNull(result);
        verify(notificationService, never()).save(any());
        verify(webSocketSessionManager, never()).sendToUser(anyLong(), anyMap());
    }

    @Test
    @DisplayName("免打扰 - 批量只推送给未关闭该分类的接收人")
    void testBatchNotification_mutedCategoryFiltered() {
        NotificationPreference preference = new NotificationPreference();
        preference.setUserId(1L);
        preference.setCourseEnabled(false);
        when(preferenceMapper.selectBatchIds(anyList())).thenReturn(List.of(preference));
        clearInvocations(webSocketSessionManager);

        notificationService.batchSendNotifications(List.of(1L, 2L), "课程更新", "内容", "COURSE",
                "COURSE_UPDATED", "LOW", "/courses/1", null);

        verify(webSocketSessionManager, times(1)).sendToUser(eq(2L), anyMap());
        verify(webSocketSessionManager, never()).sendToUser(eq(1L), anyMap());
    }

    @Test
    @DisplayName("免打扰 - 无记录时默认全部开启")
    void testPreferences_defaultsAllEnabled() {
        NotificationPreferenceVO defaults = notificationService.getPreferences(100L);
        assertTrue(defaults.getAssignmentEnabled());
        assertTrue(defaults.getCourseEnabled());
        assertTrue(defaults.getAnnouncementEnabled());
    }

    @Test
    @DisplayName("免打扰 - 更新偏好写入关闭项")
    void testPreferences_updatePersists() {
        NotificationPreferenceVO changes = new NotificationPreferenceVO();
        changes.setAnnouncementEnabled(false);
        when(preferenceMapper.selectById(100L)).thenReturn(null);

        NotificationPreferenceVO result = notificationService.updatePreferences(100L, changes);

        assertFalse(result.getAnnouncementEnabled());
        assertTrue(result.getCourseEnabled());
        verify(preferenceMapper).insert(any(NotificationPreference.class));
    }
}
