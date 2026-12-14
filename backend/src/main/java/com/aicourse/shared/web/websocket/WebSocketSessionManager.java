package com.aicourse.shared.web.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * WebSocket 会话注册中心。
 *
 * <p>维护 {@code userId -> 在线连接} 映射，并提供：连接数上限、心跳探测、僵尸连接清理、
 * 推送失败退避重试。所有推送仍为尽力而为：实时通道失败不会影响业务主流程，离线消息可通过
 * {@code /notifications/since} 游标补齐。</p>
 */
@Service
public class WebSocketSessionManager {

    private static final Logger log = LoggerFactory.getLogger(WebSocketSessionManager.class);
    private static final CloseStatus OVER_CAPACITY = new CloseStatus(1013, "连接数超限");

    private final Map<Long, Set<WebSocketSession>> userSessions = new ConcurrentHashMap<>();
    private final Map<String, SessionMeta> sessionMeta = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<PendingPush> pendingPushes = new ConcurrentLinkedQueue<>();
    private final AtomicLong pushed = new AtomicLong();
    private final AtomicLong dropped = new AtomicLong();
    private final ObjectMapper objectMapper;
    private final int maxSessions;
    private final int maxSessionsPerUser;
    private final Duration heartbeatInterval;
    private final Duration staleTimeout;
    private final int maxPushAttempts;

    /** 单测/非 Spring 场景的兼容构造器：使用保守默认值。 */
    public WebSocketSessionManager(ObjectMapper objectMapper) {
        this(objectMapper, 5000, 5, 30L, 90L, 3);
    }

    @Autowired
    public WebSocketSessionManager(
            ObjectMapper objectMapper,
            @Value("${websocket.max-sessions:5000}") int maxSessions,
            @Value("${websocket.max-sessions-per-user:5}") int maxSessionsPerUser,
            @Value("${websocket.heartbeat-interval-seconds:30}") long heartbeatSeconds,
            @Value("${websocket.stale-timeout-seconds:90}") long staleSeconds,
            @Value("${websocket.max-push-attempts:3}") int maxPushAttempts) {
        this.objectMapper = objectMapper;
        this.maxSessions = Math.max(1, maxSessions);
        this.maxSessionsPerUser = Math.max(1, maxSessionsPerUser);
        this.heartbeatInterval = Duration.ofSeconds(Math.max(5, heartbeatSeconds));
        this.staleTimeout = Duration.ofSeconds(Math.max(15, staleSeconds));
        this.maxPushAttempts = Math.max(1, maxPushAttempts);
    }

