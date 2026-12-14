package com.aicourse.identity.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.identity.model.UserSession;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.identity.infrastructure.UserSessionMapper;
import com.aicourse.identity.domain.UserSessionService;
import com.aicourse.shared.security.JwtUtils;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 用户会话服务实现类
 * 实现会话管理、在线状态、异常检测等核心业务逻辑
 */
@Service
public class UserSessionServiceImpl extends ServiceImpl<UserSessionMapper, UserSession> implements UserSessionService {

    private static final Logger log = LoggerFactory.getLogger(UserSessionServiceImpl.class);

    /**
     * 会话活跃态缓存前缀（修复 P1-11：isSessionActive 每请求一次 DB COUNT 是全站性能瓶颈，
     * 现改为 Redis 缓存回填，仅缓存未命中时才查询数据库）
     */
    private static final String SESSION_ACTIVE_KEY_PREFIX = "auth:session:active:";

    /** 会话令牌指纹：库内只存 JWT 的 SHA-256（64 位小写十六进制），泄露库/备份也无法重放。 */
    private static final Pattern TOKEN_FINGERPRINT_PATTERN = Pattern.compile("[0-9a-f]{64}");

    /**
     * 归一化会话令牌：入参可能是客户端原始 JWT，也可能是库内已存的 64 位指纹。
     * <p>原始 JWT 一律转 SHA-256；已是 64 位小写十六进制则视为库内指纹原样使用。
     * 这样兼容历史明文行（查询时同时按指纹与原文匹配），新会话只写指纹。</p>
     */
    static String tokenFingerprint(String token) {
        String normalized = token.trim();
        if (TOKEN_FINGERPRINT_PATTERN.matcher(normalized).matches()) {
            return normalized;
        }
        return JwtUtils.sha256Hex(normalized);
    }
    /** 缓存 TTL 下限（秒）：即使会话剩余时间很短也至少保留该窗口，避免高频回填 */
    private static final long CACHE_TTL_MIN_SECONDS = 60L;

    private final StringRedisTemplate redisTemplate;

