package com.aicourse.identity.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.identity.model.LoginLog;
import com.aicourse.identity.infrastructure.LoginLogMapper;
import com.aicourse.identity.domain.LoginLogService;
import com.aicourse.identity.model.AbnormalLoginVO;
import com.aicourse.analytics.model.DailyLoginTrendVO;
import com.aicourse.identity.model.LoginGlobalStatsVO;
import com.aicourse.identity.model.LoginStatsVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 登录日志服务实现类
 * 实现登录历史、统计、异常检测、趋势分析等核心业务逻辑
 */
@Service
public class LoginLogServiceImpl extends ServiceImpl<LoginLogMapper, LoginLog> implements LoginLogService {

    private static final Logger log = LoggerFactory.getLogger(LoginLogServiceImpl.class);

    /**
     * 独立事务保存登录日志：挂起调用方事务，确保「登录失败抛异常回滚」时审计行仍然落库。
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void saveInNewTransaction(LoginLog log) {
        this.save(log);
    }

    /**
     * 获取用户登录历史（分页）
     */
    @Override
    public Page<LoginLog> getUserLoginHistory(Long userId, int page, int size) {
        LambdaQueryWrapper<LoginLog> queryWrapper = new LambdaQueryWrapper<LoginLog>()
                .eq(LoginLog::getUserId, userId)
                .orderByDesc(LoginLog::getCreatedAt);

        return this.page(Page.of(page, size), queryWrapper);
    }

    /**
     * 登录统计（成功/失败次数、最后登录时间等）
     */
    @Override
    public LoginStatsVO getLoginStats(Long userId) {
        // 查询该用户所有登录日志
        List<LoginLog> allLogs = this.list(new LambdaQueryWrapper<LoginLog>()
                .eq(LoginLog::getUserId, userId));

        // 总登录次数 / 成功 / 失败
        long totalCount = allLogs.size();
        long successCount = allLogs.stream()
                .filter(log -> "SUCCESS".equals(log.getLoginStatus()))
                .count();
        long failedCount = totalCount - successCount;

        // 成功率（百分比，保留两位小数）
        double successRate = totalCount > 0 ? (double) successCount / totalCount * 100 : 0;
        successRate = Math.round(successRate * 100.0) / 100.0;

        // 最近一次成功登录
        Optional<LoginLog> lastSuccessLog = allLogs.stream()
                .filter(log -> "SUCCESS".equals(log.getLoginStatus()))
                .max(Comparator.comparing(LoginLog::getCreatedAt));
        LocalDateTime lastLoginTime = lastSuccessLog.map(LoginLog::getCreatedAt).orElse(null);
        String lastLoginIp = lastSuccessLog.map(LoginLog::getIpAddress).orElse(null);
        String lastLoginLocation = lastSuccessLog.map(LoginLog::getLocation).orElse(null);

        // 不同 IP 登录数量
        long uniqueIpCount = allLogs.stream()
                .map(LoginLog::getIpAddress)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet())
                .size();

