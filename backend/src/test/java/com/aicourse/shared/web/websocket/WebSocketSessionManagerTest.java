package com.aicourse.shared.web.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * WebSocketSessionManager 单元测试。
 * 覆盖：register / unregister 的空值与前/后状态分支、sendToUser / broadcast 的
 * 序列化成功与失败（serialize 返回 null）分支、sendSafe 的关闭/IO 异常分支、
 * isOnline / onlineUserCount。
 */
@ExtendWith(MockitoExtension.class)
class WebSocketSessionManagerTest {

    private WebSocketSessionManager manager;
    private WebSocketSessionManager managerWithFailingMapper;

    @Mock
    private WebSocketSession session;
    @Mock
    private WebSocketSession session2;
    @Mock
    private com.fasterxml.jackson.databind.ObjectMapper failingMapper;

    @BeforeEach
    void setUp() throws IOException {
        manager = new WebSocketSessionManager(new ObjectMapper());
        managerWithFailingMapper = new WebSocketSessionManager(failingMapper);

        lenient().when(session.getId()).thenReturn("s1");
        lenient().when(session2.getId()).thenReturn("s2");
        lenient().when(session.isOpen()).thenReturn(true);
        lenient().when(session2.isOpen()).thenReturn(true);
        // 用 thenAnswer 抛出，绕过 Mockito 对 checked exception 与方法声明兼容性的校验；
        // 抛出的 JsonMappingException 仍被 serialize() 的 catch(IOException) 捕获 -> 返回 null。
        lenient().when(failingMapper.writeValueAsString(any()))
                .thenAnswer(invocation -> {
                    throw new com.fasterxml.jackson.databind.JsonMappingException("serialize fail");
                });
    }

    @Test
    void register_nullArgsReturnsEarly() {
        manager.register(null, session);
        manager.register(1L, null);
        assertEquals(0, manager.onlineUserCount());
    }

    @Test
    void register_and_isOnline() {
        manager.register(1L, session);
        assertTrue(manager.isOnline(1L));
        assertEquals(1, manager.onlineUserCount());
        assertFalse(manager.isOnline(99L));
    }

    @Test
    void unregister_nullUserIdReturnsEarly() {
        manager.unregister(null, session);
        assertEquals(0, manager.onlineUserCount());
    }

    @Test
    void unregister_removesUserWhenLastSessionGone() {
        manager.register(1L, session);
        manager.register(1L, session2);
        // onlineUserCount 统计不同 userId 数，两个连接同属 userId=1，故为 1
        assertEquals(1, manager.onlineUserCount());
        manager.unregister(1L, session);
        assertTrue(manager.isOnline(1L));
        manager.unregister(1L, session2);
        assertFalse(manager.isOnline(1L));
        assertEquals(0, manager.onlineUserCount());
    }

    @Test
    void unregister_userNotPresentDoesNothing() {
        manager.unregister(55L, session);
        assertFalse(manager.isOnline(55L));
    }

    @Test
    void sendToUser_serializesAndSends() throws IOException {
        manager.register(1L, session);
        manager.sendToUser(1L, Map.of("k", "v"));

        verify(session).sendMessage(any(TextMessage.class));
    }

    @Test
    void sendToUser_noSessionsReturnsEarly() throws IOException {
        manager.sendToUser(1L, "payload");
        verify(session, never()).sendMessage(any());
    }

    @Test
    void sendToUser_serializeFailureReturnsEarly() throws IOException {
        managerWithFailingMapper.register(1L, session);
        managerWithFailingMapper.sendToUser(1L, "payload");
        verify(session, never()).sendMessage(any());
    }

    @Test
    void broadcast_sendsToAll() throws IOException {
        manager.register(1L, session);
        manager.register(2L, session2);
        manager.broadcast(Map.of("msg", "hello"));

        verify(session).sendMessage(any(TextMessage.class));
        verify(session2).sendMessage(any(TextMessage.class));
    }

    @Test
    void broadcast_noSessionsReturnsEarly() throws IOException {
        manager.broadcast("payload");
        verify(session, never()).sendMessage(any());
    }

    @Test
    void broadcast_serializeFailureReturnsEarly() throws IOException {
        managerWithFailingMapper.register(1L, session);
        managerWithFailingMapper.broadcast("payload");
        verify(session, never()).sendMessage(any());
    }

    @Test
    void sendSafe_skipsWhenSessionClosed() throws IOException {
        when(session.isOpen()).thenReturn(false);
        manager.register(1L, session);
        manager.sendToUser(1L, "x");
        verify(session, never()).sendMessage(any());
    }

    @Test
    void heartbeat_capacity_touch_and_closeFailure() throws Exception {
        // 序列化失败：心跳直接返回，不触碰任何连接
        managerWithFailingMapper.register(1L, session);
        managerWithFailingMapper.heartbeat();
        verify(session, never()).sendMessage(any());

        manager.register(1L, session);
        manager.heartbeat();
        verify(session).sendMessage(any(TextMessage.class));

        manager.touch(null);
        manager.touch(session);

        // 全局上限 1：第二个连接被 1013 关闭；close 抛异常也只吞掉
        doThrow(new IOException("close fail")).when(session2).close(any());
        WebSocketSessionManager capped = new WebSocketSessionManager(
                new ObjectMapper(), 1, 1, 30, 90, 3);
        capped.register(1L, session);
        capped.register(2L, session2);
        verify(session2).close(any(org.springframework.web.socket.CloseStatus.class));
        assertEquals(1, capped.onlineUserCount());
    }

