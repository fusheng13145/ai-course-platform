package com.aicourse.communication.model;

import com.aicourse.analytics.model.CourseStatsVO;
import com.aicourse.communication.model.DiscussionPost;
import com.aicourse.communication.model.DiscussionTopic;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 讨论区出参：主题 / 楼层回复。
 *
 * <p>字段与实体一一对应、零删减。`DiscussionPost` 的审核字段
 * （`moderationStatus` / `moderationReason` / `moderatedAt` / `moderatedBy`）是治理痕迹，
 * 改动前就对所有人可见，本批不做收紧——收紧属产品决策，需单独确认。
 */
public final class DiscussionVOs {

    private DiscussionVOs() {
    }

    /** 讨论主题出参。 */
    @Data
    public static class TopicVO {
        private Long id;
        private Long courseId;
        private Long chapterId;
        private String title;
        private String content;
        private String type;
        private String status;
        private Long creatorId;
        private String creatorRole;
        private Boolean isPinned;
        private Boolean isEssence;
        private Integer replyCount;
        private LocalDateTime lastReplyAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private Long teachingClassId;
        /** 发起人姓名（V46）：匿名话题对无权查看身份者显示「匿名用户」，此时 creatorId 为空 */
        private String creatorName;
        private Boolean anonymous;
        private Integer viewCount;

        public static TopicVO from(DiscussionTopic topic) {
            if (topic == null) {
                return null;
            }
            TopicVO vo = new TopicVO();
            vo.setId(topic.getId());
            vo.setCourseId(topic.getCourseId());
            vo.setChapterId(topic.getChapterId());
            vo.setTitle(topic.getTitle());
            vo.setContent(topic.getContent());
            vo.setType(topic.getType());
            vo.setStatus(topic.getStatus());
            vo.setCreatorId(topic.getCreatorId());
            vo.setCreatorRole(topic.getCreatorRole());
            vo.setIsPinned(topic.getIsPinned());
            vo.setIsEssence(topic.getIsEssence());
            vo.setReplyCount(topic.getReplyCount());
            vo.setLastReplyAt(topic.getLastReplyAt());
            vo.setCreatedAt(topic.getCreatedAt());
            vo.setUpdatedAt(topic.getUpdatedAt());
            vo.setTeachingClassId(topic.getTeachingClassId());
            vo.setCreatorName(topic.getCreatorName());
            vo.setAnonymous(Boolean.TRUE.equals(topic.getAnonymous()));
            vo.setViewCount(topic.getViewCount() != null ? topic.getViewCount() : Integer.valueOf(0));
            return vo;
        }

        public static List<TopicVO> from(List<DiscussionTopic> topics) {
            return topics == null ? List.of() : topics.stream().map(TopicVO::from).toList();
        }
    }

    /** 讨论回复出参。 */
    @Data
    public static class PostVO {
        private Long id;
        private Long topicId;
        private Long parentId;
        private Long authorId;
        private String authorRole;
        private String content;
        private Integer likeCount;
        private Integer floor;
        private String mentions;
        /** 非表字段：解析后的被 @ 用户 ID 列表。 */
        private List<Long> mentionUserIds;
        private String moderationStatus;
        private String moderationReason;
        private LocalDateTime moderatedAt;
        private Long moderatedBy;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        /** 作者姓名（V46） */
        private String authorName;
        /** 当前查看者是否已点赞（V46） */
        private Boolean liked;
        /** 教师评分（V51，0-100；null=未评分） */
        private java.math.BigDecimal score;
        /** 评分时间（V51） */
        private LocalDateTime scoredAt;

        public static PostVO from(DiscussionPost post) {
            if (post == null) {
                return null;
            }
            PostVO vo = new PostVO();
            vo.setId(post.getId());
            vo.setTopicId(post.getTopicId());
            vo.setParentId(post.getParentId());
            vo.setAuthorId(post.getAuthorId());
            vo.setAuthorRole(post.getAuthorRole());
            vo.setContent(post.getContent());
            vo.setLikeCount(post.getLikeCount());
            vo.setFloor(post.getFloor());
            vo.setMentions(post.getMentions());
            vo.setMentionUserIds(post.getMentionUserIds());
            vo.setModerationStatus(post.getModerationStatus());
            vo.setModerationReason(post.getModerationReason());
            vo.setModeratedAt(post.getModeratedAt());
            vo.setModeratedBy(post.getModeratedBy());
            vo.setCreatedAt(post.getCreatedAt());
            vo.setUpdatedAt(post.getUpdatedAt());
            vo.setAuthorName(post.getAuthorName());
            vo.setLiked(post.getLiked());
            vo.setScore(post.getScore());
            vo.setScoredAt(post.getScoredAt());
            return vo;
        }
    }

    /**
     * 课程讨论统计（V51，教师/管理员查看）。
     *
     * <p>口径：话题数/回复数按当前库中未删除行统计；参与人数 = 发起人或回复人里去重后的用户数；
     * 未回复话题 = {@code reply_count = 0}；评分覆盖只算已评分回复，平均分保留一位小数。</p>
     */
    @Data
    public static class CourseStatsVO {
        private Long courseId;
        private Integer topicCount;
        private Integer postCount;
        private Integer participantCount;
        private Integer unrepliedTopicCount;
        private Integer scoredPostCount;
        private java.math.BigDecimal averageScore;
    }
}
