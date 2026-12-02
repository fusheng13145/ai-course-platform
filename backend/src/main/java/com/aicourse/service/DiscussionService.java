package com.aicourse.service;

import com.aicourse.entity.DiscussionPost;
import com.aicourse.entity.DiscussionTopic;
import com.aicourse.vo.LikePostVO;
import com.aicourse.vo.TopicDetailVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.security.core.Authentication;

import java.util.List;

/**
 * 课程讨论服务
 */
public interface DiscussionService extends IService<DiscussionTopic> {

    /**
     * 发起讨论话题
     */
    DiscussionTopic createTopic(DiscussionTopic topic, Long userId, String role);

    /**
     * 按课程/章节/关键词分页列出话题（置顶优先、精华优先、按最后回复时间倒序）
     * @param essence 仅筛选精华帖（null 表示不筛选）
     */
    Page<DiscussionTopic> listTopics(Long courseId, Long chapterId, String keyword, Boolean essence,
                                    long page, long size);

    /**
     * 带“我的/我参与”范围与关键词全文（标题 + 正文）筛选的分页列表。
     *
     * @param viewerId 当前登录用户；scope 为 MINE/PARTICIPATED 时必填
     * @param scope    ALL/MINE/PARTICIPATED；空值等同 ALL
     */
    Page<DiscussionTopic> listTopics(Long courseId, Long chapterId, String keyword, Boolean essence,
                                    long page, long size, Long viewerId, String scope);

    /**
     * 兼容旧调用：默认取第 1 页 20 条。
     */
    default List<DiscussionTopic> listTopics(Long courseId, Long chapterId, String keyword, Boolean essence) {
        return listTopics(courseId, chapterId, keyword, essence, 1, 20).getRecords();
    }

    /**
     * 话题详情：包含主题与全部回复
     */
    TopicDetailVO getTopicDetail(Long id);

    /**
     * 回复话题（同步维护话题回复数与最后回复时间）
     */
    DiscussionPost reply(Long topicId, DiscussionPost post, Long userId, String role);

    /**
     * 点赞/取消点赞回复（修复 P1-5：按用户去重，同一用户对同一回复仅计一次，再次点击取消）
     * @return 含 likeCount（最新点赞数）与 liked（当前用户是否已赞）的 Map
     */
    LikePostVO likePost(Long postId, Long userId);

    /**
     * 举报某条回复（阶段 2-④）：写入待审队列；同一用户对同一回复只允许一条待处理举报。
     */
    void reportPost(Long postId, Long reporterId, String reason);

    /**
     * 取某条回复所属课程的ID（用于直链之外的对象级 ACL 判定，2026-11-06 验收批）。
     * <p>点赞、编辑等以 postId 为入口的操作原先只能判「已登录」，于是任意用户可给
     * 他人课程里的回复计数。本方法只做关系查询，不重复实现成员关系规则——
     * 判定仍由 {@code CourseAccessControl} 负责。</p>
     *
     * @return 回复不存在或话题缺失时返回 null（调用方据此放行到服务层，保持原有「不存在」语义）
     */
    Long courseIdOfPost(Long postId);

    /**
     * 关闭话题：作者本人或话题所属课程的教师/管理员。
     * 课程归属由 {@code CourseAccessControl} 判定，管理员按学院作用域收口。
     */
    DiscussionTopic closeTopic(Long id, Authentication auth);

    /**
     * 置顶/取消置顶：作者本人或话题所属课程的教师/管理员。
     */
    DiscussionTopic pinTopic(Long id, boolean pinned, Authentication auth);

    /**
     * 标记/取消精华：仅话题所属课程的教师/管理员；跨课程教师与院系管理员越界均 403。
     */
    DiscussionTopic markEssence(Long id, boolean essence, Authentication auth);

    /**
     * 删除回复：作者本人或话题所属课程的教师/管理员，同步减少话题回复数。
     */
    void deletePost(Long postId, Authentication auth);

    /**
     * 删除话题：作者本人或话题所属课程的教师/管理员，级联清理该话题下全部回复与点赞。
     */
    void deleteTopic(Long id, Authentication auth);
}