    @Test
    void cleanupStaleSessions_closesAndUnregistersIdleSession() throws Exception {
        manager.register(1L, session);
        @SuppressWarnings("unchecked")
        Map<String, Object> metas = (Map<String, Object>) org.springframework.test.util.ReflectionTestUtils
                .getField(manager, "sessionMeta");
        org.springframework.test.util.ReflectionTestUtils.setField(
                metas.get("s1"), "lastActivity", Instant.now().minusSeconds(120));

        manager.cleanupStaleSessions();

        verify(session).close(any(org.springframework.web.socket.CloseStatus.class));
        assertFalse(manager.isOnline(1L));
        assertEquals(0, manager.onlineSessionCount());
    }

    @Test
    void retryPendingPushes_coversFutureOfflineDropOnlineSuccessAndOnlineFailure() throws Exception {
        @SuppressWarnings("unchecked")
        Queue<Object> queue = (Queue<Object>) org.springframework.test.util.ReflectionTestUtils
                .getField(manager, "pendingPushes");

        queue.clear();
        queue.offer(pending(1L, "future", 0, Instant.now().plusSeconds(30)));
        manager.retryPendingPushes();
        assertEquals(1, queue.size());

        queue.clear();
        queue.offer(pending(99L, "offline", 0, Instant.now().minusSeconds(1)));
        manager.retryPendingPushes();
        assertEquals(1, queue.size());

        queue.clear();
        queue.offer(pending(98L, "offline-drop", 3, Instant.now().minusSeconds(1)));
        manager.retryPendingPushes();
        assertEquals(1, manager.droppedPushCount());

        queue.clear();
        manager.register(1L, session);
        queue.offer(pending(1L, "ok", 0, Instant.now().minusSeconds(1)));
        manager.retryPendingPushes();
        assertEquals(1, manager.pushedCount());
        assertEquals(0, queue.size());

        queue.clear();
        manager.register(2L, session2);
        doThrow(new IOException("send fail")).when(session2).sendMessage(any());
        queue.offer(pending(2L, "still-fail", 2, Instant.now().minusSeconds(1)));
        manager.retryPendingPushes();
        assertEquals(2, manager.droppedPushCount());
    }

    @Test
    void sendToUser_failureQueuesRetryAndBroadcastClosedSessionSkips() throws IOException {
        @SuppressWarnings("unchecked")
        Queue<Object> queue = (Queue<Object>) org.springframework.test.util.ReflectionTestUtils
                .getField(manager, "pendingPushes");
        queue.clear();
        doThrow(new IOException("send fail")).when(session).sendMessage(any());
        manager.register(1L, session);
        manager.sendToUser(1L, "x");
        assertEquals(1, queue.size());

        when(session2.isOpen()).thenReturn(false);
        manager.register(2L, session2);
        manager.broadcast("y");
        verify(session2, never()).sendMessage(any());
    }

    @Test
    void perUserCapacity_and_illegalState_and_missingTouch() throws IOException {
        WebSocketSessionManager perUser = new WebSocketSessionManager(
                new ObjectMapper(), 10, 1, 30, 90, 3);
        perUser.register(1L, session);
        perUser.register(1L, session2);
        verify(session2).close(any(org.springframework.web.socket.CloseStatus.class));
        assertTrue(perUser.isOnline(1L));

        // 未登记 session 的 touch 走 meta==null 分支
        manager.touch(session2);

        @SuppressWarnings("unchecked")
        Queue<Object> queue = (Queue<Object>) org.springframework.test.util.ReflectionTestUtils
                .getField(manager, "pendingPushes");
        queue.clear();
        doThrow(new IllegalStateException("closed")).when(session).sendMessage(any());
        manager.register(1L, session);
        manager.sendToUser(1L, "x");
        assertEquals(1, queue.size());
    }

    @Test
    void retryPendingPushes_nullPollBreaksAndFailureRequeues() throws Exception {
        @SuppressWarnings("unchecked")
        Queue<Object> real = (Queue<Object>) org.springframework.test.util.ReflectionTestUtils
                .getField(manager, "pendingPushes");
        @SuppressWarnings("unchecked")
        Queue<Object> emptyPoll = new java.util.concurrent.ConcurrentLinkedQueue<>() {
            @Override
            public int size() {
                return 1;
            }

            @Override
            public Object poll() {
                return null;
            }
        };
        org.springframework.test.util.ReflectionTestUtils.setField(manager, "pendingPushes", emptyPoll);
        manager.retryPendingPushes();

        // 恢复真实队列后再验证失败重试的 requeue 分支
        org.springframework.test.util.ReflectionTestUtils.setField(manager, "pendingPushes", real);
        real.clear();
        doThrow(new IOException("send fail")).when(session).sendMessage(any());
        manager.register(1L, session);
        real.offer(pending(1L, "retry", 0, Instant.now().minusSeconds(1)));
        manager.retryPendingPushes();
        assertEquals(1, real.size());
    }

    private Object pending(Long userId, String text, int attempts, Instant nextAttemptAt) throws Exception {
        Class<?> type = Class.forName("com.aicourse.shared.web.websocket.WebSocketSessionManager$PendingPush");
        java.lang.reflect.Constructor<?> ctor = type.getDeclaredConstructor(
                Long.class, String.class, int.class, Instant.class);
        ctor.setAccessible(true);
        return ctor.newInstance(userId, text, attempts, nextAttemptAt);
    }
}
