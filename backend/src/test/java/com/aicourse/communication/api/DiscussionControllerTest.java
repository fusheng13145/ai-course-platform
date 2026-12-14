package com.aicourse.communication.api;
import com.aicourse.analytics.model.CourseStatsVO;
import com.aicourse.communication.model.DiscussionStudentStatsVO;
import com.aicourse.communication.model.DiscussionVOs;
import com.aicourse.communication.model.LikePostVO;
import com.aicourse.communication.model.TopicDetailVO;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.communication.api.DiscussionController;
import com.aicourse.communication.model.DiscussionPost;
import com.aicourse.communication.model.DiscussionTopic;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.communication.domain.DiscussionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * DiscussionController 接口测试（升级版：真实业务断言）。
 * 对每个 endpoint 打桩 service 并断言实体 / Map 字段透传，verify 确认路由委托。
 * closeTopic/pinTopic/markEssence 限定教师/管理员，已新增越权 403 测试。
 */
@WebMvcTest(DiscussionController.class)
class DiscussionControllerTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.communication.domain.DiscussionService discussionService;

    /**
     * 2026-11-06 验收批：控制器新增课程成员关系断言（B-05）。本切片只验「路由与委托」，
     * 归属判定本身的语义由 DiscussionAccessControlTest 覆盖，这里注入默认不拦截的替身。
     */
    @MockitoBean
    private com.aicourse.shared.security.CourseAccessControl courseAccessControl;

    @Test
    @DisplayName("POST /discussion/post/{id}/report - 课程成员提交举报返回 200")
    void reportPost_member_200() throws Exception {
        when(discussionService.courseIdOfPost(5L)).thenReturn(null);

        mockMvc.perform(post("/discussion/post/5/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"广告引流\"}")
                        .with(withUser(9L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        verify(discussionService).reportPost(5L, 9L, "广告引流");
    }

    @Test
    @DisplayName("POST /discussion/post/{id}/report - 举报理由超长 400 且不落服务")
    void reportPost_reasonTooLong_400() throws Exception {
        String reason = "x".repeat(501);
        mockMvc.perform(post("/discussion/post/5/report")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + reason + "\"}")
                        .with(withUser(9L, "STUDENT")))
                .andExpect(status().isBadRequest());

        verify(discussionService, never()).reportPost(anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("POST /discussion/topic - 发布话题返回200，ID透传")
    void createTopic_authorized_passes_security() throws Exception {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(1L);
        when(discussionService.createTopic(any(), eq(1L), any())).thenReturn(topic);
        mockMvc.perform(post("/discussion/topic").contentType(MediaType.APPLICATION_JSON).content("{\"courseId\":7}")
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(discussionService).createTopic(any(), eq(1L), any());
    }

    @Test
    @DisplayName("POST /discussion/topic - 未认证返回401")
    void createTopic_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/discussion/topic").contentType(MediaType.APPLICATION_JSON).content("{\"courseId\":7}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /discussion/topic/course/1 - 查询课程话题返回200，分页信封透传")
    void listTopics_authorized_passes_security() throws Exception {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(1L);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<DiscussionTopic> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 20, 1);
        page.setRecords(List.of(topic));
        when(discussionService.listTopics(any(DiscussionService.TopicListQuery.class), any()))
                .thenReturn(page);
        mockMvc.perform(get("/discussion/topic/course/1?chapterId=1&keyword=test&essence=true&scope=PARTICIPATED")
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.records").isArray())
                .andExpect(jsonPath("$.data.records[0].id").value(1))
                .andExpect(jsonPath("$.data.total").value(1));
        ArgumentCaptor<DiscussionService.TopicListQuery> captor =
                ArgumentCaptor.forClass(DiscussionService.TopicListQuery.class);
        verify(discussionService).listTopics(captor.capture(), any());
        DiscussionService.TopicListQuery query = captor.getValue();
        assertEquals(1L, query.courseId());
        assertEquals(1L, query.chapterId());
        assertEquals("test", query.keyword());
        assertEquals(Boolean.TRUE, query.essence());
        assertEquals(1L, query.viewerId());
        assertEquals("PARTICIPATED", query.scope());
        assertNull(query.sort(), "未指定排序时不应替客户端做选择");
        assertEquals(1L, query.page());
        assertEquals(20L, query.size());
    }

    @Test
    @DisplayName("GET /discussion/topic/course/1?scope=TEACHER&sort=HOT - 教师发起范围与最热排序原样透传")
    void listTopics_teacherScopeAndHotSort_passThrough() throws Exception {
        when(discussionService.listTopics(any(DiscussionService.TopicListQuery.class), any()))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 20, 0));
        mockMvc.perform(get("/discussion/topic/course/1?scope=TEACHER&sort=HOT&page=2&size=10")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk());
        ArgumentCaptor<DiscussionService.TopicListQuery> captor =
                ArgumentCaptor.forClass(DiscussionService.TopicListQuery.class);
        verify(discussionService).listTopics(captor.capture(), any());
        assertEquals("TEACHER", captor.getValue().scope());
        assertEquals("HOT", captor.getValue().sort());
        assertEquals(2L, captor.getValue().page());
        assertEquals(10L, captor.getValue().size());
    }

    @Test
    @DisplayName("GET /discussion/topic/1 - 话题出参带发起人姓名 / 匿名标记 / 浏览数（V46）")
    void listTopics_topicVoCarriesCreatorAndAnonymousFields() throws Exception {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(1L);
        topic.setAnonymous(true);
        topic.setCreatorName("匿名用户");
        topic.setViewCount(7);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<DiscussionTopic> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 20, 1);
        page.setRecords(List.of(topic));
        when(discussionService.listTopics(any(DiscussionService.TopicListQuery.class), any())).thenReturn(page);
        mockMvc.perform(get("/discussion/topic/course/1").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].creatorName").value("匿名用户"))
                .andExpect(jsonPath("$.data.records[0].anonymous").value(true))
                .andExpect(jsonPath("$.data.records[0].viewCount").value(7));
    }

    @Test
    @DisplayName("GET /discussion/topic/course/1?chapterId=1&keyword=test&essence=test - 未认证返回401")
    void listTopics_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/discussion/topic/course/1?chapterId=1&keyword=test&essence=test"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /discussion/topic/1 - 查询话题详情返回200，字段透传")
    void getTopic_authorized_passes_security() throws Exception {
        com.aicourse.communication.model.TopicDetailVO stub = new com.aicourse.communication.model.TopicDetailVO();
        DiscussionTopic stubTopic = new DiscussionTopic();
        stubTopic.setTitle("话题");
        stub.setTopic(stubTopic);
        stub.setPosts(List.of());
        stub.setReplyCount(0);
        when(discussionService.getTopicDetail(eq(1L), eq(1L), any())).thenReturn(stub);
        mockMvc.perform(get("/discussion/topic/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.topic.title").value("话题"));
        // V46：详情带查看者身份，服务层据此回填点赞态、计浏览数并处理匿名身份
        verify(discussionService).getTopicDetail(eq(1L), eq(1L), any());
    }

    @Test
    @DisplayName("GET /discussion/topic/1 - 未认证返回401")
    void getTopic_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/discussion/topic/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/reply - 空回复内容返回400")
    void reply_blankContent_returns400() throws Exception {
        mockMvc.perform(post("/discussion/topic/1/reply").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("回复内容不能为空"));
        verify(discussionService, never()).reply(any(), any(), any(), any());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/reply - 回复话题返回200，ID透传")
    void reply_authorized_passes_security() throws Exception {
        DiscussionPost post = new DiscussionPost();
        post.setId(1L);
        when(discussionService.reply(eq(1L), any(), eq(1L), any())).thenReturn(post);
        mockMvc.perform(post("/discussion/topic/1/reply").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"回复内容\",\"parentId\":0,\"mentionUserIds\":[2]}")
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(discussionService).reply(eq(1L), any(), eq(1L), any());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/reply - 未认证返回401")
    void reply_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/discussion/topic/1/reply").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("DELETE /discussion/1 - 作者删除话题返回200并委托级联删除")
    void deleteTopic_authorized_delegates() throws Exception {
        mockMvc.perform(delete("/discussion/1").with(withUser(7L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(discussionService).deleteTopic(eq(1L), any());
    }

    @Test
    @DisplayName("DELETE /discussion/1 - 未认证返回401")
    void deleteTopic_unauthorized_returns_401() throws Exception {
        mockMvc.perform(delete("/discussion/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("DELETE /discussion/1 - 非作者删除返回403")
    void deleteTopic_nonOwner_returns_403() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作该话题"))
                .when(discussionService).deleteTopic(eq(1L), any());
        mockMvc.perform(delete("/discussion/1").with(withUser(7L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /discussion/post/1/like - 点赞返回200，字段透传")
    void likePost_authorized_passes_security() throws Exception {
        when(discussionService.likePost(eq(1L), eq(1L))).thenReturn(new com.aicourse.communication.model.LikePostVO(1, true));
        mockMvc.perform(post("/discussion/post/1/like").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.liked").value(true));
        verify(discussionService).likePost(eq(1L), eq(1L));
    }

    @Test
    @DisplayName("POST /discussion/post/1/like - 未认证返回401")
    void likePost_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/discussion/post/1/like"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/close - 教师关闭话题返回200，ID透传")
    void closeTopic_authorized_passes_security() throws Exception {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(1L);
        when(discussionService.closeTopic(eq(1L), any())).thenReturn(topic);
        mockMvc.perform(post("/discussion/topic/1/close").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(discussionService).closeTopic(eq(1L), any());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/close - 未认证返回401")
    void closeTopic_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/discussion/topic/1/close"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/reopen - 重新打开话题返回200并委托 reopenTopic（V46）")
    void reopenTopic_authorized_delegates() throws Exception {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(1L);
        topic.setStatus(DiscussionTopic.STATUS_OPEN);
        when(discussionService.reopenTopic(eq(1L), any())).thenReturn(topic);
        mockMvc.perform(post("/discussion/topic/1/reopen").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OPEN"));
        verify(discussionService).reopenTopic(eq(1L), any());
        // 重开走独立端点，不得再借用关闭接口
        verify(discussionService, never()).closeTopic(anyLong(), any());
    }

    @Test
    @DisplayName("POST /discussion/topic - 匿名标记透传（V46），身份字段仍由服务端写入")
    void createTopic_anonymousFlag_passThrough() throws Exception {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(5L);
        when(discussionService.createTopic(any(), eq(1L), any())).thenReturn(topic);
        mockMvc.perform(post("/discussion/topic").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":7,\"title\":\"t\",\"content\":\"c\",\"anonymous\":true,\"type\":\"QA\"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk());
        ArgumentCaptor<DiscussionTopic> captor = ArgumentCaptor.forClass(DiscussionTopic.class);
        verify(discussionService).createTopic(captor.capture(), eq(1L), any());
        assertEquals(Boolean.TRUE, captor.getValue().getAnonymous());
        assertEquals("QA", captor.getValue().getType());
        assertNull(captor.getValue().getCreatorId(), "发起人由服务端按登录身份写入");
    }

    @Test
    @DisplayName("POST /discussion/topic/1/close - 非作者学生由服务层课程 ACL 拒绝 403")
    void closeTopic_student_forbidden_403() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "学生无权管理课程内容"))
                .when(discussionService).closeTopic(eq(1L), any());
        mockMvc.perform(post("/discussion/topic/1/close").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/pin - 教师置顶话题返回200，ID透传")
    void pinTopic_authorized_passes_security() throws Exception {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(1L);
        when(discussionService.pinTopic(eq(1L), eq(true), any())).thenReturn(topic);
        mockMvc.perform(post("/discussion/topic/1/pin?pinned=true").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(discussionService).pinTopic(eq(1L), eq(true), any());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/pin - 未认证返回401")
    void pinTopic_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/discussion/topic/1/pin?pinned=true"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/pin - 非作者学生由服务层课程 ACL 拒绝 403")
    void pinTopic_student_forbidden_403() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "学生无权管理课程内容"))
                .when(discussionService).pinTopic(eq(1L), eq(true), any());
        mockMvc.perform(post("/discussion/topic/1/pin?pinned=true").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/essence - 教师加精返回200，ID透传")
    void markEssence_authorized_passes_security() throws Exception {
        DiscussionTopic topic = new DiscussionTopic();
        topic.setId(1L);
        when(discussionService.markEssence(eq(1L), eq(true), any())).thenReturn(topic);
        mockMvc.perform(post("/discussion/topic/1/essence?essence=true").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(discussionService).markEssence(eq(1L), eq(true), any());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/essence - 未认证返回401")
    void markEssence_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/discussion/topic/1/essence?essence=true"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /discussion/topic/1/essence - 学生越权返回403")
    void markEssence_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/discussion/topic/1/essence?essence=true").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /discussion/post/1 - 删除帖子返回200")
    void deletePost_authorized_passes_security() throws Exception {
        mockMvc.perform(delete("/discussion/post/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(discussionService).deletePost(eq(1L), any());
    }

    @Test
    @DisplayName("DELETE /discussion/post/1 - 未认证返回401")
    void deletePost_unauthorized_returns_401() throws Exception {
        mockMvc.perform(delete("/discussion/post/1"))
                .andExpect(status().isUnauthorized());
    }

    // ==================== 入参收实体加固（批次 3B-3） ====================

    @Test
    @DisplayName("POST /discussion/topic/1/reply - 注入 authorId/楼层/审核字段一律忽略")
    void reply_ignoresInjectedServerFields() throws Exception {
        DiscussionPost post = new DiscussionPost();
        post.setId(1L);
        when(discussionService.reply(eq(1L), any(), eq(1L), any())).thenReturn(post);

        mockMvc.perform(post("/discussion/topic/1/reply").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":777,\"authorId\":999,\"authorRole\":\"ADMIN\",\"floor\":10,"
                                + "\"likeCount\":99,\"moderationStatus\":\"HIDDEN\",\"moderatedBy\":999,"
                                + "\"content\":\"回复正文\"}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        ArgumentCaptor<DiscussionPost> captor = ArgumentCaptor.forClass(DiscussionPost.class);
        verify(discussionService).reply(eq(1L), captor.capture(), eq(1L), any());
        DiscussionPost sent = captor.getValue();
        assertNull(sent.getId());
        assertNull(sent.getAuthorId(), "作者由服务端按登录身份写入");
        assertNull(sent.getAuthorRole());
        assertNull(sent.getFloor());
        assertNull(sent.getLikeCount());
        assertNull(sent.getModerationStatus(), "审核结论不能被发帖人自带");
        assertNull(sent.getModeratedBy());
        assertEquals("回复正文", sent.getContent());
    }

    @Test
    @DisplayName("POST /discussion/post/{id}/score - 教师打分 200，分数透传给服务")
    void scorePost_teacher_200() throws Exception {
        DiscussionPost post = new DiscussionPost();
        post.setId(5L);
        post.setScore(new java.math.BigDecimal("88"));
        when(discussionService.scorePost(eq(5L), any(), any())).thenReturn(post);

        mockMvc.perform(post("/discussion/post/5/score")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":88}")
                        .with(withUser(9L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").value(88));

        verify(discussionService).scorePost(eq(5L), eq(new java.math.BigDecimal("88")), any());
    }

    @Test
    @DisplayName("POST /discussion/post/{id}/score - 分数超 100 400；学生 403")
    void scorePost_validationAndRole() throws Exception {
        mockMvc.perform(post("/discussion/post/5/score")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":101}")
                        .with(withUser(9L, "TEACHER")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/discussion/post/5/score")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":80}")
                        .with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
        verify(discussionService, never()).scorePost(any(), any(), any());
    }

    @Test
    @DisplayName("GET /discussion/course/{id}/stats - 教师 200，统计字段透传")
    void courseStats_teacher_200() throws Exception {
        com.aicourse.communication.model.DiscussionVOs.CourseStatsVO stats =
                new com.aicourse.communication.model.DiscussionVOs.CourseStatsVO();
        stats.setCourseId(1L);
        stats.setTopicCount(3);
        stats.setPostCount(9);
        stats.setParticipantCount(4);
        when(discussionService.courseStats(eq(1L), any())).thenReturn(stats);

        mockMvc.perform(get("/discussion/course/1/stats").with(withUser(9L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.topicCount").value(3))
                .andExpect(jsonPath("$.data.participantCount").value(4));
    }

    @Test
    @DisplayName("GET /discussion/course/{id}/my-stats - 学生本人 200，参与/质量/成绩构成透传")
    void myStats_student_200() throws Exception {
        com.aicourse.communication.model.DiscussionStudentStatsVO stats = new com.aicourse.communication.model.DiscussionStudentStatsVO();
        stats.setCourseId(1L);
        stats.setTopicCount(3);
        stats.setParticipatedTopicCount(2);
        stats.setParticipationScore(new java.math.BigDecimal("66.67"));
        stats.setPostCount(3);
        stats.setScoredPostCount(2);
        stats.setQualityScore(new java.math.BigDecimal("85.00"));
        stats.setGradeComponents(List.of(new com.aicourse.assessment.model.GradeComponentDetailVO(
                "DISCUSSION", "讨论质量", 20, new java.math.BigDecimal("85.00"),
                new java.math.BigDecimal("17.00"), true, "discussion_quality")));
        when(discussionService.studentStats(1L, 4L)).thenReturn(stats);

        mockMvc.perform(get("/discussion/course/1/my-stats").with(withUser(4L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.participationScore").value(66.67))
                .andExpect(jsonPath("$.data.qualityScore").value(85.00))
                .andExpect(jsonPath("$.data.gradeComponents[0].source").value("discussion_quality"));
        verify(discussionService).studentStats(1L, 4L);
    }

    @Test
    @DisplayName("GET /discussion/course/{id}/my-stats - 教师不可读学生本人视角 403")
    void myStats_teacher_403() throws Exception {
        mockMvc.perform(get("/discussion/course/1/my-stats").with(withUser(9L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(discussionService, never()).studentStats(anyLong(), anyLong());
    }
}
