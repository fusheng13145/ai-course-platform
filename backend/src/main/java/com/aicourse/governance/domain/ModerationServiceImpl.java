package com.aicourse.governance.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.PagedResponse;
import com.aicourse.shared.security.RoleConstants;
import com.aicourse.communication.model.DiscussionPost;
import com.aicourse.communication.model.DiscussionReport;
import com.aicourse.storage.model.Resource;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.communication.infrastructure.DiscussionPostMapper;
import com.aicourse.communication.infrastructure.DiscussionReportMapper;
import com.aicourse.storage.infrastructure.ResourceMapper;
import com.aicourse.governance.model.OperationLog;
import com.aicourse.course.domain.CourseCorpusChangedEvent;
import com.aicourse.governance.domain.ModerationService;
import com.aicourse.governance.domain.OperationLogService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.governance.model.BannedAuthorVO;
import com.aicourse.governance.model.ModerationPostVO;
import com.aicourse.governance.model.ModerationReportVO;
import com.aicourse.governance.model.ModerationResourceVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.context.ApplicationEventPublisher;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * {@link ModerationService} 实现。
 *
 * <p>关键取舍：
 * ① 列表用 MyBatis-Plus 分页 + 批量取作者/上传者姓名（避免逐行查询）；
 * ② DELETE 走物理删，讨论回复按其父级外键会**级联删除楼中楼**——这一点在控制器文案与页面确认框里如实说明；
 * ③ 封禁与解封只动 {@code is_active} 与三个留痕列，不触碰其它账号状态。</p>
 */
@Service
public class ModerationServiceImpl implements ModerationService {

    private static final Logger log = LoggerFactory.getLogger(ModerationServiceImpl.class);

    /** 审核状态：正常（取值与实体常量 DiscussionPost/Resource.MODERATION_NORMAL 一致）。 */
    private static final String STATUS_NORMAL = DiscussionPost.MODERATION_NORMAL;
    /** 审核状态：已隐藏（读路径过滤，可恢复；取值与实体常量一致）。 */
    private static final String STATUS_HIDDEN = DiscussionPost.MODERATION_HIDDEN;

    /** 处置动作。 */
    private static final String ACTION_HIDE = "HIDE";
    private static final String ACTION_RESTORE = "RESTORE";
    private static final String ACTION_DELETE = "DELETE";
    private static final String ACTION_DISMISS = "DISMISS";

    private static final int MAX_PAGE_SIZE = 200;
    private static final int MIN_PAGE_SIZE = 1;

    private static final ObjectMapper SNAPSHOT_MAPPER = new ObjectMapper();

    private final DiscussionPostMapper discussionPostMapper;
    private final DiscussionReportMapper discussionReportMapper;
    private final ResourceMapper resourceMapper;
    private final UserService userService;
    private final OperationLogService operationLogService;
    private final FileStorageService fileStorageService;
    private final ApplicationEventPublisher eventPublisher;

    public ModerationServiceImpl(DiscussionPostMapper discussionPostMapper,
                                 DiscussionReportMapper discussionReportMapper,
                                 ResourceMapper resourceMapper,
                                 UserService userService,
                                 OperationLogService operationLogService,
                                 FileStorageService fileStorageService,
                                 ApplicationEventPublisher eventPublisher) {
        this.discussionPostMapper = discussionPostMapper;
        this.discussionReportMapper = discussionReportMapper;
        this.resourceMapper = resourceMapper;
        this.userService = userService;
        this.operationLogService = operationLogService;
        this.fileStorageService = fileStorageService;
        this.eventPublisher = eventPublisher;
    }

    // ===================== 列表 =====================