    public UserSessionServiceImpl(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplate = redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    /**
     * 获取用户当前有效会话
     * 查询isCurrent=true且isActive=true且未过期的会话
     */
    @Override
    public UserSession getCurrentSession(Long userId) {
        LambdaQueryWrapper<UserSession> queryWrapper = new LambdaQueryWrapper<UserSession>()
                .eq(UserSession::getUserId, userId)
                .eq(UserSession::getIsActive, true)
                .eq(UserSession::getIsCurrent, true)
                .gt(UserSession::getExpiresAt, LocalDateTime.now())
                .orderByDesc(UserSession::getLastActivity)
                .last("LIMIT 1");

        return this.getOne(queryWrapper);
    }

    /**
     * 获取用户所有会话历史（按登录时间倒序）
     */
    @Override
    public List<UserSession> getSessionHistory(Long userId) {
        LambdaQueryWrapper<UserSession> queryWrapper = new LambdaQueryWrapper<UserSession>()
                .eq(UserSession::getUserId, userId)
                .orderByDesc(UserSession::getLoginTime);

        return this.list(queryWrapper);
    }

    /**
     * 强制下线某设备
     * 将指定会话标记为无效
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void forceLogout(Long sessionId) {
        UserSession session = this.getById(sessionId);
        if (session == null) {
            throw new BusinessException("会话不存在");
        }
        session.setIsActive(false);
        this.updateById(session);
        // 同步失效 Redis 活跃缓存（修复 P1-11 缓存一致性）
        if (redisTemplate != null && session.getSessionToken() != null) {
            redisTemplate.delete(SESSION_ACTIVE_KEY_PREFIX + tokenFingerprint(session.getSessionToken()));
        }
    }

    /**
     * 清理过期会话
     * 删除所有expiresAt < now的记录
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int cleanExpiredSessions() {
        LambdaQueryWrapper<UserSession> queryWrapper = new LambdaQueryWrapper<UserSession>()
                .lt(UserSession::getExpiresAt, LocalDateTime.now());

        return this.count(queryWrapper) > 0 ? this.remove(queryWrapper) ? (int) this.count(queryWrapper) : 0 : 0;
    }

    /**
     * 获取在线用户数
     * 统计isActive=true且expiresAt > now的不同userId数量
     */
    @Override
    public Long getOnlineUserCount() {
        LambdaQueryWrapper<UserSession> queryWrapper = new LambdaQueryWrapper<UserSession>()
                .eq(UserSession::getIsActive, true)
                .gt(UserSession::getExpiresAt, LocalDateTime.now());

        // 使用SQL去重统计不同用户数
        List<UserSession> activeSessions = this.list(queryWrapper);
        return activeSessions.stream()
                .map(UserSession::getUserId)
                .distinct()
                .count();
    }

    /**
     * 检测异地登录（不同IP/设备同时活跃的会话）
     * 查询用户所有活跃会话，按IP分组，有多组IP则认为存在异地登录风险
     */
    @Override
    public List<UserSession> detectAbnormalSessions(Long userId) {
        // 查询该用户所有活跃且未过期的会话
        LambdaQueryWrapper<UserSession> queryWrapper = new LambdaQueryWrapper<UserSession>()
                .eq(UserSession::getUserId, userId)
                .eq(UserSession::getIsActive, true)
                .gt(UserSession::getExpiresAt, LocalDateTime.now())
                .orderByDesc(UserSession::getLastActivity);

        List<UserSession> activeSessions = this.list(queryWrapper);

        if (activeSessions.size() <= 1) {
            // 只有一个或没有活跃会话，不存在异常
            return new ArrayList<>();
        }

        // 按IP地址分组
        Map<String, List<UserSession>> sessionsByIp = activeSessions.stream()
                .collect(Collectors.groupingBy(
                        session -> session.getIpAddress() != null ? session.getIpAddress() : "unknown",
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        // 如果存在多个不同的IP地址，则可能存在异地登录
        if (sessionsByIp.size() > 1) {
            // 返回除最近活动会话外的其他会话作为可疑会话
            List<UserSession> abnormalSessions = new ArrayList<>();
            boolean first = true;
            for (List<UserSession> sessions : sessionsByIp.values()) {
                if (first) {
                    // 保留第一个IP组的会话（假设为正常）
                    first = false;
                    continue;
                }
                // 其他IP组的会话标记为异常
                abnormalSessions.addAll(sessions);
            }
            return abnormalSessions;
        }

        return new ArrayList<>();
    }

    /**
     * 根据 token 查询会话并检查是否活跃（修复 P1-11：Redis 缓存优先，DB 兜底回填）
     */
    @Override
    public boolean isSessionActive(String token) {
        if (token == null || token.isEmpty()) {
            return false;
        }
        String fingerprint = tokenFingerprint(token);
        // 1) 缓存命中直接返回（活跃 = "1"）；缓存键用指纹，不含原始 JWT
        if (redisTemplate != null) {
            String cached = redisTemplate.opsForValue().get(SESSION_ACTIVE_KEY_PREFIX + fingerprint);
            if ("1".equals(cached)) {
                return true;
            }
            if (cached != null) {
                // 缓存明确标记为失效（"0"），无需再查库
                return false;
            }
        }
        // 2) 缓存未命中：查库。新行只有指纹；历史明文行按原文兼容匹配（到期自然淘汰）。
        LambdaQueryWrapper<UserSession> wrapper = new LambdaQueryWrapper<UserSession>()
                .and(w -> w.eq(UserSession::getSessionToken, fingerprint)
                        .or()
                        .eq(UserSession::getSessionToken, token))
                .eq(UserSession::getIsActive, true)
                .gt(UserSession::getExpiresAt, LocalDateTime.now());
        UserSession session = this.getOne(wrapper, false);
        if (session != null && redisTemplate != null) {
            // 回填缓存，TTL 与会话剩余时间对齐（有下限），到期自动过期
            long ttlSeconds = Math.max(CACHE_TTL_MIN_SECONDS,
                    java.time.Duration.between(LocalDateTime.now(), session.getExpiresAt()).getSeconds());
            redisTemplate.opsForValue().set(SESSION_ACTIVE_KEY_PREFIX + fingerprint, "1",
                    Duration.ofSeconds(ttlSeconds));
            return true;
        }
        return session != null;
    }

    /**
     * 使会话缓存失效（按 token 强制下线）：删除 Redis 缓存并置库为无效
     *
     * <p>修复（DR-44）：这里原本用 {@code getOne(eq(sessionToken, token))} 取单行再 updateById，
     * 隐含「令牌在库里最多一行」的假设。实际上 {@code user_sessions.session_token} 只有普通索引、
     * 没有唯一约束，而访问 JWT 的全部声明（sub/username/role/iss/aud/iat/exp）在同一秒内的两次登录
     * 中完全一致，{@code iat}/{@code exp} 又按秒序列化，于是同令牌多行是可达状态。此时 MyBatis 的
     * {@code selectOne} 抛 {@code TooManyResultsException} → 兜底 500，且因外层 {@code @Transactional}
     * 连带动作回滚：登出/改密既报错，会话也没被真正吊销（实测 /api/auth/logout 返回 500 后
     * /auth/me、/auth/permissions 仍全部放行）。改为按令牌批量 UPDATE：一次覆盖所有重复行，
     * 幂等、无单行假设，也顺带让「同令牌多设备」一起下线（本就是同一份凭据）。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void evictSessionCache(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        String fingerprint = tokenFingerprint(token);
        if (redisTemplate != null) {
            redisTemplate.delete(SESSION_ACTIVE_KEY_PREFIX + fingerprint);
        }
        this.lambdaUpdate()
                .and(w -> w.eq(UserSession::getSessionToken, fingerprint)
                        .or()
                        .eq(UserSession::getSessionToken, token))
                .set(UserSession::getIsActive, false)
                .update();
    }

    /**
     * 吊销指定用户的全部活跃会话（修复 #10b：改密/重置密码后必须让已泄露的会话立即失效）。
     *
     * <p>实现要点：
     * <ol>
     *     <li>只捞 {@code userId + isActive=true + expiresAt>now} 的会话，已失效/已过期的无需重复处理；</li>
     *     <li>逐条先置库失效，再复用 {@link #evictSessionCache(String)} 清掉 Redis 活跃缓存
     *         （缓存删除后 {@code isSessionActive} 会回源到 DB，读到 {@code isActive=false} 即判否）；</li>
     *     <li>与 {@code forceLogout} 一致，全程 {@code @Transactional}，单条失败整体回滚。</li>
     * </ol>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int revokeAllActiveSessions(Long userId) {
        if (userId == null) {
            return 0;
        }
        LambdaQueryWrapper<UserSession> wrapper = new LambdaQueryWrapper<UserSession>()
                .eq(UserSession::getUserId, userId)
                .eq(UserSession::getIsActive, true)
                .gt(UserSession::getExpiresAt, LocalDateTime.now());
        List<UserSession> sessions = this.list(wrapper);
        if (sessions == null || sessions.isEmpty()) {
            return 0;
        }
        int revoked = 0;
        for (UserSession session : sessions) {
            // 先落库置失效：即便后续缓存清理失败，DB 兜底仍会让 isSessionActive 判否
            session.setIsActive(false);
            session.setIsCurrent(false);
            this.updateById(session);
            // 再清缓存（evictSessionCache 同时含 Redis 删除 + 置库失效，幂等）
            if (session.getSessionToken() != null && !session.getSessionToken().isEmpty()) {
                evictSessionCache(session.getSessionToken());
            }
            revoked++;
        }
        log.info("[session] 已全量吊销用户会话: userId={}, revoked={}", userId, revoked);
        return revoked;
    }
}
