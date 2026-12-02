package com.aicourse.service.impl;

import com.aicourse.common.ApiCode;
import com.aicourse.entity.DiscussionPost;
import com.aicourse.entity.DiscussionPostLike;
import com.aicourse.entity.DiscussionReport;
import com.aicourse.entity.DiscussionTopic;
import com.aicourse.exception.BusinessException;
import com.aicourse.mapper.DiscussionPostLikeMapper;
import com.aicourse.mapper.DiscussionPostMapper;
import com.aicourse.mapper.DiscussionReportMapper;
import com.aicourse.mapper.DiscussionTopicMapper;
import com.aicourse.security.CourseAccessControl;
import com.aicourse.service.DiscussionService;
import com.aicourse.vo.LikePostVO;
import com.aicourse.vo.TopicDetailVO;
import com.aicourse.service.NotificationService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 课程讨论服务实现
 */
@Service
public class DiscussionServiceImpl extends ServiceImpl<DiscussionTopicMapper, DiscussionTopic> implements DiscussionService {

    private static final Logger log = LoggerFactory.getLogger(DiscussionServiceImpl.class);

    private final DiscussionTopicMapper topicMapper;
    private final DiscussionPostMapper postMapper;
    private final DiscussionPostLikeMapper postLikeMapper;
    private final DiscussionReportMapper reportMapper;
    private final NotificationService notificationService;
    private final CourseAccessControl courseAccessControl;

    public DiscussionServiceImpl(DiscussionTopicMapper topicMapper, DiscussionPostMapper postMapper,
                                 DiscussionPostLikeMapper postLikeMapper, DiscussionReportMapper reportMapper,
                                 NotificationService notificationService,
                                 CourseAccessControl courseAccessControl) {
        this.topicMapper = topicMapper;
        this.postMapper = postMapper;
        this.postLikeMapper = postLikeMapper;
        this.reportMapper = reportMapper;
        this.notificationService = notificationService;
        this.courseAccessControl = courseAccessControl;
    }


    /** 创建讨论 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DiscussionTopic createTopic(DiscussionTopic topic, Long userId, String role) {
        log.info("创建讨论");

        // 纯文本契约：原文入库，接口原样返回，由前端文本插值（{{ }}）负责转义。
        // 服务端再 escape 一次会让用户看到字面 &lt;，并把实体串写进库、污染关键词搜索。
        topic.setCreatorId(userId);
        topic.setCreatorRole(role);
        topic.setStatus(DiscussionTopic.STATUS_OPEN);
        topic.setIsPinned(false);
        topic.setReplyCount(0);
        this.save(topic);
        return topic;
    }


    /** 查询讨论（分页，size 上限 100，防止一次拉全表） */
    @Override
    public Page<DiscussionTopic> listTopics(Long courseId, Long chapterId, String keyword, Boolean essence,
                                            long page, long size) {
        return listTopics(courseId, chapterId, keyword, essence, page, size, null, null);
    }

    /**
     * 查询讨论：关键词同时匹配标题与正文；MINE 只看自己发起，PARTICIPATED 含自己回复过的话题。
     * 参与关系用 EXISTS 子查询，避免先查 post 再回表拼 ID 的双查询与超长 IN。
     */
    @Override
    public Page<DiscussionTopic> listTopics(Long courseId, Long chapterId, String keyword, Boolean essence,
                                            long page, long size, Long viewerId, String scope) {
        String safeKeyword = keyword == null ? null : keyword.trim();
        LambdaQueryWrapper<DiscussionTopic> qw = new LambdaQueryWrapper<DiscussionTopic>()
                .eq(courseId != null, DiscussionTopic::getCourseId, courseId)
                .eq(chapterId != null, DiscussionTopic::getChapterId, chapterId)
                .and(safeKeyword != null && !safeKeyword.isEmpty(),
                        w -> w.like(DiscussionTopic::getTitle, safeKeyword)
                                .or().like(DiscussionTopic::getContent, safeKeyword))
                .eq(essence != null, DiscussionTopic::getIsEssence, essence)
                .orderByDesc(DiscussionTopic::getIsPinned)
                .orderByDesc(DiscussionTopic::getIsEssence)
                .orderByDesc(DiscussionTopic::getLastReplyAt)
                .orderByDesc(DiscussionTopic::getCreatedAt);
        if (viewerId != null && "MINE".equalsIgnoreCase(scope)) {
            qw.eq(DiscussionTopic::getCreatorId, viewerId);
        } else if (viewerId != null && "PARTICIPATED".equalsIgnoreCase(scope)) {
            qw.and(w -> w.eq(DiscussionTopic::getCreatorId, viewerId)
                    .or()
                    .apply("EXISTS (SELECT 1 FROM discussion_posts dp "
                            + "WHERE dp.topic_id = discussion_topics.id AND dp.author_id = {0})", viewerId));
        }
        long safePage = Math.max(1, page);
        long safeSize = Math.min(100, Math.max(1, size));
        return this.page(new Page<>(safePage, safeSize), qw);
    }