    @Override
    public PagedResponse<ModerationPostVO> listPosts(int page, int size, String status, String keyword) {
        Page<DiscussionPost> pager = new Page<>(Math.max(page, 1), clampSize(size));
        LambdaQueryWrapper<DiscussionPost> qw = new LambdaQueryWrapper<>();
        if (STATUS_HIDDEN.equalsIgnoreCase(safe(status))) {
            qw.eq(DiscussionPost::getModerationStatus, STATUS_HIDDEN);
        } else if (STATUS_NORMAL.equalsIgnoreCase(safe(status))) {
            qw.eq(DiscussionPost::getModerationStatus, STATUS_NORMAL);
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.like(DiscussionPost::getContent, keyword.trim());
        }
        qw.orderByDesc(DiscussionPost::getCreatedAt);

        IPage<DiscussionPost> result = discussionPostMapper.selectPage(pager, qw);
        Map<Long, User> users = loadUsers(result.getRecords().stream()
                .map(DiscussionPost::getAuthorId).toList());
        List<ModerationPostVO> list = new ArrayList<>(result.getRecords().size());
        for (DiscussionPost post : result.getRecords()) {
            ModerationPostVO vo = new ModerationPostVO();
            vo.setId(post.getId());
            vo.setTopicId(post.getTopicId());
            vo.setAuthorId(post.getAuthorId());
            User author = users.get(post.getAuthorId());
            vo.setAuthorName(author != null ? author.getFullName() : null);
            vo.setContent(post.getContent());
            vo.setModerationStatus(post.getModerationStatus());
            vo.setModerationReason(post.getModerationReason());
            vo.setModeratedAt(post.getModeratedAt());
            vo.setCreatedAt(post.getCreatedAt());
            list.add(vo);
        }
        return PagedResponse.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public PagedResponse<ModerationResourceVO> listResources(int page, int size, String status, String keyword) {
        Page<Resource> pager = new Page<>(Math.max(page, 1), clampSize(size));
        LambdaQueryWrapper<Resource> qw = new LambdaQueryWrapper<>();
        if (STATUS_HIDDEN.equalsIgnoreCase(safe(status))) {
            qw.eq(Resource::getModerationStatus, STATUS_HIDDEN);
        } else if (STATUS_NORMAL.equalsIgnoreCase(safe(status))) {
            qw.eq(Resource::getModerationStatus, STATUS_NORMAL);
        }
        if (keyword != null && !keyword.isBlank()) {
            qw.like(Resource::getFileName, keyword.trim());
        }
        qw.orderByDesc(Resource::getUploadTime);

        IPage<Resource> result = resourceMapper.selectPage(pager, qw);
        Map<Long, User> users = loadUsers(result.getRecords().stream()
                .map(Resource::getUploaderId).toList());
        List<ModerationResourceVO> list = new ArrayList<>(result.getRecords().size());
        for (Resource resource : result.getRecords()) {
            ModerationResourceVO vo = new ModerationResourceVO();
            vo.setId(resource.getId());
            vo.setFileName(resource.getFileName());
            vo.setFileType(resource.getFileType());
            vo.setCourseId(resource.getCourseId());
            vo.setUploaderId(resource.getUploaderId());
            User uploader = users.get(resource.getUploaderId());
            vo.setUploaderName(uploader != null ? uploader.getFullName() : null);
            vo.setModerationStatus(resource.getModerationStatus());
            vo.setModerationReason(resource.getModerationReason());
            vo.setModeratedAt(resource.getModeratedAt());
            vo.setUploadTime(resource.getUploadTime());
            list.add(vo);
        }
        return PagedResponse.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public PagedResponse<ModerationReportVO> listReports(int page, int size, String status) {
        Page<DiscussionReport> pager = new Page<>(Math.max(page, 1), clampSize(size));
        LambdaQueryWrapper<DiscussionReport> qw = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            qw.eq(DiscussionReport::getStatus, status.trim().toUpperCase());
        }
        qw.orderByDesc(DiscussionReport::getCreatedAt);
        IPage<DiscussionReport> result = discussionReportMapper.selectPage(pager, qw);

        List<Long> reportPosts = result.getRecords().stream().map(DiscussionReport::getPostId).toList();
        List<DiscussionPost> posts = reportPosts.isEmpty()
                ? List.of()
                : discussionPostMapper.selectBatchIds(reportPosts);
        Map<Long, DiscussionPost> postMap = posts.stream()
                .collect(Collectors.toMap(DiscussionPost::getId, Function.identity(), (a, b) -> a));

        List<Long> userIds = new ArrayList<>();
        result.getRecords().forEach(r -> userIds.add(r.getReporterId()));
        posts.forEach(p -> userIds.add(p.getAuthorId()));
        Map<Long, User> users = loadUsers(userIds);

        List<ModerationReportVO> list = new ArrayList<>(result.getRecords().size());
        for (DiscussionReport report : result.getRecords()) {
            ModerationReportVO vo = new ModerationReportVO();
            vo.setId(report.getId());
            vo.setPostId(report.getPostId());
            vo.setTopicId(report.getTopicId());
            vo.setReporterId(report.getReporterId());
            User reporter = users.get(report.getReporterId());
            vo.setReporterName(reporter != null ? reporter.getFullName() : null);
            vo.setReason(report.getReason());
            vo.setStatus(report.getStatus());
            vo.setResolution(report.getResolution());
            vo.setCreatedAt(report.getCreatedAt());
            vo.setHandledAt(report.getHandledAt());
            vo.setHandledBy(report.getHandledBy());
            DiscussionPost post = postMap.get(report.getPostId());
            if (post != null) {
                vo.setPostContent(post.getContent());
                vo.setPostAuthorId(post.getAuthorId());
                User author = users.get(post.getAuthorId());
                vo.setPostAuthorName(author != null ? author.getFullName() : null);
                vo.setPostModerationStatus(post.getModerationStatus());
            }
            list.add(vo);
        }
        return PagedResponse.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> applyReportAction(Long reportId, String action, String reason, Long adminId) {
        DiscussionReport report = reportId == null ? null : discussionReportMapper.selectById(reportId);
        if (report == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "举报记录不存在：" + reportId);
        }
        if (!DiscussionReport.STATUS_PENDING.equals(report.getStatus())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该举报已处理，无需重复操作");
        }
        String normalized = safe(action).toUpperCase();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("reportId", reportId);
        data.put("postId", report.getPostId());
        data.put("action", normalized);

        if (ACTION_DISMISS.equals(normalized)) {
            closeReports(report.getPostId(), DiscussionReport.STATUS_DISMISSED, ACTION_DISMISS, adminId);
            data.put("reportStatus", DiscussionReport.STATUS_DISMISSED);
            return data;
        }
        if (!ACTION_HIDE.equals(normalized) && !ACTION_RESTORE.equals(normalized)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "举报处置仅支持 HIDE / RESTORE / DISMISS");
        }
        // 复用既有回复处置：写审核字段、读路径过滤并留操作日志；举报不连带封禁作者，封禁走独立入口。
        applyPostAction(report.getPostId(), normalized, reason, false, adminId);
        closeReports(report.getPostId(), DiscussionReport.STATUS_RESOLVED, normalized, adminId);
        data.put("reportStatus", DiscussionReport.STATUS_RESOLVED);
        return data;
    }

