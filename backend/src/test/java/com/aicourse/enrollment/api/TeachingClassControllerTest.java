package com.aicourse.enrollment.api;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.identity.model.AdminClass;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.shared.security.TeachingClassAccessControl;
import com.aicourse.enrollment.domain.RosterService;
import com.aicourse.enrollment.domain.TeachingClassInviteService;
import com.aicourse.enrollment.domain.TeachingClassService;
import com.aicourse.enrollment.model.RosterSyncResultVO;
import com.aicourse.enrollment.model.TeachingClassInviteVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * TeachingClassController 鉴权切片测试（V14 / WP4）。
 */
@WebMvcTest(TeachingClassController.class)
class TeachingClassControllerTest extends ControllerTestBase {

    @MockitoBean
    private TeachingClassService teachingClassService;

    @MockitoBean
    private RosterService rosterService;

    @MockitoBean
    private AdminScopeGuard adminScopeGuard;

    @MockitoBean
    private TeachingClassAccessControl teachingClassAccessControl;

    @MockitoBean
    private TeachingClassInviteService teachingClassInviteService;

    @Test
    @DisplayName("未登录访问教学班列表返回 401")
    void anonymousIsUnauthorized() throws Exception {
        mockMvc.perform(get("/teaching-classes/course/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("学生访问教学班列表返回 403")
    void studentIsForbidden() throws Exception {
        mockMvc.perform(withUser(get("/teaching-classes/course/1"), 2L, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("教师可查询课程下的教学班")
    void teacherCanList() throws Exception {
        TeachingClass teachingClass = new TeachingClass();
        teachingClass.setId(30L);
        com.aicourse.course.model.Course course = new com.aicourse.course.model.Course();
        course.setId(1L);
        course.setTeacherId(100L);
        when(teachingClassAccessControl.assertCanViewCourseClasses(eq(1L), any())).thenReturn(course);
        when(teachingClassAccessControl.canViewAllCourseClasses(eq(course), any())).thenReturn(true);
        when(teachingClassService.listByCourse(1L)).thenReturn(List.of(teachingClass));

        mockMvc.perform(withUser(get("/teaching-classes/course/1"), 100L, "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value(30));
    }

    @Test
    @DisplayName("管理员可代建教学班")
    void adminCanCreate() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(1L);
        TeachingClass teachingClass = new TeachingClass();
        teachingClass.setId(30L);
        when(teachingClassService.create(anyLong(), anyLong(), any(), any(), any(), any()))
                .thenReturn(teachingClass);

        mockMvc.perform(withUser(post("/teaching-classes")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"courseId\":1}"), 1L, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(30));
    }

    @Test
    @DisplayName("教师创建教学班返回 200")
    void teacherCanCreate() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(100L);
        TeachingClass teachingClass = new TeachingClass();
        teachingClass.setId(30L);
        when(teachingClassService.create(anyLong(), anyLong(), any(), any(), any(), any()))
                .thenReturn(teachingClass);

        mockMvc.perform(withUser(post("/teaching-classes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"name\":\"一班\"}"), 100L, "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(30));
    }

    @Test
    @DisplayName("教师读取名单走服务层 ACL")
    void teacherCanReadMembers() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(100L);
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setId(7L);
        when(teachingClassService.listMembers(30L, 100L)).thenReturn(List.of(enrollment));

        mockMvc.perform(withUser(get("/teaching-classes/30/members"), 100L, "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(7));
    }

    @Test
    @DisplayName("WP5：教师按行政班导入名单返回 added/removed/skipped")
    void teacherCanImportRoster() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(100L);
        RosterSyncResultVO result = new RosterSyncResultVO();
        result.setAdded(3);
        result.setRemoved(0);
        result.setSkipped(1);
        when(rosterService.importFromAdminClass(30L, 5L, 100L)).thenReturn(result);

        mockMvc.perform(withUser(post("/teaching-classes/30/roster/import?adminClassId=5"), 100L, "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.added").value(3))
                .andExpect(jsonPath("$.data.skipped").value(1));
    }

    @Test
    @DisplayName("WP5：学生不能导入名单（写操作仅教师角色）")
    void studentCannotImportRoster() throws Exception {
        mockMvc.perform(withUser(post("/teaching-classes/30/roster/import?adminClassId=5"), 2L, "STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("WP5：重同步返回 added/removed/skipped")
    void teacherCanResyncRoster() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(100L);
        RosterSyncResultVO result = new RosterSyncResultVO();
        result.setAdded(2);
        result.setRemoved(1);
        result.setSkipped(4);
        when(rosterService.resync(30L, null, 100L)).thenReturn(result);

        mockMvc.perform(withUser(post("/teaching-classes/30/roster/resync"), 100L, "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.added").value(2))
                .andExpect(jsonPath("$.data.removed").value(1))
                .andExpect(jsonPath("$.data.skipped").value(4));
    }

    @Test
    @DisplayName("WP5：管理员读取行政班来源走服务层治理只读口径")
    void adminCanReadSources() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(1L);
        when(rosterService.listSources(30L, 1L)).thenReturn(List.of());

        mockMvc.perform(withUser(get("/teaching-classes/30/admin-classes"), 1L, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test
    @DisplayName("WP5：教师读取行政班候选，供名单面板选班")
    void teacherCanReadRosterCandidates() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(100L);
        AdminClass candidate = new AdminClass();
        candidate.setId(5L);
        candidate.setName("计算机2201班");
        candidate.setCode("CS2201");
        when(rosterService.listCandidates(30L, 100L)).thenReturn(List.of(candidate));

        mockMvc.perform(withUser(get("/teaching-classes/30/roster/candidates"), 100L, "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(5))
                .andExpect(jsonPath("$.data[0].code").value("CS2201"));
    }

    @Test
    @DisplayName("教师读取邀请码返回 code 与有效期")
    void teacherCanReadInvite() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(100L);
        TeachingClassInviteVO invite = new TeachingClassInviteVO();
        invite.setTeachingClassId(30L);
        invite.setInviteCode("ABCDEFGHIJ");
        when(teachingClassInviteService.get(30L, 100L)).thenReturn(invite);

        mockMvc.perform(withUser(get("/teaching-classes/30/invite"), 100L, "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inviteCode").value("ABCDEFGHIJ"));
    }

    @Test
    @DisplayName("教师生成邀请码默认 7 天")
    void teacherCanGenerateInvite() throws Exception {
        when(adminScopeGuard.currentUserId()).thenReturn(100L);
        TeachingClassInviteVO invite = new TeachingClassInviteVO();
        invite.setInviteCode("ABCDEFGHIJ");
        when(teachingClassInviteService.generate(30L, 100L, 7)).thenReturn(invite);

        mockMvc.perform(withUser(post("/teaching-classes/30/invite"), 100L, "TEACHER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inviteCode").value("ABCDEFGHIJ"));
    }

    @Test
    @DisplayName("学生不能生成邀请码")
    void studentCannotGenerateInvite() throws Exception {
        mockMvc.perform(withUser(post("/teaching-classes/30/invite"), 2L, "STUDENT"))
                .andExpect(status().isForbidden());
    }
}