    /** 查询讨论 */
    @Override
    public TopicDetailVO getTopicDetail(Long id) {
        DiscussionTopic topic = this.getById(id);
        if (topic == null) {
            throw new BusinessException("话题不存在");
        }
        LambdaQueryWrapper<DiscussionPost> qw = new LambdaQueryWrapper<DiscussionPost>()
                .eq(DiscussionPost::getTopicId, id)
                // 内容审核（③）的读路径执行点：已隐藏的回复不进入学生/教师视角（管理员经审核页仍可见）
                .ne(DiscussionPost::getModerationStatus, DiscussionPost.MODERATION_HIDDEN)
                .orderByAsc(DiscussionPost::getFloor)
                .orderByAsc(DiscussionPost::getCreatedAt);
        List<DiscussionPost> posts = postMapper.selectList(qw);
        return new TopicDetailVO(topic, posts, posts.size());
    }


    /** 讨论相关操作 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DiscussionPost reply(Long topicId, DiscussionPost post, Long userId, String role) {
        DiscussionTopic topic = this.getById(topicId);
        if (topic == null) {
            throw new BusinessException("话题不存在");
        }
        if (DiscussionTopic.STATUS_CLOSED.equals(topic.getStatus())) {
            throw new BusinessException("话题已关闭，无法回复");
        }
        post.setTopicId(topicId);
        post.setAuthorId(userId);
        post.setAuthorRole(role);
        post.setLikeCount(0);
        // 楼中楼父回复必须是同一话题下的真实楼层；前端传 0/负数按顶层处理，
        // 避免脏 parentId 造成“回复了不存在的人”或跨话题串楼。
        Long parentId = post.getParentId();
        if (parentId != null && parentId <= 0) {
            post.setParentId(null);
        } else if (parentId != null) {
            DiscussionPost parent = postMapper.selectById(parentId);
            if (parent == null || !topicId.equals(parent.getTopicId())) {
                throw new BusinessException("被回复的楼层不存在");
            }
        }
        // 纯文本契约：原文入库，前端插值负责转义（见 createTopic 注释）
        // @提及：落库为逗号分隔的用户ID列表，供前端渲染与通知；同一人重复 @ 只通知一次
        if (post.getMentionUserIds() != null && !post.getMentionUserIds().isEmpty()) {
            StringBuilder sb = new StringBuilder();
            java.util.Set<Long> seen = new java.util.HashSet<>();
            for (Long mentionedId : post.getMentionUserIds()) {
                if (mentionedId == null || !seen.add(mentionedId)) continue;
                if (sb.length() > 0) sb.append(",");
                sb.append(mentionedId);
            }
            post.setMentions(sb.toString());
        }
        // 楼层号：按话题内现有最大楼层 +1；并发下唯一索引冲突则重算重试（最多 5 次），
        // 避免两个回复同时读到同一 max 而出现重号。
        int attempts = 0;
        while (true) {
            DiscussionPost maxFloorRec = postMapper.selectOne(new LambdaQueryWrapper<DiscussionPost>()
                    .select(DiscussionPost::getFloor)
                    .eq(DiscussionPost::getTopicId, topicId)
                    .orderByDesc(DiscussionPost::getFloor)
                    .last("LIMIT 1"));
            int floor = (maxFloorRec != null && maxFloorRec.getFloor() != null ? maxFloorRec.getFloor() : 0) + 1;
            post.setFloor(floor);
            try {
                postMapper.insert(post);
                break;
            } catch (DuplicateKeyException e) {
                attempts++;
                if (attempts >= 5) {
                    log.warn("楼层分配连续冲突: topicId={}, attempts={}", topicId, attempts);
                    throw new BusinessException("楼层分配冲突，请稍后重试");
                }
                log.info("楼层冲突重试: topicId={}, floor={}, attempt={}", topicId, floor, attempts);
            }
        }
        // 计数走原子 UPDATE：多回复并发时不会互相覆盖读到的旧值。
        this.update(new LambdaUpdateWrapper<DiscussionTopic>()
                .eq(DiscussionTopic::getId, topicId)
                .setSql("reply_count = COALESCE(reply_count, 0) + 1")
                .set(DiscussionTopic::getLastReplyAt, LocalDateTime.now()));

        // 修复 P1-5：回复后通知相关人——被回复者（楼中楼）与话题发起者（顶层回复）。
        try {
            notifyRepliedUsers(topic, post, userId);
        } catch (RuntimeException ignore) {
            // 通知失败不影响回复主流程
            log.warn("回复后通知相关人失败: topicId={}, postId={}", topicId, post.getId(), ignore);
        }
        // 讨论区进阶（#70）：@提及通知被提及用户
        try {
            notifyMentionedUsers(topic, post, userId);
        } catch (RuntimeException ignore) {
            // 通知失败不影响回复主流程
            log.warn("@提及通知失败: topicId={}, postId={}", topicId, post.getId(), ignore);
        }
        return post;
    }

    /**
     * @提及通知：将回复中 @ 的用户（来自 mentionUserIds，落库于 mentions 列）逐一通知（跳过自己）。
     */
    private void notifyMentionedUsers(DiscussionTopic topic, DiscussionPost post, Long userId) {
        if (post.getMentionUserIds() == null || post.getMentionUserIds().isEmpty()) return;
        String topicTitle = topic.getTitle() != null ? topic.getTitle() : "讨论";
        for (Long mentionedId : post.getMentionUserIds()) {
            if (mentionedId == null || mentionedId.equals(userId)) continue;
            // @ 只能触达本课程受众：被提及者必须是课程负责人/教学班主讲/已审批选课学生，
            // 否则任意 userId 都能跨课程发通知（R-06）。
            if (!courseAccessControl.canAccessCourse(topic.getCourseId(), mentionedId)) {
                log.warn("@提及越界已丢弃: courseId={}, mentionerId={}, mentionedId={}",
                        topic.getCourseId(), userId, mentionedId);
                continue;
            }
            notificationService.publishEvent(
                    new com.aicourse.event.NotificationEvent.DiscussionMentioned(
                            mentionedId, topic.getId(), topicTitle, post.getId()),
                    post.getId() != null ? "DISCUSSION_MENTIONED:" + post.getId() + ":" + mentionedId : null);
        }
    }

