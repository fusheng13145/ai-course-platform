package com.aicourse.service.impl;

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
import com.aicourse.service.NotificationService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 课程讨论服务单元测试（B 第一批）。
 * 依赖 DiscussionTopicMapper(baseMapper) + DiscussionPostMapper + DiscussionPostLikeMapper + NotificationService。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DiscussionServiceImplTest {

    @Mock private DiscussionTopicMapper topicMapper;
    @Mock private DiscussionPostMapper postMapper;
    @Mock private DiscussionPostLikeMapper postLikeMapper;
    @Mock private DiscussionReportMapper reportMapper;
    @Mock private NotificationService notificationService;
    @Mock private CourseAccessControl courseAccessControl;
    @InjectMocks private DiscussionServiceImpl service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "baseMapper", topicMapper);
        // 注册讨论实体 lambda 元数据，使 LambdaQueryWrapper/LambdaUpdateWrapper 在无 Spring 上下文时可用
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DiscussionPost.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DiscussionTopic.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DiscussionReport.class);
    }

    private DiscussionTopic topic(Long id, String status) {
        DiscussionTopic t = new DiscussionTopic();
        t.setId(id);
        t.setStatus(status);
        t.setCreatorId(1L);
        t.setCourseId(1L);
        t.setReplyCount(0);
        return t;
    }

    private DiscussionPost post(Long id) {
        DiscussionPost p = new DiscussionPost();
        p.setId(id);
        p.setTopicId(1L);
        p.setAuthorId(2L);
        p.setLikeCount(0);
        p.setFloor(1);
        return p;
    }

    private Authentication auth(Long userId, String role) {
        return new UsernamePasswordAuthenticationToken(userId, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @Test
    @DisplayName("创建讨论-成功且原文入库")
    void createTopic_ok() {
        when(topicMapper.insert(any(DiscussionTopic.class))).thenReturn(1);
        DiscussionTopic t = topic(1L, "OPEN");
        t.setTitle("<b>hi</b>");
        t.setContent("x");
        DiscussionTopic r = service.createTopic(t, 1L, "STUDENT");
        assertEquals(DiscussionTopic.STATUS_OPEN, r.getStatus());
        assertEquals("<b>hi</b>", r.getTitle());
    }

    @Test
    @DisplayName("列出讨论-分页返回 records 与 total")
    void listTopics_ok() {
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<DiscussionTopic> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 20, 1);
        page.setRecords(List.of(topic(1L, "OPEN")));
        when(topicMapper.selectPage(any(), any())).thenReturn(page);
        var result = service.listTopics(1L, null, null, null, 1, 20);
        assertEquals(1, result.getRecords().size());
        assertEquals(1, result.getTotal());
    }

    @Test
    @DisplayName("话题搜索-关键词同时匹配标题与正文")
    void listTopics_keywordMatchesTitleAndContent() {
        when(topicMapper.selectPage(any(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        service.listTopics(1L, null, " SQL ", null, 1, 20);
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DiscussionTopic>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(topicMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("title"), "标题必须参与搜索");
        assertTrue(sql.contains("content"), "正文必须参与搜索");
    }

    @Test
    @DisplayName("话题搜索-空白关键词与未指定范围不加过滤条件")
    void listTopics_blankKeywordAndNoScope() {
        when(topicMapper.selectPage(any(), any()))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        service.listTopics(1L, null, "   ", null, 1, 20, 7L, null);
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DiscussionTopic>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(topicMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertFalse(sql.contains("title"), "空白关键词不应拼接标题条件");
        assertFalse(sql.contains("creator_id"), "未指定范围不应拼接创建人条件");
    }

    @Test
    @DisplayName("回复-父楼层缺失拒绝，非正数 parentId 归一为顶层")
    void reply_parentMissingOrNonPositive() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));

        DiscussionPost missing = new DiscussionPost();
        missing.setParentId(99L);
        missing.setContent("missing parent");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.reply(1L, missing, 2L, "STUDENT"));
        assertEquals("被回复的楼层不存在", ex.getMessage());

        when(postMapper.selectOne(any())).thenReturn(null);
        when(postMapper.insert(any(DiscussionPost.class))).thenReturn(1);
        DiscussionPost top = new DiscussionPost();
        top.setParentId(0L);
        top.setContent("top");
        DiscussionPost saved = service.reply(1L, top, 2L, "STUDENT");
        assertNull(saved.getParentId());
    }

    @Test
    @DisplayName("回复-@提及列表中的 null 被跳过，仅保留有效用户")
    void reply_skipsNullMention() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(postMapper.selectOne(any())).thenReturn(null);
        when(postMapper.insert(any(DiscussionPost.class))).thenReturn(1);

        DiscussionPost p = new DiscussionPost();
        p.setContent("mention null");
        p.setMentionUserIds(java.util.Arrays.asList(null, 4L));
        DiscussionPost saved = service.reply(1L, p, 2L, "STUDENT");
        assertEquals("4", saved.getMentions());
    }

    @Test
    @DisplayName("回复-空 @列表不写 mentions，@自己不再重复通知")
    void reply_emptyAndSelfMentionBranches() {
        DiscussionTopic ownTopic = topic(1L, "OPEN");
        ownTopic.setCreatorId(2L); // 回复人即楼主，避免顶层回复触发楼主通知，从而只验证 @ 自己跳过
        when(topicMapper.selectById(1L)).thenReturn(ownTopic);
        when(postMapper.selectOne(any())).thenReturn(null);
        when(postMapper.insert(any(DiscussionPost.class))).thenReturn(1);

        DiscussionPost empty = new DiscussionPost();
        empty.setContent("no mention");
        empty.setMentionUserIds(java.util.Collections.emptyList());
        DiscussionPost savedEmpty = service.reply(1L, empty, 2L, "STUDENT");
        assertNull(savedEmpty.getMentions());

        DiscussionPost self = new DiscussionPost();
        self.setContent("mention self");
        self.setMentionUserIds(List.of(2L));
        DiscussionPost savedSelf = service.reply(1L, self, 2L, "STUDENT");
        assertEquals("2", savedSelf.getMentions());
        verify(notificationService, never()).publishEvent(any(), any());
    }

    @Test
    @DisplayName("话题范围-我参与含本人发起与本人回复过的话题")
    void listTopics_participatedUsesExists() {
        when(topicMapper.selectPage(any(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        service.listTopics(1L, null, null, null, 1, 20, 2L, "PARTICIPATED");
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DiscussionTopic>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(topicMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("creator_id"), "我参与应包含本人发起的话题");
        assertTrue(sql.contains("EXISTS") && sql.contains("discussion_posts"), "我参与应包含本人回复过的话题");
    }

    @Test
    @DisplayName("话题范围-我的话题只按 creator_id 过滤")
    void listTopics_mineFiltersCreator() {
        when(topicMapper.selectPage(any(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        service.listTopics(1L, null, null, null, 1, 20, 2L, "MINE");
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DiscussionTopic>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(topicMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("creator_id"));
        assertFalse(sql.contains("EXISTS"), "我的话题不应扫描回复表");
    }

    @Test
    @DisplayName("回复-楼中楼父楼层必须存在且属于同一话题")
    void reply_rejectsCrossTopicParent() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        DiscussionPost parent = new DiscussionPost();
        parent.setId(9L);
        parent.setTopicId(2L);
        when(postMapper.selectById(9L)).thenReturn(parent);

        DiscussionPost p = new DiscussionPost();
        p.setParentId(9L);
        p.setContent("cross");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.reply(1L, p, 2L, "STUDENT"));
        assertEquals("被回复的楼层不存在", ex.getMessage());
        verify(postMapper, never()).insert(any(DiscussionPost.class));
    }

    @Test
    @DisplayName("回复-同话题父楼层保留 parentId 并去重 @提及")
    void reply_keepsParentAndDeduplicatesMentions() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        DiscussionPost parent = new DiscussionPost();
        parent.setId(9L);
        parent.setTopicId(1L);
        parent.setAuthorId(3L);
        when(postMapper.selectById(9L)).thenReturn(parent);
        when(postMapper.selectOne(any())).thenReturn(null);
        when(postMapper.insert(any(DiscussionPost.class))).thenReturn(1);

        DiscussionPost p = new DiscussionPost();
        p.setParentId(9L);
        p.setContent("nested");
        p.setMentionUserIds(List.of(3L, 3L, 4L));
        DiscussionPost saved = service.reply(1L, p, 2L, "STUDENT");

        assertEquals(9L, saved.getParentId());
        assertEquals("3,4", saved.getMentions());
        verify(postMapper).insert(saved);
    }

    @Test
    @DisplayName("讨论详情-成功")
    void getTopicDetail_ok() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(postMapper.selectList(any())).thenReturn(List.of(post(1L)));
        com.aicourse.vo.TopicDetailVO r = service.getTopicDetail(1L);
        assertEquals(1, r.getPosts().size());
    }

    @Test
    @DisplayName("讨论详情-不存在抛异常")
    void getTopicDetail_notFound() {
        when(topicMapper.selectById(9L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.getTopicDetail(9L));
    }

    @Test
    @DisplayName("回复-成功并触发通知")
    void reply_ok() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(postMapper.selectOne(any())).thenReturn(null);
        when(postMapper.insert(any(DiscussionPost.class))).thenReturn(1);
        when(topicMapper.updateById(any(DiscussionTopic.class))).thenReturn(1);
        DiscussionPost p = new DiscussionPost();
        p.setTopicId(1L);
        p.setContent("hello");
        p.setMentionUserIds(List.of(3L));
        DiscussionPost r = service.reply(1L, p, 2L, "STUDENT");
        assertEquals(1, (int) r.getFloor());
    }

    @Test
    @DisplayName("回复-楼层唯一索引冲突时重算并重试")
    void reply_retriesOnFloorConflict() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        DiscussionPost maxA = new DiscussionPost();
        maxA.setFloor(5);
        DiscussionPost maxB = new DiscussionPost();
        maxB.setFloor(6);
        when(postMapper.selectOne(any())).thenReturn(maxA, maxB);
        when(postMapper.insert(any(DiscussionPost.class)))
                .thenThrow(new org.springframework.dao.DuplicateKeyException("dup floor"))
                .thenReturn(1);

        DiscussionPost p = new DiscussionPost();
        p.setTopicId(1L);
        p.setContent("retry");
        DiscussionPost r = service.reply(1L, p, 2L, "STUDENT");

        assertEquals(7, (int) r.getFloor());
        verify(postMapper, times(2)).insert(any(DiscussionPost.class));
    }

    @Test
    @DisplayName("回复-话题已关闭抛异常")
    void reply_closed() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, DiscussionTopic.STATUS_CLOSED));
        assertThrows(BusinessException.class, () -> service.reply(1L, new DiscussionPost(), 2L, "STUDENT"));
    }

    @Test
    @DisplayName("点赞-点赞成功")
    void likePost_like() {
        when(postMapper.selectById(1L)).thenReturn(post(1L));
        when(postLikeMapper.selectOne(any())).thenReturn(null);
        when(postLikeMapper.insert(any(DiscussionPostLike.class))).thenReturn(1);
        when(postMapper.updateById(any(DiscussionPost.class))).thenReturn(1);
        com.aicourse.vo.LikePostVO r = service.likePost(1L, 2L);
        assertEquals(true, r.getLiked());
    }

    @Test
    @DisplayName("点赞-取消点赞")
    void likePost_unlike() {
        when(postMapper.selectById(1L)).thenReturn(post(1L));
        DiscussionPostLike like = new DiscussionPostLike();
        like.setId(9L);
        like.setPostId(1L);
        like.setUserId(2L);
        when(postLikeMapper.selectOne(any())).thenReturn(like);
        when(postLikeMapper.deleteById(any(Long.class))).thenReturn(1);
        when(postMapper.updateById(any(DiscussionPost.class))).thenReturn(1);
        com.aicourse.vo.LikePostVO r = service.likePost(1L, 2L);
        assertEquals(false, r.getLiked());
    }

    @Test
    @DisplayName("点赞-回复不存在抛异常")
    void likePost_notFound() {
        when(postMapper.selectById(9L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.likePost(9L, 2L));
    }

    @Test
    @DisplayName("关闭话题-管理员成功")
    void closeTopic_ok() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(topicMapper.updateById(any(DiscussionTopic.class))).thenReturn(1);
        assertEquals(DiscussionTopic.STATUS_CLOSED,
                service.closeTopic(1L, auth(1L, "ADMIN")).getStatus());
    }

    @Test
    @DisplayName("置顶话题-管理员成功")
    void pinTopic_ok() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(topicMapper.updateById(any(DiscussionTopic.class))).thenReturn(1);
        service.pinTopic(1L, true, auth(1L, "ADMIN"));
        verify(topicMapper).updateById(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("标记精华-教师成功")
    void markEssence_teacherOk() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(topicMapper.updateById(any(DiscussionTopic.class))).thenReturn(1);
        service.markEssence(1L, true, auth(1L, "TEACHER"));
        verify(courseAccessControl).assertCanManageCourse(eq(1L), any(Authentication.class));
        verify(topicMapper).updateById(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("标记精华-学生无权限抛异常")
    void markEssence_studentDenied() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        doThrow(new BusinessException(com.aicourse.common.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any(Authentication.class));
        assertThrows(BusinessException.class, () -> service.markEssence(1L, true, auth(2L, "STUDENT")));
    }

    @Test
    @DisplayName("删除回复-作者成功")
    void deletePost_authorOk() {
        DiscussionPost p = post(1L);
        p.setAuthorId(2L);
        when(postMapper.selectById(1L)).thenReturn(p);
        when(postMapper.deleteById(1L)).thenReturn(1);
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(topicMapper.updateById(any(DiscussionTopic.class))).thenReturn(1);
        when(postMapper.selectCount(any())).thenReturn(2L);
        service.deletePost(1L, auth(2L, "STUDENT"));
        verify(postMapper).deleteById(1L);
        // R-08：父删子由外键级联带走，计数必须按删除后的真实行数回写，而不是简单 -1
        org.mockito.ArgumentCaptor<DiscussionTopic> captor =
                org.mockito.ArgumentCaptor.forClass(DiscussionTopic.class);
        verify(topicMapper).updateById(captor.capture());
        assertEquals(2, captor.getValue().getReplyCount());
    }

    @Test
    @DisplayName("删除回复-无权限抛异常")
    void deletePost_noPermission() {
        DiscussionPost p = post(1L);
        p.setAuthorId(2L);
        when(postMapper.selectById(1L)).thenReturn(p);
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        doThrow(new BusinessException(com.aicourse.common.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any(Authentication.class));
        assertThrows(BusinessException.class, () -> service.deletePost(1L, auth(9L, "STUDENT")));
    }

    @Test
    @DisplayName("删除话题-作者成功并按 点赞→回复→话题 级联清理")
    void deleteTopic_authorCascades() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(postMapper.selectList(any())).thenReturn(List.of(post(1L), post(2L)));
        when(postLikeMapper.delete(any())).thenReturn(2);
        when(postMapper.deleteBatchIds(any())).thenReturn(2);
        when(topicMapper.deleteById(1L)).thenReturn(1);

        service.deleteTopic(1L, auth(1L, "STUDENT"));

        verify(postLikeMapper).delete(any());
        verify(postMapper).deleteBatchIds(argThat(ids -> ids != null && ids.size() == 2));
        verify(topicMapper).deleteById(1L);
    }

    @Test
    @DisplayName("删除话题-无回复时不触碰回复/点赞表")
    void deleteTopic_withoutRepliesSkipsChildren() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(postMapper.selectList(any())).thenReturn(List.of());
        when(topicMapper.deleteById(1L)).thenReturn(1);

        service.deleteTopic(1L, auth(1L, "STUDENT"));

        verify(postLikeMapper, never()).delete(any());
        verify(postMapper, never()).deleteBatchIds(any());
        verify(topicMapper).deleteById(1L);
    }

    @Test
    @DisplayName("删除回复-本课程教师可删学生回复")
    void deletePost_teacherCanDeleteStudentReply() {
        DiscussionPost p = post(1L);
        p.setAuthorId(2L);
        when(postMapper.selectById(1L)).thenReturn(p);
        when(postMapper.deleteById(1L)).thenReturn(1);
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(topicMapper.updateById(any(DiscussionTopic.class))).thenReturn(1);

        service.deletePost(1L, auth(9L, "TEACHER"));

        verify(courseAccessControl).assertCanManageCourse(eq(1L), any(Authentication.class));
        verify(postMapper).deleteById(1L);
    }

    @Test
    @DisplayName("关闭话题-本课程教师可管理他人的课程话题")
    void closeTopic_teacherManagesCourseTopic() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(topicMapper.updateById(any(DiscussionTopic.class))).thenReturn(1);

        service.closeTopic(1L, auth(9L, "TEACHER"));

        verify(courseAccessControl).assertCanManageCourse(eq(1L), any(Authentication.class));
        verify(topicMapper).updateById(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("关闭话题-无课程归属的公共话题非作者 fail-closed")
    void closeTopic_publicTopicNonAuthorDenied() {
        DiscussionTopic publicTopic = topic(1L, "OPEN");
        publicTopic.setCourseId(null);
        when(topicMapper.selectById(1L)).thenReturn(publicTopic);

        assertThrows(BusinessException.class, () -> service.closeTopic(1L, auth(9L, "TEACHER")));
        verify(topicMapper, never()).updateById(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("关闭话题-非本课程教师被课程 ACL 拒绝 403")
    void closeTopic_teacherCrossCourseDenied() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        doThrow(new BusinessException(com.aicourse.common.ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any(Authentication.class));

        assertThrows(BusinessException.class, () -> service.closeTopic(1L, auth(9L, "TEACHER")));
        verify(topicMapper, never()).updateById(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("删除话题-非作者抛异常")
    void deleteTopic_noPermission() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        doThrow(new BusinessException(com.aicourse.common.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any(Authentication.class));
        assertThrows(BusinessException.class, () -> service.deleteTopic(1L, auth(9L, "STUDENT")));
    }

    @Test
    @DisplayName("删除话题-话题不存在抛异常")
    void deleteTopic_notFound() {
        when(topicMapper.selectById(1L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.deleteTopic(1L, auth(1L, "ADMIN")));
    }

    @Test
    @DisplayName("举报回复-写入待处理队列并带话题冗余")
    void reportPost_insertsPendingReport() {
        when(postMapper.selectById(5L)).thenReturn(post(5L));
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(reportMapper.selectOne(any())).thenReturn(null);

        service.reportPost(5L, 9L, "  广告引流  ");

        org.mockito.ArgumentCaptor<DiscussionReport> captor =
                org.mockito.ArgumentCaptor.forClass(DiscussionReport.class);
        verify(reportMapper).insert(captor.capture());
        DiscussionReport saved = captor.getValue();
        assertEquals(5L, saved.getPostId());
        assertEquals(1L, saved.getTopicId());
        assertEquals(9L, saved.getReporterId());
        assertEquals("广告引流", saved.getReason());
        assertEquals(DiscussionReport.STATUS_PENDING, saved.getStatus());
    }

    @Test
    @DisplayName("举报回复-同一用户重复待处理举报被拒绝")
    void reportPost_rejectsDuplicatePending() {
        when(postMapper.selectById(5L)).thenReturn(post(5L));
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        DiscussionReport existing = new DiscussionReport();
        existing.setId(77L);
        existing.setStatus(DiscussionReport.STATUS_PENDING);
        when(reportMapper.selectOne(any())).thenReturn(existing);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.reportPost(5L, 9L, "重复举报"));
        assertTrue(error.getMessage().contains("已举报"));
        verify(reportMapper, never()).insert(any(DiscussionReport.class));
    }

    @Test
    @DisplayName("举报回复-空 postId 与不存在的回复统一拒绝")
    void reportPost_rejectsNullAndMissingPost() {
        assertThrows(BusinessException.class, () -> service.reportPost(null, 9L, "举报"));
        assertThrows(BusinessException.class, () -> service.reportPost(404L, 9L, "举报"));
        verify(reportMapper, never()).insert(any(DiscussionReport.class));
    }

    @Test
    @DisplayName("举报回复-话题缺失拒绝，空原因按 null 入库")
    void reportPost_rejectsMissingTopicAndAllowsNullReason() {
        when(postMapper.selectById(6L)).thenReturn(post(6L));
        when(topicMapper.selectById(1L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.reportPost(6L, 9L, "举报"));

        when(postMapper.selectById(5L)).thenReturn(post(5L));
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(reportMapper.selectOne(any())).thenReturn(null);
        service.reportPost(5L, 9L, null);

        org.mockito.ArgumentCaptor<DiscussionReport> captor =
                org.mockito.ArgumentCaptor.forClass(DiscussionReport.class);
        verify(reportMapper).insert(captor.capture());
        assertNull(captor.getValue().getReason());
    }

    @Test
    @DisplayName("点赞-更新后回查不到最新回复时计数按 0 兜底")
    void likePost_latestPostMissingFallsBackToZero() {
        when(postMapper.selectById(1L)).thenReturn(post(1L), (DiscussionPost) null);
        when(postLikeMapper.selectOne(any())).thenReturn(null);
        when(postLikeMapper.insert(any(DiscussionPostLike.class))).thenReturn(1);

        com.aicourse.vo.LikePostVO r = service.likePost(1L, 2L);

        assertEquals(true, r.getLiked());
        assertEquals(0, r.getLikeCount());
    }

    @Test
    @DisplayName("回复-楼层冲突连续 5 次后终止并抛出业务异常")
    void reply_givesUpAfterFiveFloorConflicts() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(postMapper.selectOne(any())).thenReturn(null);
        when(postMapper.insert(any(DiscussionPost.class)))
                .thenThrow(new org.springframework.dao.DuplicateKeyException("dup floor"));

        DiscussionPost p = new DiscussionPost();
        p.setTopicId(1L);
        p.setContent("always conflict");

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.reply(1L, p, 2L, "STUDENT"));

        assertTrue(error.getMessage().contains("楼层分配冲突"));
        verify(postMapper, times(5)).insert(any(DiscussionPost.class));
    }

    @Test
    @DisplayName("@提及-落库后 id 为空时通知去重键为 null")
    void reply_mentionNotificationWithoutPostId() {
        DiscussionTopic ownTopic = topic(1L, "OPEN");
        ownTopic.setCreatorId(2L);
        when(topicMapper.selectById(1L)).thenReturn(ownTopic);
        when(postMapper.selectOne(any())).thenReturn(null);
        when(postMapper.insert(any(DiscussionPost.class))).thenReturn(1);
        when(courseAccessControl.canAccessCourse(1L, 3L)).thenReturn(true);

        DiscussionPost p = new DiscussionPost();
        p.setContent("mention");
        p.setMentionUserIds(List.of(3L));
        service.reply(1L, p, 2L, "STUDENT");

        verify(notificationService).publishEvent(
                any(com.aicourse.event.NotificationEvent.class), isNull());
    }

    @Test
    @DisplayName("回复通知-顶层回复 id 为空时通知去重键为 null")
    void reply_topLevelNotificationWithoutPostId() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(postMapper.selectOne(any())).thenReturn(null);
        when(postMapper.insert(any(DiscussionPost.class))).thenReturn(1);

        DiscussionPost p = new DiscussionPost();
        p.setContent("top");
        service.reply(1L, p, 2L, "STUDENT");

        verify(notificationService).publishEvent(
                any(com.aicourse.event.NotificationEvent.class), isNull());
    }

    @Test
    @DisplayName("回复通知-父楼层作者为空或与回复人相同时不重复通知")
    void reply_skipsParentWithoutAuthorOrSelf() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        when(postMapper.insert(any(DiscussionPost.class))).thenReturn(1);

        DiscussionPost parentNoAuthor = new DiscussionPost();
        parentNoAuthor.setId(9L);
        parentNoAuthor.setTopicId(1L);
        when(postMapper.selectById(9L)).thenReturn(parentNoAuthor);

        DiscussionPost p1 = new DiscussionPost();
        p1.setParentId(9L);
        p1.setContent("parent no author");
        service.reply(1L, p1, 2L, "STUDENT");

        DiscussionPost parentSelf = new DiscussionPost();
        parentSelf.setId(10L);
        parentSelf.setTopicId(1L);
        parentSelf.setAuthorId(2L);
        when(postMapper.selectById(10L)).thenReturn(parentSelf);

        DiscussionPost p2 = new DiscussionPost();
        p2.setParentId(10L);
        p2.setContent("parent self");
        service.reply(1L, p2, 2L, "STUDENT");

        verify(notificationService, never()).publishEvent(any(), any());
    }
}