    /** 同一回复的所有待处理举报一并结案，避免队列残留已处置对象。 */
    private void closeReports(Long postId, String status, String resolution, Long adminId) {
        DiscussionReport patch = new DiscussionReport();
        patch.setStatus(status);
        patch.setResolution(resolution);
        patch.setHandledBy(adminId);
        patch.setHandledAt(LocalDateTime.now());
        discussionReportMapper.update(patch, new LambdaQueryWrapper<DiscussionReport>()
                .eq(DiscussionReport::getPostId, postId)
                .eq(DiscussionReport::getStatus, DiscussionReport.STATUS_PENDING));
    }

    // ===================== 处置 =====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> applyPostAction(Long postId, String action, String reason,
                                               boolean banAuthor, Long adminId) {
        DiscussionPost post = discussionPostMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "讨论回复不存在：" + postId);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("target", "discussion-posts");
        data.put("id", postId);
        data.put("action", action);

        if (ACTION_DELETE.equals(action)) {
            // 先封禁再删：删除后作者ID仍在本方法内存里，但顺序固定便于出错时整事务回滚
            boolean banned = Boolean.TRUE.equals(banAuthor)
                    && banAuthorInternal(post.getAuthorId(), reason, adminId);
            // 物理删除前写留痕快照（B-12 内容审核留痕链路，2026-11-07）：HIDE/RESTORE 的
            // 原因/时间留存在行上，DELETE 后行没了，通用 AOP 日志只有请求参数没有内容——
            // 这里把内容摘要落一条业务化 operation_log，审核页可按 module=Moderation 追溯。
            Map<String, Object> postSnapshot = new LinkedHashMap<>();
            postSnapshot.put("topicId", post.getTopicId());
            postSnapshot.put("authorId", post.getAuthorId());
            postSnapshot.put("contentExcerpt", excerpt(post.getContent()));
            writeDeleteSnapshot("discussion-post", postId, adminId, reason, postSnapshot);
            discussionPostMapper.deleteById(postId);
            data.put("moderationStatus", "DELETED");
            data.put("authorBanned", banned);
            return data;
        }

        boolean hide = ACTION_HIDE.equals(action);
        post.setModerationStatus(hide ? STATUS_HIDDEN : STATUS_NORMAL);
        post.setModerationReason(normalize(reason));
        post.setModeratedAt(LocalDateTime.now());
        post.setModeratedBy(adminId);
        discussionPostMapper.updateById(post);

        boolean banned = hide && Boolean.TRUE.equals(banAuthor)
                && banAuthorInternal(post.getAuthorId(), reason, adminId);
        data.put("moderationStatus", post.getModerationStatus());
        data.put("authorBanned", banned);
        return data;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> applyResourceAction(Long resourceId, String action, String reason,
                                                   boolean banAuthor, Long adminId) {
        Resource resource = resourceMapper.selectById(resourceId);
        if (resource == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "资源不存在：" + resourceId);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("target", "resources");
        data.put("id", resourceId);
        data.put("action", action);

        if (ACTION_DELETE.equals(action)) {
            boolean banned = Boolean.TRUE.equals(banAuthor)
                    && banAuthorInternal(resource.getUploaderId(), reason, adminId);
            // 物理删除前写留痕快照（与讨论回复同口径，见 applyPostAction 内注释）
            Map<String, Object> resourceSnapshot = new LinkedHashMap<>();
            resourceSnapshot.put("fileName", resource.getFileName());
            resourceSnapshot.put("courseId", resource.getCourseId());
            resourceSnapshot.put("uploaderId", resource.getUploaderId());
            writeDeleteSnapshot("resource", resourceId, adminId, reason, resourceSnapshot);
            resourceMapper.deleteById(resourceId);
            // V-1（2026-11-15）：删除后立即物理删盘；存储根由 StorageLayout 统一解析，
            // 仓库内已不保留 uploads/ 目录，只删外部存储根中的对象。
            boolean fileDeleted = fileStorageService.deleteByUrl(resource.getUrl());
            data.put("fileDeleted", fileDeleted);
            data.put("moderationStatus", "DELETED");
            data.put("authorBanned", banned);
            scheduleCorpusSync(data, resource.getCourseId(), "MODERATION_DELETE");
            return data;
        }

        boolean hide = ACTION_HIDE.equals(action);
        resource.setModerationStatus(hide ? STATUS_HIDDEN : STATUS_NORMAL);
        resource.setModerationReason(normalize(reason));
        resource.setModeratedAt(LocalDateTime.now());
        resource.setModeratedBy(adminId);
        resourceMapper.updateById(resource);

        boolean banned = hide && Boolean.TRUE.equals(banAuthor)
                && banAuthorInternal(resource.getUploaderId(), reason, adminId);
        data.put("moderationStatus", resource.getModerationStatus());
        data.put("authorBanned", banned);
        // SC-05b：审核隐藏/恢复同样要清理共享索引，否则学生仍可召回已隐藏资源。
        // SC-05c：改为事务提交后重建，避免索引已变而数据库回滚。
        scheduleCorpusSync(data, resource.getCourseId(), "MODERATION_" + action);
        return data;
    }

    /**
     * 事务提交后触发课程语料同步。审核动作本身在事务内完成，不能在这里同步调用外部引擎：
     * 一旦后续 DB 写入回滚，索引会先变化且无法回滚。
     */
    private void scheduleCorpusSync(Map<String, Object> data, Long courseId, String trigger) {
        data.put("ragSync", "DEFERRED");
        data.put("corpusSyncScheduled", Boolean.TRUE);
        if (courseId != null) {
            eventPublisher.publishEvent(new CourseCorpusChangedEvent(courseId, trigger));
        }
    }

    // ===================== 封禁 / 解封 =====================

    @Override
    public List<BannedAuthorVO> listBannedAuthors() {
        List<User> banned = userService.list(new LambdaQueryWrapper<User>()
                .isNotNull(User::getBannedAt)
                .orderByDesc(User::getBannedAt));
        List<BannedAuthorVO> list = new ArrayList<>(banned.size());
        for (User user : banned) {
            BannedAuthorVO vo = new BannedAuthorVO();
            vo.setUserId(user.getId());
            vo.setUsername(user.getUsername());
            vo.setFullName(user.getFullName());
            vo.setRole(user.getRole());
            vo.setBanReason(user.getBanReason());
            vo.setBannedAt(user.getBannedAt());
            vo.setBannedBy(user.getBannedBy());
            list.add(vo);
        }
        return list;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> banAuthor(Long userId, String reason, Long adminId) {
        if (!banAuthorInternal(userId, reason, adminId)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "账号不存在：" + userId);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", userId);
        data.put("banned", true);
        return data;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean unbanAuthor(Long userId) {
        User user = userService.getById(userId);
        if (user == null || user.getBannedAt() == null) {
            // 未封禁 / 非经审核封禁（如平台其它原因停用）一律不认，避免把别的停用状态"顺手解开"
            return false;
        }
        user.setIsActive(true);
        user.setBanReason(null);
        user.setBannedAt(null);
        user.setBannedBy(null);
        userService.updateById(user);
        return true;
    }

    /**
     * 封禁内核：复用 {@code is_active=0} 并写留痕三列。
     *
     * @return true=处置成功；false=账号不存在（由调用方决定是否抛 404）
     * @throws BusinessException 目标为 ADMIN 时（封禁治理者无意义，明确拒绝而非静默接受）
     */
    private boolean banAuthorInternal(Long userId, String reason, Long adminId) {
        if (userId == null) {
            return false;
        }
        User user = userService.getById(userId);
        if (user == null) {
            return false;
        }
        if (RoleConstants.ADMIN.equalsIgnoreCase(user.getRole())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "不能封禁管理员账号");
        }
        user.setIsActive(false);
        user.setBanReason(normalize(reason));
        user.setBannedAt(LocalDateTime.now());
        user.setBannedBy(adminId);
        userService.updateById(user);
        return true;
    }

    // ===================== 内部工具 =====================

    private Map<Long, User> loadUsers(List<Long> ids) {
        List<Long> distinct = ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return new HashMap<>();
        }
        return userService.listByIds(distinct).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private int clampSize(int size) {
        return Math.min(Math.max(size, MIN_PAGE_SIZE), MAX_PAGE_SIZE);
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
    /** 物理删除前的业务化留痕：写一条 module=Moderation / action=DELETE 的 operation_log（失败不阻断主流程）。 */
    private void writeDeleteSnapshot(String targetType, Long targetId, Long adminId,
                                     String reason, Map<String, Object> snapshot) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>(snapshot);
            payload.put("reason", normalize(reason));
            OperationLog log = new OperationLog();
            log.setUserId(adminId);
            log.setModule("Moderation");
            log.setAction("DELETE");
            log.setTarget(targetType + " 删除留痕");
            log.setTargetId(String.valueOf(targetId));
            log.setMethod("POST");
            log.setParams(SNAPSHOT_MAPPER.writeValueAsString(payload));
            log.setStatus("SUCCESS");
            operationLogService.save(log);
        } catch (Exception ex) {
            // 留痕失败不回滚处置动作本身，但必须留日志让运维可感知
            org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ModerationServiceImpl.class);
            log.warn("审核删除留痕写入失败 target={}:{} err={}", targetType, targetId, ex.getMessage());
        }
    }

    /** 内容摘要：去空白后截前 200 字符，避免超长回复把 params 列撑爆。 */
    private String excerpt(String content) {
        if (content == null) {
            return "";
        }
        String compact = content.replaceAll("\s+", " ").trim();
        return compact.length() <= 200 ? compact : compact.substring(0, 200) + "…";
    }

}
