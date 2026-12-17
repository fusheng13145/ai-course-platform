package com.aicourse.storage.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.storage.model.Resource;
import com.aicourse.storage.model.ResourceAccessLog;
import com.aicourse.storage.model.ResourceVersion;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.storage.infrastructure.ResourceAccessLogMapper;
import com.aicourse.storage.infrastructure.ResourceMapper;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.storage.domain.ResourceVersionService;
import com.aicourse.storage.model.ChapterResourceTreeVO;
import com.aicourse.storage.model.ResourceAccessStatsVO;
import com.aicourse.storage.model.ResourceStatsVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 课程资源服务实现类
 * 实现资源的访问权限校验、资源树构建、搜索、统计、可见性管理及章节资源查询等核心逻辑
 */
@Service
public class ResourceServiceImpl extends ServiceImpl<ResourceMapper, Resource> implements ResourceService {

    private static final Logger log = LoggerFactory.getLogger(ResourceServiceImpl.class);

    private final ResourceVersionService resourceVersionService;

    private final ResourceAccessLogMapper resourceAccessLogMapper;

    public ResourceServiceImpl(ResourceVersionService resourceVersionService,
                               ResourceAccessLogMapper resourceAccessLogMapper) {
        this.resourceVersionService = resourceVersionService;
        this.resourceAccessLogMapper = resourceAccessLogMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveWithInitialVersion(Resource resource, String versionDescription,
                                       Long uploaderId, Long fileSize) {
        save(resource);
        resourceVersionService.createNewVersion(resource.getId(), resource.getFileName(),
                resource.getFileType(), resource.getUrl(), versionDescription, uploaderId, fileSize);
    }

    @Override
    public Resource findByUrl(String storedUrl) {
        if (storedUrl == null || storedUrl.isBlank()) {
            return null;
        }
        String bareUrl = storedUrl.startsWith("/") ? storedUrl.substring(1) : storedUrl;
        java.util.List<Resource> matches = this.list(new LambdaQueryWrapper<Resource>()
                .in(Resource::getUrl, storedUrl, bareUrl)
                .last("LIMIT 1"));
        return matches.isEmpty() ? null : matches.get(0);
    }

    /**
     * 获取课程的资源树（按章节组织）
     */
    @Override
    public List<ChapterResourceTreeVO> getResourceTree(Long courseId) {
        // 查询课程下所有资源
        List<Resource> allResources = this.list(
                new LambdaQueryWrapper<Resource>()
                        .eq(Resource::getCourseId, courseId)
                        // 内容审核（③）读路径执行点：已隐藏资源不进入资源树
                        .ne(Resource::getModerationStatus, Resource.MODERATION_HIDDEN)
                        .orderByAsc(Resource::getChapterId)
                        .orderByDesc(Resource::getUploadTime)
        );

        // 按 chapterId 分组
        Map<Long, List<Resource>> groupedByChapter = allResources.stream()
                .collect(Collectors.groupingBy(r -> r.getChapterId() != null ? r.getChapterId() : 0L));

        List<ChapterResourceTreeVO> tree = new ArrayList<>();
        for (Map.Entry<Long, List<Resource>> entry : groupedByChapter.entrySet()) {
            tree.add(new ChapterResourceTreeVO(entry.getKey(), entry.getValue()));
        }
        return tree;
    }

    /**
     * 资源搜索（按标题/描述模糊搜索）
     */
    @Override
    public Page<Resource> searchResources(String keyword, Long courseId, int page, int size) {
        Page<Resource> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Resource> queryWrapper = new LambdaQueryWrapper<Resource>()
                .and(w -> w.like(Resource::getFileName, keyword)
                        .or()
                        .like(Resource::getDescription, keyword))
                .eq(courseId != null, Resource::getCourseId, courseId)
                // 内容审核（③）读路径执行点：已隐藏资源不出现在搜索结果里
                .ne(Resource::getModerationStatus, Resource.MODERATION_HIDDEN)
                .orderByDesc(Resource::getUploadTime);
        return this.page(pageParam, queryWrapper);
    }

    @Override
    public Page<Resource> searchResourcesForStudent(String keyword, Long courseId, Long classId,
                                                    int page, int size) {
        Page<Resource> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Resource> queryWrapper = new LambdaQueryWrapper<Resource>()
                .and(w -> w.like(Resource::getFileName, keyword)
                        .or()
                        .like(Resource::getDescription, keyword))
                .eq(courseId != null, Resource::getCourseId, courseId)
                .ne(Resource::getModerationStatus, Resource.MODERATION_HIDDEN)
                // 教学班可见性下沉到 SQL：分页与 total 才是同一口径
                .and(w -> w.isNull(Resource::getTeachingClassId)
                        .or(classId != null, inner -> inner.eq(Resource::getTeachingClassId, classId)))
                .orderByDesc(Resource::getUploadTime);
        return this.page(pageParam, queryWrapper);
    }

    @Override
    public Page<Resource> searchResourcesInCourses(String keyword, List<Long> readableCourseIds,
                                                   int page, int size) {
        if (readableCourseIds != null && readableCourseIds.isEmpty()) {
            return Page.of(page, size);
        }
        Page<Resource> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<Resource> queryWrapper = new LambdaQueryWrapper<Resource>()
                .and(w -> w.like(Resource::getFileName, keyword)
                        .or()
                        .like(Resource::getDescription, keyword))
                .in(readableCourseIds != null, Resource::getCourseId, readableCourseIds)
                .ne(Resource::getModerationStatus, Resource.MODERATION_HIDDEN)
                .orderByDesc(Resource::getUploadTime);
        return this.page(pageParam, queryWrapper);
    }

    /**
     * 获取资源统计信息（类型分布、大小总计等）
     */
    @Override
    public ResourceStatsVO getResourceStats(Long courseId) {
        // 查询课程下所有资源
        LambdaQueryWrapper<Resource> baseQuery = new LambdaQueryWrapper<Resource>()
                .eq(Resource::getCourseId, courseId)
                // 内容审核（③）读路径执行点：统计口径同样不计已隐藏资源（否则"已隐藏却仍计入总数"自相矛盾）
                .ne(Resource::getModerationStatus, Resource.MODERATION_HIDDEN);
        List<Resource> resources = this.list(baseQuery);
        // 按文件类型分组统计数量
        Map<String, Long> typeDistribution = resources.stream()
                .collect(Collectors.groupingBy(
                        r -> r.getFileType() != null ? r.getFileType() : "unknown",
                        Collectors.counting()
                ));

        // 批量取 active 版本（B-03 N+1 治理，2026-11-07）：此前逐资源 getActiveVersion，
        // 大课程（百级资源）会放大成百次单查；改为一次 IN 查询后按 resourceId 取用。
        Map<Long, ResourceVersion> activeVersionByResource = loadActiveVersions(resources);

        // 统计总数和总大小（通过版本表获取文件大小）
        long totalCount = resources.size();
        long totalSize = 0L;
        for (Resource resource : resources) {
            ResourceVersion activeVersion = activeVersionByResource.get(resource.getId());
            if (activeVersion != null && activeVersion.getFileSize() != null) {
                totalSize += activeVersion.getFileSize();
            }
        }

        ResourceStatsVO stats = new ResourceStatsVO(totalCount, totalSize, typeDistribution);

        // 访问热度（V52）：日志按课程一次取回后在内存聚合，避免为每个资源各查一次库。
        // L1-12：同一人、同一资源、同一天、同一动作只计 1 次（口径见 docs/功能设计与迭代路线.md §4.4）。
        List<ResourceAccessLog> accessLogs = resourceAccessLogMapper.selectList(
                new LambdaQueryWrapper<ResourceAccessLog>()
                        .eq(ResourceAccessLog::getCourseId, courseId)
                        .select(ResourceAccessLog::getId,
                                ResourceAccessLog::getResourceId,
                                ResourceAccessLog::getUserId,
                                ResourceAccessLog::getAction,
                                ResourceAccessLog::getCreatedAt));
        Set<String> totalViewKeys = new HashSet<>();
        Set<String> totalDownloadKeys = new HashSet<>();
        Map<Long, Set<String>> viewKeysByResource = new HashMap<>();
        Map<Long, Set<String>> downloadKeysByResource = new HashMap<>();
        for (ResourceAccessLog accessLog : accessLogs) {
            boolean download = ResourceAccessLog.ACTION_DOWNLOAD.equals(accessLog.getAction());
            String key = accessDayKey(accessLog, download);
            if (download) {
                totalDownloadKeys.add(key);
            } else {
                totalViewKeys.add(key);
            }
            if (accessLog.getResourceId() != null) {
                Map<Long, Set<String>> target = download ? downloadKeysByResource : viewKeysByResource;
                target.computeIfAbsent(accessLog.getResourceId(), ignored -> new HashSet<>()).add(key);
            }
        }
        stats.setTotalViewCount((long) totalViewKeys.size());
        stats.setTotalDownloadCount((long) totalDownloadKeys.size());

        Map<Long, String> fileNameById = resources.stream()
                .collect(Collectors.toMap(Resource::getId,
                        r -> r.getFileName() != null ? r.getFileName() : "未命名资源",
                        (left, right) -> left));
        Set<Long> accessedResourceIds = new HashSet<>(viewKeysByResource.keySet());
        accessedResourceIds.addAll(downloadKeysByResource.keySet());
        List<ResourceStatsVO.TopResource> topResources = accessedResourceIds.stream()
                .filter(fileNameById::containsKey)
                .map(resourceId -> {
                    long views = viewKeysByResource.getOrDefault(resourceId, Set.of()).size();
                    long downloads = downloadKeysByResource.getOrDefault(resourceId, Set.of()).size();
                    ResourceStatsVO.TopResource top = new ResourceStatsVO.TopResource();
                    top.setResourceId(resourceId);
                    top.setFileName(fileNameById.get(resourceId));
                    top.setViewCount(views);
                    top.setDownloadCount(downloads);
                    return top;
                })
                .sorted((left, right) -> Long.compare(
                        right.getViewCount() + right.getDownloadCount(),
                        left.getViewCount() + left.getDownloadCount()))
                .limit(5)
                .collect(Collectors.toList());
        stats.setTopResources(topResources);
        return stats;
    }

    /**
     * 单资源访问统计（L1-12）：按「人/资源/天/动作」去重，按日补零。
     */
    @Override
    public ResourceAccessStatsVO getAccessStats(Long resourceId, LocalDate from, LocalDate to) {
        Resource resource = this.getById(resourceId);
        if (resource == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "资源不存在");
        }
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.minusDays(29);
        if (start.isAfter(end)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "起始日期不能晚于结束日期");
        }
        if (start.plusDays(366).isBefore(end)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "统计区间不能超过 366 天");
        }

        List<ResourceAccessLog> logs = resourceAccessLogMapper.selectList(
                new LambdaQueryWrapper<ResourceAccessLog>()
                        .eq(ResourceAccessLog::getResourceId, resourceId)
                        .ge(ResourceAccessLog::getCreatedAt, start.atStartOfDay())
                        .lt(ResourceAccessLog::getCreatedAt, end.plusDays(1).atStartOfDay())
                        .select(ResourceAccessLog::getId,
                                ResourceAccessLog::getResourceId,
                                ResourceAccessLog::getUserId,
                                ResourceAccessLog::getAction,
                                ResourceAccessLog::getCreatedAt));

        Map<LocalDate, Set<String>> viewKeysByDay = new HashMap<>();
        Map<LocalDate, Set<String>> downloadKeysByDay = new HashMap<>();
        Set<Long> viewers = new HashSet<>();
        Set<Long> downloaders = new HashSet<>();
        for (ResourceAccessLog accessLog : logs) {
            LocalDate date = accessLog.getCreatedAt() == null
                    ? null : accessLog.getCreatedAt().toLocalDate();
            if (date == null) {
                continue;
            }
            boolean download = ResourceAccessLog.ACTION_DOWNLOAD.equals(accessLog.getAction());
            String key = accessLog.getUserId() != null
                    ? String.valueOf(accessLog.getUserId()) : "anonymous-" + accessLog.getId();
            if (download) {
                downloadKeysByDay.computeIfAbsent(date, ignored -> new HashSet<>()).add(key);
                if (accessLog.getUserId() != null) {
                    downloaders.add(accessLog.getUserId());
                }
            } else {
                viewKeysByDay.computeIfAbsent(date, ignored -> new HashSet<>()).add(key);
                if (accessLog.getUserId() != null) {
                    viewers.add(accessLog.getUserId());
                }
            }
        }

        ResourceAccessStatsVO stats = new ResourceAccessStatsVO();
        stats.setResourceId(resourceId);
        stats.setFileName(resource.getFileName());
        stats.setFrom(start);
        stats.setTo(end);
        long viewCount = viewKeysByDay.values().stream().mapToLong(Set::size).sum();
        long downloadCount = downloadKeysByDay.values().stream().mapToLong(Set::size).sum();
        stats.setViewCount(viewCount);
        stats.setDownloadCount(downloadCount);
        stats.setViewerCount((long) viewers.size());
        stats.setDownloaderCount((long) downloaders.size());

        List<ResourceAccessStatsVO.DailyAccess> daily = new ArrayList<>();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            daily.add(new ResourceAccessStatsVO.DailyAccess(
                    date,
                    (long) viewKeysByDay.getOrDefault(date, Set.of()).size(),
                    (long) downloadKeysByDay.getOrDefault(date, Set.of()).size()));
        }
        stats.setDaily(daily);
        return stats;
    }

    /** 课程统计去重键：人 +（资源）+ 天 + 动作；匿名访问用日志 ID 区分。 */
    private static String accessDayKey(ResourceAccessLog accessLog, boolean download) {
        LocalDate date = accessLog.getCreatedAt() == null
                ? null : accessLog.getCreatedAt().toLocalDate();
        String actor = accessLog.getUserId() != null
                ? String.valueOf(accessLog.getUserId()) : "anonymous-" + accessLog.getId();
        return accessLog.getResourceId() + "|" + actor + "|" + date + "|" + (download ? "DOWNLOAD" : "VIEW");
    }

    /**
     * 记录一次资料访问。最佳努力：异常只记 warn，不影响调用方。
     */
    @Override
    public void recordAccess(Long resourceId, Long userId, String action) {
        if (resourceId == null || action == null || action.isBlank()) {
            return;
        }
        try {
            Resource resource = this.getById(resourceId);
            if (resource == null) {
                return;
            }
            ResourceAccessLog accessLog = new ResourceAccessLog();
            accessLog.setResourceId(resourceId);
            accessLog.setCourseId(resource.getCourseId());
            accessLog.setUserId(userId);
            accessLog.setAction(action.toUpperCase(Locale.ROOT));
            accessLog.setCreatedAt(LocalDateTime.now());
            resourceAccessLogMapper.insert(accessLog);
        } catch (Exception e) {
            log.warn("记录资料访问失败（不影响主流程）: resourceId={}, action={}", resourceId, action, e);
        }
    }

    /**
     * 一次 IN 查询加载资源集合的全部 active 版本，返回 resourceId → ResourceVersion。
     * 同一资源出现多行 active（历史数据异常）时保留版本号更高的一行，与单查语义保持兼容。
     */
    private Map<Long, ResourceVersion> loadActiveVersions(List<Resource> resources) {
        List<Long> resourceIds = resources.stream()
                .map(Resource::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (resourceIds.isEmpty()) {
            return Map.of();
        }
        return resourceVersionService.list(new LambdaQueryWrapper<ResourceVersion>()
                        .in(ResourceVersion::getResourceId, resourceIds)
                        .eq(ResourceVersion::getIsActive, true))
                .stream()
                .filter(v -> v.getResourceId() != null)
                .collect(Collectors.toMap(ResourceVersion::getResourceId, v -> v, (a, b) -> {
                    int av = a.getVersionNumber() != null ? a.getVersionNumber() : 0;
                    int bv = b.getVersionNumber() != null ? b.getVersionNumber() : 0;
                    return av >= bv ? a : b;
                }));
    }

    /**
     * 资源可见性切换
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void toggleVisibility(Long resourceId, Boolean visibleToAll) {
        log.info("切换资源");

        Resource resource = this.getById(resourceId);
        if (resource == null) {
            throw new BusinessException("资源不存在");
        }
        resource.setVisibleToAll(visibleToAll);
        this.updateById(resource);
    }

    /**
     * 获取课程下某章节的资源列表
     */
    @Override
    public List<Resource> getResourcesByChapter(Long courseId, Long chapterId) {
        return this.list(
                new LambdaQueryWrapper<Resource>()
                        .eq(Resource::getCourseId, courseId)
                        .eq(Resource::getChapterId, chapterId)
                        // 内容审核（③）读路径执行点：已隐藏资源不进入章节目录
                        .ne(Resource::getModerationStatus, Resource.MODERATION_HIDDEN)
                        .orderByDesc(Resource::getUploadTime)
        );
    }
}