        return new LoginStatsVO(totalCount, successCount, failedCount, successRate,
                lastLoginTime, lastLoginIp, lastLoginLocation, uniqueIpCount);
    }

    /**
     * 异常登录检测（频繁失败IP）
     * 查询同一用户最近失败的登录记录，按IP分组，找出失败次数过多的IP
     */
    @Override
    public List<LoginLog> detectSuspiciousLogins(Long userId) {
        // 查询该用户最近30天内的所有失败登录记录
        LocalDateTime thirtyDaysAgo = LocalDateTime.now().minusDays(30);
        LambdaQueryWrapper<LoginLog> failedWrapper = new LambdaQueryWrapper<LoginLog>()
                .eq(LoginLog::getUserId, userId)
                .eq(LoginLog::getLoginStatus, "FAILED")
                .ge(LoginLog::getCreatedAt, thirtyDaysAgo)
                .orderByDesc(LoginLog::getCreatedAt);

        List<LoginLog> failedLogs = this.list(failedWrapper);

        if (failedLogs.isEmpty()) {
            return new ArrayList<>();
        }

        // 按IP地址分组统计失败次数
        Map<String, List<LoginLog>> logsByIp = failedLogs.stream()
                .collect(Collectors.groupingBy(
                        log -> log.getIpAddress() != null ? log.getIpAddress() : "unknown"
                ));

        // 筛选出失败次数>=3次的IP对应的日志作为可疑记录
        List<LoginLog> suspiciousLogs = new ArrayList<>();
        for (Map.Entry<String, List<LoginLog>> entry : logsByIp.entrySet()) {
            if (entry.getValue().size() >= 3) {
                suspiciousLogs.addAll(entry.getValue());
            }
        }

        // 按时间倒序排列
        suspiciousLogs.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));

        // 只返回最近20条
        return suspiciousLogs.size() > 20 ? suspiciousLogs.subList(0, 20) : suspiciousLogs;
    }

    /**
     * 登录趋势（按日期统计）
     * 统计指定日期范围内每天的登录成功/失败次数
     */
    @Override
    public List<DailyLoginTrendVO> getLoginTrends(LocalDate start, LocalDate end) {
        return getLoginTrends(start, end, null);
    }

    /**
     * 登录趋势（按日期统计，限定用户范围）
     */
    @Override
    public List<DailyLoginTrendVO> getLoginTrends(LocalDate start, LocalDate end, List<Long> scopeUserIds) {
        List<DailyLoginTrendVO> trends = new ArrayList<>();

        try {
            // 查询日期范围内的所有登录日志
            LocalDateTime startDateTime = start.atStartOfDay();
            LocalDateTime endDateTime = end.atTime(LocalTime.MAX);

            LambdaQueryWrapper<LoginLog> queryWrapper = new LambdaQueryWrapper<LoginLog>()
                    .ge(LoginLog::getCreatedAt, startDateTime)
                    .le(LoginLog::getCreatedAt, endDateTime)
                    .orderByAsc(LoginLog::getCreatedAt);
            applyUserScope(queryWrapper, scopeUserIds);

            List<LoginLog> logs = this.list(queryWrapper);

            // 按日期分组统计（过滤掉 createdAt 为 null 的记录）
            Map<LocalDate, List<LoginLog>> logsByDate = logs.stream()
                    .filter(log -> log.getCreatedAt() != null)
                    .collect(Collectors.groupingBy(log -> log.getCreatedAt().toLocalDate()));

            // 遍历日期范围，生成每日统计数据
            LocalDate current = start;
            while (!current.isAfter(end)) {
                List<LoginLog> dayLogs = logsByDate.getOrDefault(current, new ArrayList<>());

                long successCount = dayLogs.stream()
                        .filter(log -> "SUCCESS".equals(log.getLoginStatus()))
                        .count();
                long failedCount = dayLogs.size() - successCount;

                trends.add(new DailyLoginTrendVO(
                        current.toString(), successCount, failedCount, dayLogs.size()));
                current = current.plusDays(1);
            }
        } catch (Exception e) {
            log.error("查询登录日志失败: {}", e.getMessage(), e);

            // 异常时返回空趋势数据
            trends.clear();
        }

        return trends;
    }

    /**
     * 记录登录成功（记录IP地址、UserAgent、地理位置等客户端信息）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void recordLoginSuccess(Long userId, String username, String ipAddress,
                                    String userAgent, String location) {
        LoginLog log = new LoginLog();
        log.setUserId(userId);
        log.setUsername(username);
        log.setLoginStatus("SUCCESS");
        log.setIpAddress(ipAddress);
        log.setUserAgent(userAgent);
        log.setLocation(location);
        // 从UserAgent中解析浏览器和操作系统（简单处理）
        if (userAgent != null && !userAgent.isEmpty()) {
            log.setBrowser(extractBrowser(userAgent));
            log.setOperatingSystem(extractOS(userAgent));
        }
        this.save(log);
    }

    /**
     * 记录登录失败（记录失败原因）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void recordLoginFailure(Long userId, String username, String ipAddress,
                                    String userAgent, String failureReason) {
        LoginLog log = new LoginLog();
        log.setUserId(userId);
        log.setUsername(username);
        log.setLoginStatus("FAILED");
        log.setIpAddress(ipAddress);
        log.setUserAgent(userAgent);
        log.setFailureReason(failureReason != null ? failureReason : "未知原因");
        if (userAgent != null && !userAgent.isEmpty()) {
            log.setBrowser(extractBrowser(userAgent));
            log.setOperatingSystem(extractOS(userAgent));
        }
        this.save(log);
    }

    /**
     * 按失败原因分组统计登录失败次数
     */
    @Override
    public Map<String, Long> getFailuresGroupedByReason(Long userId) {
        LambdaQueryWrapper<LoginLog> wrapper = new LambdaQueryWrapper<LoginLog>()
                .eq(LoginLog::getLoginStatus, "FAILED");
        if (userId != null) {
            wrapper.eq(LoginLog::getUserId, userId);
        }

        List<LoginLog> failedLogs = this.list(wrapper);

        return failedLogs.stream()
                .collect(Collectors.groupingBy(
                        log -> log.getFailureReason() != null ? log.getFailureReason() : "UNKNOWN",
                        Collectors.counting()
                ));
    }

    /**
     * 异常登录检测（同账号短时间内多地登录 → 异常标记）
     */
    @Override
    public AbnormalLoginVO detectAbnormalLogin(Long userId) {
        // 查询该用户最近24小时内的所有登录记录
        LocalDateTime twentyFourHoursAgo = LocalDateTime.now().minusHours(24);
        List<LoginLog> recentLogs = this.list(new LambdaQueryWrapper<LoginLog>()
                .eq(LoginLog::getUserId, userId)
                .ge(LoginLog::getCreatedAt, twentyFourHoursAgo)
                .orderByDesc(LoginLog::getCreatedAt));

        // 检测IP变化
        Set<String> uniqueIps = recentLogs.stream()
                .map(LoginLog::getIpAddress)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        boolean isAbnormal = false;
        List<String> abnormalDetails = new ArrayList<>();

        if (uniqueIps.size() > 1) {
            isAbnormal = true;
            abnormalDetails.add("24小时内从" + uniqueIps.size() + "个不同IP登录: " + String.join(", ", uniqueIps));
        }

        // 检测地理位置变化
        Set<String> uniqueLocations = recentLogs.stream()
                .map(LoginLog::getLocation)
                .filter(Objects::nonNull)
                .filter(loc -> !loc.isEmpty())
                .collect(Collectors.toSet());

        if (uniqueLocations.size() > 1) {
            isAbnormal = true;
            abnormalDetails.add("24小时内从" + uniqueLocations.size() + "个不同地点登录");
        }

        // 检测频繁失败后突然成功（可能被暴力破解后登入）
        long recentFailedCount = recentLogs.stream()
                .filter(log -> "FAILED".equals(log.getLoginStatus()))
                .count();
        long recentSuccessCount = recentLogs.stream()
                .filter(log -> "SUCCESS".equals(log.getLoginStatus()))
                .count();

        if (recentFailedCount >= 3 && recentSuccessCount >= 1) {
            isAbnormal = true;
            abnormalDetails.add("频繁失败(" + recentFailedCount + "次)后成功登录，可能存在安全风险");
        }

        // 检测异常时间段登录（凌晨2-5点）
        long nightLogins = recentLogs.stream()
                .filter(log -> log != null && "SUCCESS".equals(log.getLoginStatus())
                        && log.getCreatedAt() != null
                        && log.getCreatedAt().getHour() >= 2 && log.getCreatedAt().getHour() < 6)
                .count();

        if (nightLogins > 0) {
            abnormalDetails.add("检测到凌晨时段登录(" + nightLogins + "次)");
        }

        return new AbnormalLoginVO(userId, recentLogs.size(), isAbnormal, abnormalDetails,
                uniqueIps.size(), uniqueLocations.size(), recentFailedCount, recentSuccessCount,
                LocalDateTime.now());
    }

    // ==================== 私有辅助方法 ====================

    /**
     * 获取登录日志列表（支持分页、状态筛选、用户筛选）
     */
    @Override
    public Page<LoginLog> getLoginLogList(int page, int size, String status, Long userId) {
        LambdaQueryWrapper<LoginLog> queryWrapper = new LambdaQueryWrapper<LoginLog>();
        if (userId != null) {
            queryWrapper.eq(LoginLog::getUserId, userId);
        }
        if (status != null && !status.isEmpty()) {
            queryWrapper.eq(LoginLog::getLoginStatus, status);
        }
        queryWrapper.orderByDesc(LoginLog::getCreatedAt);
        return this.page(Page.of(page, size), queryWrapper);
    }

    /**
     * 获取全局登录统计数据
     */
    @Override
    public LoginGlobalStatsVO getGlobalLoginStats() {
        return getGlobalLoginStats(null);
    }

    /**
     * 获取全局登录统计数据（限定用户范围）
     */
    @Override
    public LoginGlobalStatsVO getGlobalLoginStats(List<Long> scopeUserIds) {
        // 安全的聚合查询：用 count 替代全表 list()
        LambdaQueryWrapper<LoginLog> totalWrapper = new LambdaQueryWrapper<>();
        applyUserScope(totalWrapper, scopeUserIds);
        long totalCount = this.count(totalWrapper);

        LambdaQueryWrapper<LoginLog> successWrapper = new LambdaQueryWrapper<LoginLog>()
                .eq(LoginLog::getLoginStatus, "SUCCESS");
        applyUserScope(successWrapper, scopeUserIds);
        long successCount = this.count(successWrapper);

        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        LambdaQueryWrapper<LoginLog> todayWrapper = new LambdaQueryWrapper<LoginLog>()
                .ge(LoginLog::getCreatedAt, todayStart);
        applyUserScope(todayWrapper, scopeUserIds);
        long todayCount = this.count(todayWrapper);

        LocalDateTime weekAgo = LocalDateTime.now().minusDays(7);
        LambdaQueryWrapper<LoginLog> weekWrapper = new LambdaQueryWrapper<LoginLog>()
                .ge(LoginLog::getCreatedAt, weekAgo);
        applyUserScope(weekWrapper, scopeUserIds);
        long weekCount = this.count(weekWrapper);

        // 各登录状态分布（仅保留数量大于 0 的状态）
        Map<String, Long> statusDist = new HashMap<>();
        String[] statuses = {"SUCCESS", "FAILED", "LOCKED", "EXPIRED"};
        for (String st : statuses) {
            LambdaQueryWrapper<LoginLog> statusWrapper = new LambdaQueryWrapper<LoginLog>()
                    .eq(LoginLog::getLoginStatus, st);
            applyUserScope(statusWrapper, scopeUserIds);
            long cnt = this.count(statusWrapper);
            if (cnt > 0) statusDist.put(st, cnt);
        }

        return new LoginGlobalStatsVO(totalCount, successCount, totalCount - successCount,
                totalCount > 0 ? Math.round(successCount * 100.0 / totalCount * 100.0) / 100.0 : 0,
                todayCount, weekCount, statusDist);
    }

    /**
     * 登录日志用户范围过滤：null=全体；空列表=无可见数据。
     */
    private void applyUserScope(LambdaQueryWrapper<LoginLog> wrapper, List<Long> scopeUserIds) {
        if (scopeUserIds == null) {
            return;
        }
        if (scopeUserIds.isEmpty()) {
            wrapper.eq(LoginLog::getUserId, -1L);
        } else {
            wrapper.in(LoginLog::getUserId, scopeUserIds);
        }
    }

    /**
     * 获取最近登录记录
     */
    @Override
    public List<LoginLog> getRecentLogs(int limit) {
        if (limit <= 0) limit = 10;
        if (limit > 100) limit = 100;
        return this.list(new LambdaQueryWrapper<LoginLog>()
                .orderByDesc(LoginLog::getCreatedAt)
                .last("LIMIT " + limit));
    }

    /**
     * 获取失败登录记录（分页）
     */
    @Override
    public Page<LoginLog> getFailureLogs(int page, int size, Long userId) {
        LambdaQueryWrapper<LoginLog> queryWrapper = new LambdaQueryWrapper<LoginLog>()
                .eq(LoginLog::getLoginStatus, "FAILED");
        if (userId != null) {
            queryWrapper.eq(LoginLog::getUserId, userId);
        }
        queryWrapper.orderByDesc(LoginLog::getCreatedAt);
        return this.page(Page.of(page, size), queryWrapper);
    }

    /**
     * 从UserAgent中提取浏览器名称
     */
    private String extractBrowser(String userAgent) {
        if (userAgent == null) return "Unknown";
        userAgent = userAgent.toLowerCase();
        if (userAgent.contains("edg/")) return "Edge";
        if (userAgent.contains("chrome/")) return "Chrome";
        if (userAgent.contains("firefox/")) return "Firefox";
        if (userAgent.contains("safari/") && !userAgent.contains("chrome")) return "Safari";
        if (userAgent.contains("msie") || userAgent.contains("trident")) return "IE";
        return "Other";
    }

    /**
     * 从UserAgent中提取操作系统名称
     */
    private String extractOS(String userAgent) {
        if (userAgent == null) return "Unknown";
        userAgent = userAgent.toLowerCase();
        if (userAgent.contains("windows nt 10")) return "Windows 10+";
        if (userAgent.contains("windows")) return "Windows";
        if (userAgent.contains("mac os x")) return "macOS";
        if (userAgent.contains("linux")) return "Linux";
        if (userAgent.contains("android")) return "Android";
        if (userAgent.contains("iphone") || userAgent.contains("ipad")) return "iOS";
        return "Other";
    }
}