    /**
     * 回复通知相关人：楼中楼回复通知其父回复作者；顶层回复通知话题发起者。
     * 跳过自己与被重复通知者。
     */
    private void notifyRepliedUsers(DiscussionTopic topic, DiscussionPost post, Long userId) {
        Set<Long> recipients = new HashSet<>();
        if (post.getParentId() != null) {
            DiscussionPost parent = postMapper.selectById(post.getParentId());
            if (parent != null && parent.getAuthorId() != null && !parent.getAuthorId().equals(userId)) {
                recipients.add(parent.getAuthorId());
            }
        } else if (topic.getCreatorId() != null && !topic.getCreatorId().equals(userId)) {
            recipients.add(topic.getCreatorId());
        }
        if (recipients.isEmpty()) return;

        String topicTitle = topic.getTitle() != null ? topic.getTitle() : "讨论";
        for (Long recipientId : recipients) {
            notificationService.publishEvent(
                    new com.aicourse.event.NotificationEvent.DiscussionReplied(
                            recipientId, topic.getId(), topicTitle, post.getId()),
                    post.getId() != null ? "DISCUSSION_REPLIED:" + post.getId() + ":" + recipientId : null);
        }
    }


    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reportPost(Long postId, Long reporterId, String reason) {
        DiscussionPost post = postId == null ? null : postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException("回复不存在");
        }
        DiscussionTopic topic = this.getById(post.getTopicId());
        if (topic == null) {
            throw new BusinessException("话题不存在");
        }
        DiscussionReport existing = reportMapper.selectOne(new LambdaQueryWrapper<DiscussionReport>()
                .eq(DiscussionReport::getPostId, postId)
                .eq(DiscussionReport::getReporterId, reporterId)
                .eq(DiscussionReport::getStatus, DiscussionReport.STATUS_PENDING)
                .last("LIMIT 1"));
        if (existing != null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "已举报该回复，请等待处理");
        }
        DiscussionReport report = new DiscussionReport();
        report.setPostId(postId);
        report.setTopicId(post.getTopicId());
        report.setReporterId(reporterId);
        report.setReason(reason == null ? null : reason.trim());
        report.setStatus(DiscussionReport.STATUS_PENDING);
        reportMapper.insert(report);
        log.info("讨论举报已入队: postId={}, topicId={}, reporterId={}, reportId={}",
                postId, post.getTopicId(), reporterId, report.getId());
    }

    /**
     * 回复所属课程ID（供点赞等 postId 入口的操作做对象级 ACL）。
     * 只做关系查询，不重复实现成员关系规则；回复或话题缺失时返回 null，
     * 由调用方放行到 likePost 原有的「回复不存在」语义。
     */
    @Override
    public Long courseIdOfPost(Long postId) {
        DiscussionPost post = postId == null ? null : postMapper.selectById(postId);
        if (post == null || post.getTopicId() == null) {
            return null;
        }
        DiscussionTopic topic = this.getById(post.getTopicId());
        return topic == null ? null : topic.getCourseId();
    }

    /** 讨论相关操作 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public LikePostVO likePost(Long postId, Long userId) {
        DiscussionPost post = postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException("回复不存在");
        }
        // 修复 P1-5：按用户去重——已赞则取消（点赞数-1），未赞则点赞（点赞数+1）。
        LambdaQueryWrapper<DiscussionPostLike> likeWrapper = new LambdaQueryWrapper<DiscussionPostLike>()
                .eq(DiscussionPostLike::getPostId, postId)
                .eq(DiscussionPostLike::getUserId, userId);
        DiscussionPostLike existing = postLikeMapper.selectOne(likeWrapper);
        boolean liked;
        if (existing != null) {
            postLikeMapper.deleteById(existing.getId());
            postMapper.update(null, new LambdaUpdateWrapper<DiscussionPost>()
                    .eq(DiscussionPost::getId, postId)
                    .setSql("like_count = GREATEST(COALESCE(like_count, 0) - 1, 0)"));
            liked = false;
        } else {
            DiscussionPostLike like = new DiscussionPostLike();
            like.setPostId(postId);
            like.setUserId(userId);
            postLikeMapper.insert(like);
            postMapper.update(null, new LambdaUpdateWrapper<DiscussionPost>()
                    .eq(DiscussionPost::getId, postId)
                    .setSql("like_count = COALESCE(like_count, 0) + 1"));
            liked = true;
        }
        DiscussionPost latest = postMapper.selectById(postId);
        int likeCount = latest != null && latest.getLikeCount() != null ? latest.getLikeCount() : 0;

        return new LikePostVO(likeCount, liked);
    }


    /** 关闭讨论 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DiscussionTopic closeTopic(Long id, Authentication auth) {
        DiscussionTopic topic = requireTopicManager(id, auth);
        topic.setStatus(DiscussionTopic.STATUS_CLOSED);
        this.updateById(topic);
        return topic;
    }


    /** 讨论相关操作 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DiscussionTopic pinTopic(Long id, boolean pinned, Authentication auth) {
        DiscussionTopic topic = requireTopicManager(id, auth);
        topic.setIsPinned(pinned);
        this.updateById(topic);
        return topic;
    }


    /** 标记讨论：精华属于课程治理动作，作者本人也不能自行加精。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public DiscussionTopic markEssence(Long id, boolean essence, Authentication auth) {
        DiscussionTopic topic = this.getById(id);
        if (topic == null) {
            throw new BusinessException("话题不存在");
        }
        requireCourseManager(topic, auth, "仅课程教师或管理员可标记精华");
        topic.setIsEssence(essence);
        this.updateById(topic);
        return topic;
    }


    /** 删除讨论：作者本人可删自己的回复；本课程教师/管理员可删课程内回复。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deletePost(Long postId, Authentication auth) {
        log.info("删除讨论");

        DiscussionPost post = postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException("回复不存在");
        }
        Long userId = principalId(auth);
        if (!userId.equals(post.getAuthorId())) {
            DiscussionTopic topic = this.getById(post.getTopicId());
            requireCourseManager(topic, auth, "无权删除该回复");
        }
        postMapper.deleteById(postId);
        DiscussionTopic topic = this.getById(post.getTopicId());
        if (topic != null) {
            // 父回复删除会由外键级联带走子回复，逐条 -1 会长期偏大；
            // 以删除后的真实行数回写，保证列表数字与库一致（R-08）。
            long remaining = postMapper.selectCount(new LambdaQueryWrapper<DiscussionPost>()
                    .eq(DiscussionPost::getTopicId, topic.getId()));
            topic.setReplyCount((int) remaining);
            this.updateById(topic);
        }
    }

    /** 删除话题：作者本人或话题所属课程的教师/管理员；按 点赞 → 回复 → 话题 顺序级联清理。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteTopic(Long id, Authentication auth) {
        DiscussionTopic topic = requireTopicManager(id, auth);
        List<DiscussionPost> posts = postMapper.selectList(
                new LambdaQueryWrapper<DiscussionPost>().eq(DiscussionPost::getTopicId, topic.getId()));
        if (!posts.isEmpty()) {
            List<Long> postIds = posts.stream().map(DiscussionPost::getId).toList();
            postLikeMapper.delete(new LambdaQueryWrapper<DiscussionPostLike>()
                    .in(DiscussionPostLike::getPostId, postIds));
            postMapper.deleteBatchIds(postIds);
        }
        this.removeById(topic.getId());
        log.info("删除话题 id={} 级联回复 {} 条（操作人 {}）", topic.getId(), posts.size(), principalId(auth));
    }

    /**
     * 话题管理权：作者本人，或话题所属课程的教师/管理员。
     * 无课程归属的公共话题没有“本课程教师”可判，因此仅作者本人可管理，其余 fail-closed。
     */
    private DiscussionTopic requireTopicManager(Long id, Authentication auth) {
        DiscussionTopic topic = this.getById(id);
        if (topic == null) {
            throw new BusinessException("话题不存在");
        }
        if (principalId(auth).equals(topic.getCreatorId())) {
            return topic;
        }
        if (topic.getCourseId() == null) {
            throw new BusinessException(ApiCode.FORBIDDEN, "公共讨论仅发起人可管理");
        }
        courseAccessControl.assertCanManageCourse(topic.getCourseId(), auth);
        return topic;
    }

    /** 课程治理权：必须能管理话题所属课程；无课程归属时 fail-closed。 */
    private void requireCourseManager(DiscussionTopic topic, Authentication auth, String message) {
        if (topic == null || topic.getCourseId() == null) {
            throw new BusinessException(ApiCode.FORBIDDEN, message);
        }
        courseAccessControl.assertCanManageCourse(topic.getCourseId(), auth);
    }

    /** 当前登录主体；缺失或非 Long 时按未认证处理，避免空指针放行。 */
    private Long principalId(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof Long userId)) {
            throw new BusinessException(ApiCode.UNAUTHORIZED, "未认证");
        }
        return userId;
    }
}
