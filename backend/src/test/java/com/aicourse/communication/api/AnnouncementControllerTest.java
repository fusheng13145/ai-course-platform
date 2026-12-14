package com.aicourse.communication.api;

import com.aicourse.communication.model.NoticeVOs;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.communication.model.Announcement;
import com.aicourse.shared.security.AdminClassAccessControl;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.TeachingClassAccessControl;
import com.aicourse.communication.domain.AnnouncementService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 公告控制器切片测试（2026-11-07 全量实现批）。
 *
 * <p>钉三类契约：管理员全量列表（/announcements/admin/all）的状态码与分页透传；
 * 发布的鉴权面（ADMIN 放行 / 匿名 401 / STUDENT 403）；发布动作确实委托 service。</p>
 */
@WebMvcTest(AnnouncementController.class)
class AnnouncementControllerTest extends ControllerTestBase {

    @MockitoBean
    private AnnouncementService announcementService;

    @MockitoBean
    private CourseAccessControl courseAccessControl;

    @MockitoBean
    private TeachingClassAccessControl teachingClassAccessControl;

    @MockitoBean
    private AdminClassAccessControl adminClassAccessControl;

    @Test
    @DisplayName("GET /announcements/{id}/read-stats - 发布人 200，回执计数与未读名单透传")
    void readStats_publisher_returns_counts() throws Exception {
        Announcement row = new Announcement();
        row.setId(100L);
        row.setCourseId(3L);
        row.setPublisherId(9L);
        when(announcementService.getById(100L)).thenReturn(row);
        com.aicourse.communication.model.NoticeVOs.AnnouncementReadStatsVO stats =
                new com.aicourse.communication.model.NoticeVOs.AnnouncementReadStatsVO();
        stats.setAnnouncementId(100L);
        stats.setAudienceCount(4);
        stats.setReadCount(1);
        stats.setUnreadCount(3);
        stats.setUnreadUsers(List.of(
                com.aicourse.communication.model.NoticeVOs.AnnouncementReaderVO.of(2L, "李四", null)));
        when(announcementService.readStats(100L)).thenReturn(stats);

        mockMvc.perform(get("/announcements/100/read-stats").with(withUser(9L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.audienceCount").value(4))
                .andExpect(jsonPath("$.data.readCount").value(1))
                .andExpect(jsonPath("$.data.unreadUsers[0].name").value("李四"));
    }

    @Test
    @DisplayName("GET /announcements/{id}/read-stats - 非发布人教师 403，学生 403")
    void readStats_nonPublisher_forbidden() throws Exception {
        Announcement row = new Announcement();
        row.setId(100L);
        row.setPublisherId(9L);
        when(announcementService.getById(100L)).thenReturn(row);

        mockMvc.perform(get("/announcements/100/read-stats").with(withUser(2L, "TEACHER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/announcements/100/read-stats").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
        verify(announcementService, never()).readStats(any());
    }

    @Test
    @DisplayName("GET /announcements/{id} - ADMIN 可跨受众读详情（治理面）")
    void detail_adminBypassesAudienceScope() throws Exception {
        Announcement row = new Announcement();
        row.setId(100L);
        row.setTitle("全校治理公告");
        row.setCourseId(3L);
        when(announcementService.getById(100L)).thenReturn(row);

        mockMvc.perform(get("/announcements/100").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("全校治理公告"));

        verify(announcementService, never()).getVisible(any(), any());
    }

    @Test
    @DisplayName("GET /announcements/admin/all - ADMIN 200，分页透传")
    void listAll_admin_returns_200() throws Exception {
        Page<Announcement> page = new Page<>(1, 10);
        Announcement row = new Announcement();
        row.setId(100L);
        row.setTitle("开学通知");
        row.setCourseId(3L);
        page.setRecords(List.of(row));
        page.setTotal(1);
        when(announcementService.page(any(), any())).thenReturn(page);

        mockMvc.perform(get("/announcements/admin/all").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.records[0].title").value("开学通知"));
        verify(announcementService).page(any(), any());
    }

    @Test
    @DisplayName("GET /announcements/admin/all - STUDENT 403（管理端治理面）")
    void listAll_student_forbidden_403() throws Exception {
        mockMvc.perform(get("/announcements/admin/all").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
        verify(announcementService, never()).page(any(), any());
    }

    @Test
    @DisplayName("POST /announcements - ADMIN 发课程公告 200 并委托 service（publish 参数透传）")
    void publish_admin_courseTarget_200() throws Exception {
        Announcement published = new Announcement();
        published.setId(100L);
        published.setTitle("开学通知");
        published.setCourseId(3L);
        published.setPublisherRole(Announcement.ROLE_TEACHER);
        when(announcementService.publish(eq(3L), eq(null), eq(null), eq("开学通知"),
                eq("下周开课"), eq(1L), any(), eq(null), eq(false), any(), eq(null), eq(null)))
                .thenReturn(published);

        mockMvc.perform(post("/announcements").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":3,\"title\":\"开学通知\",\"content\":\"下周开课\"}")
                        .with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(100));
        verify(announcementService).publish(eq(3L), eq(null), eq(null), eq("开学通知"),
                eq("下周开课"), eq(1L), any(), eq(null), eq(false), any(), eq(null), eq(null));
    }

    @Test
    @DisplayName("POST /announcements - STUDENT 403（角色门）")
    void publish_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/announcements").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":3,\"title\":\"t\",\"content\":\"c\"}")
                        .with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
        verify(announcementService, never()).publish(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("GET /announcements - 未认证 401")
    void list_unauthorized_401() throws Exception {
        mockMvc.perform(get("/announcements")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PUT /announcements/{id} - 管理员编辑标题正文，委托 service")
    void update_admin_200() throws Exception {
        Announcement row = new Announcement();
        row.setId(100L);
        row.setPublisherId(2L);
        row.setTitle("新标题");
        when(announcementService.getById(100L)).thenReturn(row);
        when(announcementService.updateContent(100L, "新标题", "新正文", 1L, null, null, null))
                .thenReturn(row);

        mockMvc.perform(put("/announcements/100").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"新标题\",\"content\":\"新正文\"}")
                        .with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("新标题"));
        verify(announcementService).updateContent(100L, "新标题", "新正文", 1L, null, null, null);
    }

    @Test
    @DisplayName("POST /announcements/{id}/withdraw - 非发布人 403，发布人 200")
    void withdraw_acl() throws Exception {
        Announcement row = new Announcement();
        row.setId(100L);
        row.setPublisherId(2L);
        row.setStatus(Announcement.STATUS_WITHDRAWN);
        when(announcementService.getById(100L)).thenReturn(row);

        mockMvc.perform(post("/announcements/100/withdraw").with(withUser(9L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(announcementService, never()).withdraw(any(), any());

        when(announcementService.withdraw(100L, 2L)).thenReturn(row);
        mockMvc.perform(post("/announcements/100/withdraw").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
    }

    @Test
    @DisplayName("POST /announcements - 定时发布走 9 参重载")
    void publish_scheduled_delegates() throws Exception {
        Announcement scheduled = new Announcement();
        scheduled.setId(101L);
        scheduled.setStatus(Announcement.STATUS_SCHEDULED);
        when(announcementService.publish(eq(3L), eq(null), eq(null), eq("定时"), eq("正文"),
                eq(1L), any(), eq(LocalDateTime.of(2026, 12, 1, 10, 0)), eq(true), any(), eq(null), eq(null)))
                .thenReturn(scheduled);

        mockMvc.perform(post("/announcements").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":3,\"title\":\"定时\",\"content\":\"正文\","
                                + "\"publishAt\":\"2026-12-01T10:00:00\",\"pinned\":true}")
                        .with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SCHEDULED"));
    }

    @Test
    @DisplayName("POST /announcements - 带附件走 11 参重载，返回附件列表")
    void publish_withAttachments_delegates() throws Exception {
        Announcement published = new Announcement();
        published.setId(102L);
        published.setTitle("带附件");
        when(announcementService.publish(eq(3L), eq(null), eq(null), eq("带附件"), eq("正文"),
                eq(1L), any(), eq(null), eq(false), any(), eq(null), eq(null)))
                .thenReturn(published);
        when(announcementService.listAttachments(102L)).thenReturn(List.of());

        mockMvc.perform(post("/announcements").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":3,\"title\":\"带附件\",\"content\":\"正文\","
                                + "\"attachments\":[{\"fileName\":\"a.pdf\","
                                + "\"fileUrl\":\"/uploads/a.pdf\",\"fileSize\":10}]}")
                        .with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(102));
        verify(announcementService).publish(eq(3L), eq(null), eq(null), eq("带附件"), eq("正文"),
                eq(1L), any(), eq(null), eq(false), any(), eq(null), eq(null));
    }

    @Test
    @DisplayName("POST /announcements/{id}/remind-unread - 非发布人 403，发布人 200 并返回提醒计数")
    void remindUnread_acl() throws Exception {
        Announcement row = new Announcement();
        row.setId(100L);
        row.setPublisherId(2L);
        row.setStatus(Announcement.STATUS_PUBLISHED);
        when(announcementService.getById(100L)).thenReturn(row);

        mockMvc.perform(post("/announcements/100/remind-unread").with(withUser(9L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(announcementService, never()).remindUnread(any());

        com.aicourse.communication.model.NoticeVOs.AnnouncementRemindResultVO result =
                new com.aicourse.communication.model.NoticeVOs.AnnouncementRemindResultVO();
        result.setAnnouncementId(100L);
        result.setUnreadCount(3);
        result.setNotifiedCount(2);
        result.setAlreadyReminded(false);
        when(announcementService.remindUnread(100L)).thenReturn(result);

        mockMvc.perform(post("/announcements/100/remind-unread").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.notifiedCount").value(2))
                .andExpect(jsonPath("$.data.alreadyReminded").value(false));
    }

    @Test
    @DisplayName("POST /announcements/{id}/read - 受众标记已读，委托 service")
    void markRead_audience_200() throws Exception {
        Announcement row = new Announcement();
        row.setId(100L);
        row.setCourseId(3L);
        when(announcementService.getVisible(100L, 2L)).thenReturn(row);

        mockMvc.perform(post("/announcements/100/read").with(withUser(2L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(announcementService).markRead(100L, 2L);
    }
}