    /** 连接建立时登记；超过全局/单用户上限的连接被主动关闭（1013）。 */
    public void register(Long userId, WebSocketSession session) {
        if (userId == null || session == null) {
            return;
        }
        Set<WebSocketSession> sessions = userSessions.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet());
        int total = onlineSessionCount();
        if (total >= maxSessions || sessions.size() >= maxSessionsPerUser) {
            log.warn("[ws-session] 连接数超限拒绝：userId={}, sessionId={}, user={}, total={}, maxPerUser={}",
                    userId, session.getId(), sessions.size(), total, maxSessionsPerUser);
            closeQuietly(session, OVER_CAPACITY);
            if (sessions.isEmpty()) {
                userSessions.remove(userId);
            }
            return;
        }
        sessions.add(session);
        sessionMeta.put(session.getId(), new SessionMeta(userId, session, Instant.now()));
        log.info("[ws-session] 用户上线：userId={}, sessionId={}, 该用户在线连接数={}",
                userId, session.getId(), sessions.size());
    }

    /** 连接关闭时注销 */
    public void unregister(Long userId, WebSocketSession session) {
        if (userId == null || session == null) {
            return;
        }
        Set<WebSocketSession> sessions = userSessions.get(userId);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                userSessions.remove(userId);
            }
        }
        sessionMeta.remove(session.getId());
        log.info("[ws-session] 用户下线：userId={}, sessionId={}", userId, session.getId());
    }

    /** 任意入站消息（含 ping）都刷新活跃时间，避免被僵尸清理误杀。 */
    public void touch(WebSocketSession session) {
        if (session == null) {
            return;
        }
        SessionMeta meta = sessionMeta.get(session.getId());
        if (meta != null) {
            meta.lastActivity = Instant.now();
        }
    }

    /** 向指定用户的所有在线连接推送消息对象（自动序列化为 JSON）。 */
    public void sendToUser(Long userId, Object payload) {
        Set<WebSocketSession> sessions = userSessions.get(userId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        String text = serialize(payload);
        if (text == null) {
            return;
        }
        boolean failed = false;
        for (WebSocketSession session : sessions) {
            if (!sendSafe(session, text)) {
                failed = true;
            }
        }
        if (failed) {
            pendingPushes.offer(new PendingPush(userId, text, 0, Instant.now()));
        }
    }

    /** 全量广播（如系统公告） */
    public void broadcast(Object payload) {
        String text = serialize(payload);
        if (text == null) {
            return;
        }
        for (Set<WebSocketSession> sessions : userSessions.values()) {
            for (WebSocketSession session : sessions) {
                sendSafe(session, text);
            }
        }
    }

    /** 用户当前是否在线（存在任一打开的连接） */
    public boolean isOnline(Long userId) {
        Set<WebSocketSession> sessions = userSessions.get(userId);
        return sessions != null && !sessions.isEmpty();
    }

    /** 当前在线用户数 */
    public int onlineUserCount() {
        return userSessions.size();
    }

    /** 当前在线连接数（运维指标/上限判定）。 */
    public int onlineSessionCount() {
        return sessionMeta.size();
    }

    /** 心跳：定期发送应用层 ping，前端回 pong/任意业务消息即刷新活跃时间。 */
    @Scheduled(fixedDelayString = "${websocket.heartbeat-interval-seconds:30}000")
    public void heartbeat() {
        Map<String, Object> ping = Map.of("type", "ping", "timestamp", System.currentTimeMillis());
        String text = serialize(ping);
        if (text == null) {
            return;
        }
        for (Set<WebSocketSession> sessions : userSessions.values()) {
            for (WebSocketSession session : sessions) {
                sendSafe(session, text);
            }
        }
    }

    /** 清理超过 stale-timeout 无任何入站活动的连接，防止半开连接长期占用名额。 */
    @Scheduled(fixedDelayString = "${websocket.cleanup-interval-seconds:60}000")
    public void cleanupStaleSessions() {
        Instant cutoff = Instant.now().minus(staleTimeout);
        List<WebSocketSession> stale = new ArrayList<>();
        for (SessionMeta meta : sessionMeta.values()) {
            if (meta.lastActivity.isBefore(cutoff)) {
                stale.add(meta.session);
            }
        }
        for (WebSocketSession session : stale) {
            SessionMeta meta = sessionMeta.get(session.getId());
            log.warn("[ws-session] 清理僵尸连接：userId={}, sessionId={}, idleSeconds={}",
                    meta == null ? null : meta.userId, session.getId(),
                    meta == null ? -1 : Duration.between(meta.lastActivity, Instant.now()).toSeconds());
            closeQuietly(session, CloseStatus.SESSION_NOT_RELIABLE);
            if (meta != null) {
                unregister(meta.userId, session);
            }
        }
    }

    /** 推送失败退避重试：1s/5s/15s，最多 maxPushAttempts 次；仍失败则丢弃并留日志，靠离线游标补齐。 */
    @Scheduled(fixedDelayString = "${websocket.push-retry-interval-ms:5000}")
    public void retryPendingPushes() {
        int size = pendingPushes.size();
        for (int i = 0; i < size; i++) {
            PendingPush push = pendingPushes.poll();
            if (push == null) {
                break;
            }
            if (push.nextAttemptAt.isAfter(Instant.now())) {
                pendingPushes.offer(push);
                continue;
            }
            Set<WebSocketSession> sessions = userSessions.get(push.userId);
            if (sessions == null || sessions.isEmpty()) {
                if (push.attempts >= maxPushAttempts) {
                    dropped.incrementAndGet();
                    log.warn("[ws-session] 推送重试放弃 userId={} attempts={}（用户离线，可走游标补齐）",
                            push.userId, push.attempts);
                } else {
                    pendingPushes.offer(push.nextAttempt(Instant.now().plusSeconds(5)));
                }
                continue;
            }
            boolean failed = false;
            for (WebSocketSession session : sessions) {
                if (!sendSafe(session, push.text)) {
                    failed = true;
                }
            }
            if (failed) {
                if (push.attempts + 1 >= maxPushAttempts) {
                    dropped.incrementAndGet();
                    log.warn("[ws-session] 推送重试放弃 userId={} attempts={}", push.userId, push.attempts + 1);
                } else {
                    int next = push.attempts + 1;
                    long delay = new long[]{1, 5, 15}[Math.min(next - 1, 2)];
                    pendingPushes.offer(push.nextAttempt(Instant.now().plusSeconds(delay)));
                }
            } else {
                pushed.incrementAndGet();
            }
        }
    }

    public long pushedCount() {
        return pushed.get();
    }

    public long droppedPushCount() {
        return dropped.get();
    }

    private boolean sendSafe(WebSocketSession session, String text) {
        if (session.isOpen()) {
            try {
                session.sendMessage(new TextMessage(text));
                return true;
            } catch (IOException | IllegalStateException e) {
                // 连接可能已断开，交由 close 事件统一清理；调用方负责退避重试。
                log.warn("[ws-session] 向 session={} 推送消息失败（连接可能已断开）: {}",
                        session.getId(), e.getMessage());
            }
        }
        return false;
    }

    private String serialize(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (IOException e) {
            // 序列化失败会让这条推送整条丢失（调用方拿 null 直接跳过），必须留痕。
            log.warn("[ws-session] 消息序列化失败，本次推送已丢弃: {}", e.getMessage());
            return null;
        }
    }

    private void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (Exception e) {
            log.debug("[ws-session] 关闭连接失败 session={}: {}", session.getId(), e.getMessage());
        }
    }

    private static final class SessionMeta {
        private final Long userId;
        private final WebSocketSession session;
        private volatile Instant lastActivity;

        private SessionMeta(Long userId, WebSocketSession session, Instant lastActivity) {
            this.userId = userId;
            this.session = session;
            this.lastActivity = lastActivity;
        }
    }

    private record PendingPush(Long userId, String text, int attempts, Instant nextAttemptAt) {
        private PendingPush nextAttempt(Instant when) {
            return new PendingPush(userId, text, attempts + 1, when);
        }
    }
}
