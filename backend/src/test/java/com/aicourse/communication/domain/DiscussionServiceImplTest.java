package com.aicourse.communication.domain;

import com.aicourse.analytics.model.CourseStatsVO;
import com.aicourse.communication.model.DiscussionStudentStatsVO;
import com.aicourse.communication.model.DiscussionVOs;
import com.aicourse.communication.model.LikePostVO;
import com.aicourse.communication.model.TopicDetailVO;
import com.aicourse.identity.domain.UserService;
import com.aicourse.identity.model.User;
import com.aicourse.communication.model.DiscussionPost;
import com.aicourse.communication.model.DiscussionPostLike;
import com.aicourse.communication.model.DiscussionReport;
import com.aicourse.communication.model.DiscussionTopic;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.communication.infrastructure.DiscussionPostLikeMapper;
import com.aicourse.communication.infrastructure.DiscussionPostMapper;
import com.aicourse.communication.infrastructure.DiscussionReportMapper;
import com.aicourse.communication.infrastructure.DiscussionTopicMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.communication.domain.DiscussionService;
import com.aicourse.communication.domain.NotificationService;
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
    // V46：发起人姓名批量解析与话题关联章节的归属校验
    @Mock private com.aicourse.identity.domain.UserService userService;
    @Mock private com.aicourse.course.domain.CourseChapterService chapterService;
    @Mock private com.aicourse.assessment.domain.GradeService gradeService;
    @Mock private com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc;
    @InjectMocks private DiscussionServiceImpl service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "baseMapper", topicMapper);
        // 注册讨论实体 lambda 元数据，使 LambdaQueryWrapper/LambdaUpdateWrapper 在无 Spring 上下文时可用
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DiscussionPost.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DiscussionTopic.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DiscussionReport.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DiscussionPostLike.class);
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
        com.aicourse.communication.model.TopicDetailVO r = service.getTopicDetail(1L);
        assertEquals(1, r.getPosts().size());
    }

    @Test
    @DisplayName("讨论详情-不存在抛异常")
    void getTopicDetail_notFound() {
        when(topicMapper.selectById(9L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.getTopicDetail(9L));
    }

    // ==================== V46：学习通式讨论增强 ====================

    @Test
    @DisplayName("话题范围-教师发起只按 creator_role 过滤")
    void listTopics_teacherScopeFiltersCreatorRole() {
        when(topicMapper.selectPage(any(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        service.listTopics(new DiscussionService.TopicListQuery(1L, null, null, null, 2L, "TEACHER", null, 1, 20), null);
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DiscussionTopic>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(topicMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("creator_role"), "教师发起应按发起角色过滤");
        assertFalse(sql.contains("EXISTS"), "教师发起不应扫描回复表");
    }

    @Test
    @DisplayName("话题排序-最热按回复数与浏览数，默认按最后回复时间")
    void listTopics_sortHotAndDefault() {
        when(topicMapper.selectPage(any(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        service.listTopics(new DiscussionService.TopicListQuery(1L, null, null, null, null, null, "HOT", 1, 20), null);
        service.listTopics(new DiscussionService.TopicListQuery(1L, null, null, null, null, null, null, 1, 20), null);
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DiscussionTopic>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(topicMapper, times(2)).selectPage(any(), captor.capture());
        String hot = captor.getAllValues().get(0).getSqlSegment();
        String latest = captor.getAllValues().get(1).getSqlSegment();
        assertTrue(hot.contains("ORDER BY") && hot.contains("reply_count") && hot.contains("view_count"),
                "最热排序应包含回复数与浏览数");
        // 置顶、精华恒在最前：两种排序都要带
        assertTrue(hot.indexOf("is_pinned") < hot.indexOf("reply_count"), "置顶应先于回复数");
        assertFalse(latest.contains("reply_count"), "默认排序不应引入回复数");
    }

    @Test
    @DisplayName("话题排序-待回复只取尚无回复的话题")
    void listTopics_sortUnrepliedFiltersZeroReplies() {
        when(topicMapper.selectPage(any(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        service.listTopics(new DiscussionService.TopicListQuery(1L, null, null, null, null, null, "UNREPLIED", 1, 20), null);
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DiscussionTopic>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(topicMapper).selectPage(any(), captor.capture());
        assertTrue(captor.getValue().getSqlSegment().contains("reply_count"), "待回复应带回复数条件");
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(0), "待回复条件应为回复数 = 0");
    }

    @Test
    @DisplayName("匿名话题-学生看不到发起人，身份显示为匿名用户")
    void listTopics_anonymousHiddenFromStudent() {
        DiscussionTopic anonymous = topic(5L, "OPEN");
        anonymous.setAnonymous(true);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<DiscussionTopic> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 20, 1);
        page.setRecords(List.of(anonymous));
        when(topicMapper.selectPage(any(), any())).thenReturn(page);
        doThrow(new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any());

        service.listTopics(new DiscussionService.TopicListQuery(1L, null, null, null, 2L, null, null, 1, 20),
                auth(2L, "STUDENT"));

        assertNull(anonymous.getCreatorId(), "匿名话题不得向学生泄露发起人ID");
        assertNull(anonymous.getCreatorRole());
        assertEquals(DiscussionTopic.ANONYMOUS_NAME, anonymous.getCreatorName());
    }

    @Test
    @DisplayName("匿名话题-课程教师可见发起人，并回填发起人姓名")
    void listTopics_anonymousVisibleToManager() {
        DiscussionTopic anonymous = topic(5L, "OPEN");
        anonymous.setAnonymous(true);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<DiscussionTopic> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 20, 1);
        page.setRecords(List.of(anonymous));
        when(topicMapper.selectPage(any(), any())).thenReturn(page);
        com.aicourse.identity.model.User teacher = new com.aicourse.identity.model.User();
        teacher.setId(1L);
        teacher.setFullName("李老师");
        when(userService.listByIds(any())).thenReturn(List.of(teacher));

        service.listTopics(new DiscussionService.TopicListQuery(1L, null, null, null, 9L, null, null, 1, 20),
                auth(9L, "TEACHER"));

        assertEquals(1L, anonymous.getCreatorId(), "课程教师应能看到的匿名话题发起人");
        assertEquals("李老师", anonymous.getCreatorName());
    }

    @Test
    @DisplayName("匿名话题-发起人本人始终能看到自己的身份")
    void listTopics_anonymousVisibleToCreator() {
        DiscussionTopic anonymous = topic(5L, "OPEN");
        anonymous.setAnonymous(true);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<DiscussionTopic> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 20, 1);
        page.setRecords(List.of(anonymous));
        when(topicMapper.selectPage(any(), any())).thenReturn(page);
        doThrow(new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any());

        service.listTopics(new DiscussionService.TopicListQuery(1L, null, null, null, 1L, "MINE", null, 1, 20),
                auth(1L, "STUDENT"));

        assertEquals(1L, anonymous.getCreatorId(), "「我的话题」里本人必须仍能认出自己发起的匿名话题");
        verify(courseAccessControl, never()).assertCanManageCourse(any(), any());
    }

    @Test
    @DisplayName("讨论详情-非发起人打开：浏览数 +1，回填作者姓名与点赞态")
    void getTopicDetail_nonCreator_countsViewAndFillsNames() {
        DiscussionTopic t = topic(1L, "OPEN");
        t.setViewCount(4);
        when(topicMapper.selectById(1L)).thenReturn(t);
        DiscussionPost p = post(1L);
        when(postMapper.selectList(any())).thenReturn(List.of(p));
        com.aicourse.identity.model.User creator = new com.aicourse.identity.model.User();
        creator.setId(1L);
        creator.setFullName("发起人");
        com.aicourse.identity.model.User author = new com.aicourse.identity.model.User();
        author.setId(2L);
        author.setUsername("student02");
        when(userService.listByIds(any())).thenReturn(List.of(creator, author));
        DiscussionPostLike like = new DiscussionPostLike();
        like.setPostId(1L);
        when(postLikeMapper.selectList(any())).thenReturn(List.of(like));

        com.aicourse.communication.model.TopicDetailVO detail = service.getTopicDetail(1L, 2L, auth(2L, "STUDENT"));

        verify(topicMapper).update(isNull(), any());
        assertEquals(5, detail.getTopic().getViewCount());
        assertEquals("发起人", detail.getTopic().getCreatorName());
        assertEquals("student02", detail.getPosts().get(0).getAuthorName(), "无姓名时回退登录名");
        assertEquals(Boolean.TRUE, detail.getPosts().get(0).getLiked());
    }

    @Test
    @DisplayName("讨论详情-发起人自己打开不计浏览（点赞态照常回填）")
    void getTopicDetail_creatorView_doesNotCount() {
        DiscussionTopic t = topic(1L, "OPEN");
        t.setViewCount(3);
        when(topicMapper.selectById(1L)).thenReturn(t);
        when(postMapper.selectList(any())).thenReturn(List.of(post(1L)));
        when(postLikeMapper.selectList(any())).thenReturn(List.of());

        com.aicourse.communication.model.TopicDetailVO detail = service.getTopicDetail(1L, 1L, auth(1L, "STUDENT"));

        verify(topicMapper, never()).update(any(), any());
        assertEquals(3, detail.getTopic().getViewCount(), "发起人反复打开自己的话题不应虚增浏览数");
        assertEquals(Boolean.FALSE, detail.getPosts().get(0).getLiked());
    }

    @Test
    @DisplayName("重新打开-与关闭同一套管理权：作者可重开")
    void reopenTopic_ok() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, DiscussionTopic.STATUS_CLOSED));
        when(topicMapper.updateById(any(DiscussionTopic.class))).thenReturn(1);

        DiscussionTopic reopened = service.reopenTopic(1L, auth(1L, "STUDENT"));

        assertEquals(DiscussionTopic.STATUS_OPEN, reopened.getStatus());
        verify(topicMapper).updateById(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("重新打开-非作者学生被课程 ACL 拒绝")
    void reopenTopic_nonManager_forbidden() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, DiscussionTopic.STATUS_CLOSED));
        doThrow(new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any());

        assertThrows(BusinessException.class, () -> service.reopenTopic(1L, auth(2L, "STUDENT")));
        verify(topicMapper, never()).updateById(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("创建讨论-章节不属于本课程时拒绝，不落库")
    void createTopic_rejectsForeignChapter() {
        DiscussionTopic t = topic(null, null);
        t.setChapterId(66L);
        com.aicourse.course.model.CourseChapter foreign = new com.aicourse.course.model.CourseChapter();
        foreign.setId(66L);
        foreign.setCourseId(2L);
        when(chapterService.getById(66L)).thenReturn(foreign);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createTopic(t, 1L, "STUDENT"));

        assertEquals("章节不属于该课程", ex.getMessage());
        verify(topicMapper, never()).insert(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("创建讨论-类型归一为 NORMAL / QA，非法类型 400；匿名缺省 false、浏览数从 0 起")
    void createTopic_normalizesTypeAndDefaults() {
        when(topicMapper.insert(any(DiscussionTopic.class))).thenReturn(1);

        DiscussionTopic typed = topic(null, null);
        typed.setType(" qa ");
        DiscussionTopic saved = service.createTopic(typed, 1L, "STUDENT");
        assertEquals(DiscussionTopic.TYPE_QA, saved.getType());
        assertEquals(Boolean.FALSE, saved.getAnonymous());
        assertEquals(0, saved.getViewCount());

        DiscussionTopic plain = topic(null, null);
        assertEquals(DiscussionTopic.TYPE_NORMAL, service.createTopic(plain, 1L, "STUDENT").getType());

        DiscussionTopic bad = topic(null, null);
        bad.setType("DISCUSSION");
        assertThrows(BusinessException.class, () -> service.createTopic(bad, 1L, "STUDENT"));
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
        com.aicourse.communication.model.LikePostVO r = service.likePost(1L, 2L);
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
        com.aicourse.communication.model.LikePostVO r = service.likePost(1L, 2L);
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
        doThrow(new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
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
        doThrow(new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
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
        doThrow(new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any(Authentication.class));

        assertThrows(BusinessException.class, () -> service.closeTopic(1L, auth(9L, "TEACHER")));
        verify(topicMapper, never()).updateById(any(DiscussionTopic.class));
    }

    @Test
    @DisplayName("删除话题-非作者抛异常")
    void deleteTopic_noPermission() {
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        doThrow(new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "学生无权管理课程内容"))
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

        com.aicourse.communication.model.LikePostVO r = service.likePost(1L, 2L);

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
                any(com.aicourse.communication.domain.NotificationEvent.class), isNull());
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
                any(com.aicourse.communication.domain.NotificationEvent.class), isNull());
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

    @Test
    @DisplayName("讨论评分-课程教师可打分，落库分数/评分人/时间")
    void scorePost_teacherOk() {
        DiscussionPost p = post(5L);
        when(postMapper.selectById(5L)).thenReturn(p);
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        Authentication teacher = auth(9L, "TEACHER");

        DiscussionPost result = service.scorePost(5L, new java.math.BigDecimal("88"), teacher);

        verify(courseAccessControl).assertCanManageCourse(eq(1L), eq(teacher));
        assertEquals(new java.math.BigDecimal("88"), result.getScore());
        assertEquals(9L, result.getScoredBy());
        assertNotNull(result.getScoredAt());
        verify(postMapper).update(isNull(), any());
        verify(gradeAutoRecalc).recalcAfterCommit(p.getAuthorId(), 1L);
    }

    @Test
    @DisplayName("讨论评分-非课程教师被拒（403），不写库")
    void scorePost_nonTeacherForbidden() {
        when(postMapper.selectById(5L)).thenReturn(post(5L));
        when(topicMapper.selectById(1L)).thenReturn(topic(1L, "OPEN"));
        Authentication student = auth(2L, "STUDENT");
        doThrow(new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "只有课程教师可评分"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), eq(student));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.scorePost(5L, new java.math.BigDecimal("90"), student));

        assertEquals(com.aicourse.shared.web.ApiCode.FORBIDDEN, ex.getCode());
        verify(postMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("讨论评分-分数越界 400、回复不存在 404")
    void scorePost_validationAndMissing() {
        Authentication teacher = auth(9L, "TEACHER");
        assertThrows(BusinessException.class,
                () -> service.scorePost(5L, new java.math.BigDecimal("101"), teacher));
        when(postMapper.selectById(404L)).thenReturn(null);
        assertThrows(BusinessException.class,
                () -> service.scorePost(404L, new java.math.BigDecimal("60"), teacher));
    }

    @Test
    @DisplayName("讨论统计-话题/回复/参与人/未回复/评分覆盖与均分")
    void courseStats_countsAndAverage() {
        DiscussionTopic t1 = topic(1L, "OPEN");
        t1.setCreatorId(1L);
        t1.setReplyCount(2);
        DiscussionTopic t2 = topic(2L, "OPEN");
        t2.setCreatorId(null);
        t2.setReplyCount(0);
        when(topicMapper.selectList(any())).thenReturn(List.of(t1, t2));

        DiscussionPost p1 = post(11L);
        p1.setTopicId(1L);
        p1.setAuthorId(2L);
        p1.setScore(new java.math.BigDecimal("80"));
        DiscussionPost p2 = post(12L);
        p2.setTopicId(1L);
        p2.setAuthorId(null);
        p2.setScore(new java.math.BigDecimal("90"));
        when(postMapper.selectList(any())).thenReturn(List.of(p1, p2));

        com.aicourse.communication.model.DiscussionVOs.CourseStatsVO stats =
                service.courseStats(1L, auth(9L, "TEACHER"));

        assertEquals(2, stats.getTopicCount());
        assertEquals(2, stats.getPostCount());
        assertEquals(2, stats.getParticipantCount(), "参与人 = 发起人 ∪ 回复人，去重后 1、2");
        assertEquals(1, stats.getUnrepliedTopicCount());
        assertEquals(2, stats.getScoredPostCount());
        assertEquals(new java.math.BigDecimal("85.0"), stats.getAverageScore());
    }

    @Test
    @DisplayName("学生讨论得分-参与分/质量分与成绩方案讨论维度")
    void studentStats_computesScoresAndGradeComponents() {
        DiscussionTopic own = topic(1L, "OPEN");
        own.setCreatorId(4L);
        DiscussionTopic other = topic(2L, "OPEN");
        other.setCreatorId(99L);
        DiscussionTopic untouched = topic(3L, "OPEN");
        untouched.setCreatorId(99L);
        when(topicMapper.selectList(any())).thenReturn(List.of(own, other, untouched));

        DiscussionPost scored80 = post(11L);
        scored80.setTopicId(1L);
        scored80.setAuthorId(4L);
        scored80.setScore(new java.math.BigDecimal("80"));
        DiscussionPost scored90 = post(12L);
        scored90.setTopicId(2L);
        scored90.setAuthorId(4L);
        scored90.setScore(new java.math.BigDecimal("90"));
        DiscussionPost unscored = post(13L);
        unscored.setTopicId(2L);
        unscored.setAuthorId(4L);
        when(postMapper.selectList(any())).thenReturn(List.of(scored80, scored90, unscored));

        com.aicourse.assessment.model.GradePolicy policy = new com.aicourse.assessment.model.GradePolicy();
        policy.setId(7L);
        policy.setCourseId(1L);
        when(gradeService.getPolicy(1L)).thenReturn(policy);
        com.aicourse.assessment.model.FinalGradeVO finalGrade = new com.aicourse.assessment.model.FinalGradeVO();
        finalGrade.setComponents(List.of(
                new com.aicourse.assessment.model.GradeComponentDetailVO("DISCUSSION_PARTICIPATION", "讨论参与",
                        10, new java.math.BigDecimal("66.67"), new java.math.BigDecimal("6.67"), true,
                        "discussion_participation"),
                new com.aicourse.assessment.model.GradeComponentDetailVO("DISCUSSION", "讨论质量",
                        20, new java.math.BigDecimal("85.00"), new java.math.BigDecimal("17.00"), true,
                        "discussion_quality"),
                new com.aicourse.assessment.model.GradeComponentDetailVO("exam", "考试", 70,
                        new java.math.BigDecimal("90"), new java.math.BigDecimal("63"), true, "exam")));
        when(gradeService.computeFinal(7L, 4L)).thenReturn(finalGrade);

        com.aicourse.communication.model.DiscussionStudentStatsVO stats = service.studentStats(1L, 4L);

        assertEquals(3, stats.getTopicCount());
        assertEquals(2, stats.getParticipatedTopicCount());
        assertEquals(new java.math.BigDecimal("66.67"), stats.getParticipationScore());
        assertEquals(3, stats.getPostCount());
        assertEquals(2, stats.getScoredPostCount());
        assertEquals(new java.math.BigDecimal("85.00"), stats.getQualityScore());
        assertEquals(2, stats.getGradeComponents().size(), "只返回讨论来源的构成项");
        assertEquals("DISCUSSION_PARTICIPATION", stats.getGradeComponents().get(0).getKey());
        assertEquals("discussion_quality", stats.getGradeComponents().get(1).getSource());
    }

    @Test
    @DisplayName("学生讨论得分-无话题/无评分不按 0；未配置成绩方案返回空构成")
    void studentStats_emptyCourseAndNoPolicy() {
        when(topicMapper.selectList(any())).thenReturn(List.of());
        when(gradeService.getPolicy(1L)).thenReturn(null);

        com.aicourse.communication.model.DiscussionStudentStatsVO stats = service.studentStats(1L, 4L);

        assertEquals(0, stats.getTopicCount());
        assertNull(stats.getParticipationScore());
        assertEquals(0, stats.getPostCount());
        assertNull(stats.getQualityScore(), "无已评分回复时质量分必须为 null");
        assertTrue(stats.getGradeComponents().isEmpty());
    }
}
