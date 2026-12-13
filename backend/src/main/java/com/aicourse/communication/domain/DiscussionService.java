package com.aicourse.communication.domain;

import com.aicourse.analytics.model.CourseStatsVO;
import com.aicourse.communication.model.DiscussionStudentStatsVO;
import com.aicourse.communication.model.DiscussionVOs;
import com.aicourse.communication.model.DiscussionPost;
import com.aicourse.communication.model.DiscussionTopic;
import com.aicourse.communication.model.LikePostVO;
import com.aicourse.communication.model.TopicDetailVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.security.core.Authentication;

import java.util.List;

/**
 * 课程讨论服务
 */
public interface DiscussionService extends IService<DiscussionTopic> {

    /**
     * 话题列表查询条件（V46）。
     *
     * @param scope ALL / MINE / PARTICIPATED / TEACHER（教师发起）；空值等同 ALL
     * @param sort  LATEST（默认）/ HOT（回复数、浏览数优先）/ UNREPLIED（尚无回复）；空值等同 LATEST
     */
    record TopicListQuery(Long courseId, Long chapterId, String keyword, Boolean essence,
                          Long viewerId, String scope, String sort, long page, long size) {
    }

    /**
     * 发起讨论话题
     */
    DiscussionTopic createTopic(DiscussionTopic topic, Long userId, String role);

    /**
     * 话题列表统一入口（V46）：在既有筛选之上增加教师发起范围与排序，并回填发起人姓名；
     * 匿名话题对无权查看身份者隐藏发起人。
     *
     * @param auth 当前查看者；为空时按「无管理权」处理
     */
    Page<DiscussionTopic> listTopics(TopicListQuery query, Authentication auth);

    /**
     * 兼容旧调用：默认排序，按无管理权处理匿名身份。
     */
    default Page<DiscussionTopic> listTopics(Long courseId, Long chapterId, String keyword, Boolean essence,
                                             long page, long size, Long viewerId, String scope) {
        return listTopics(new TopicListQuery(courseId, chapterId, keyword, essence, viewerId, scope, null,
                page, size), null);
    }

    /**
     * 兼容旧调用：不带范围筛选。
     */
    default Page<DiscussionTopic> listTopics(Long courseId, Long chapterId, String keyword, Boolean essence,
                                             long page, long size) {
        return listTopics(courseId, chapterId, keyword, essence, page, size, null, null);
    }

    /**
     * 兼容旧调用：默认取第 1 页 20 条。
     */
    default List<DiscussionTopic> listTopics(Long courseId, Long chapterId, String keyword, Boolean essence) {
        return listTopics(courseId, chapterId, keyword, essence, 1, 20).getRecords();
    }

    /**
     * 话题详情（V46）：回发起人 / 回复人姓名与当前用户点赞态，非发起人打开时浏览数 +1。
     *
     * @param viewerId 当前查看者；为空不计浏览、不回填点赞态
     * @param auth     当前查看者凭据；课程教师 / 管理员可看到匿名话题的发起人
     */
    TopicDetailVO getTopicDetail(Long id, Long viewerId, Authentication auth);

    /**
     * 兼容旧调用：不计浏览、不回填点赞态，匿名话题按无权查看身份处理。
     */
    default TopicDetailVO getTopicDetail(Long id) {
        return getTopicDetail(id, null, null);
    }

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
     * 重新打开话题（V46）：与关闭同一套管理权判定。此前前端「重新打开」只是本地翻转状态，
     * 后端只有关闭接口，刷新后话题仍是关闭态。
     */
    DiscussionTopic reopenTopic(Long id, Authentication auth);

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

    /**
     * 教师给讨论回复评分（V51）：仅话题所属课程的教师/管理员可操作，分数 0-100。
     *
     * <p>评分是形成性评价痕迹：覆盖写、保留最近一次评分人与时间，不做历史版本。</p>
     *
     * @return 更新后的回复（含 score / scoredAt）
     */
    DiscussionPost scorePost(Long postId, java.math.BigDecimal score, Authentication auth);

    /**
     * 课程讨论统计（V51，教师/管理员）：话题数、回复数、参与人数、未回复话题数、评分覆盖与平均分。
     */
    com.aicourse.communication.model.DiscussionVOs.CourseStatsVO courseStats(Long courseId, Authentication auth);

    /**
     * 学生本人讨论得分（L1-13）：参与分、质量分，以及成绩方案中的讨论构成项。
     *
     * <p>口径与 {@code GradeSyncComponent} 一致；未评分质量分返回 null，不以 0 冒充。
     * 只读本人数据，课程成员关系由控制器校验。</p>
     */
    com.aicourse.communication.model.DiscussionStudentStatsVO studentStats(Long courseId, Long studentId);
}
