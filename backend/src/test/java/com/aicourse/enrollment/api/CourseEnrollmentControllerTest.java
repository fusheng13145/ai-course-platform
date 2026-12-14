package com.aicourse.enrollment.api;
import com.aicourse.identity.domain.UserService;
import com.aicourse.identity.model.User;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.enrollment.api.CourseEnrollmentController;
import com.aicourse.course.model.Course;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.shared.security.TeachingClassAccessControl;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.mockito.ArgumentCaptor;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
/**
 * CourseEnrollmentController 接口测试（升级版）。
 * 原生成器弱断言（status != 401 && status != 403）已全部替换为真实业务断言：
 * 对依赖的 CourseEnrollmentService 方法打桩返回合理业务对象，断言 200/code=200，
 * 并校验关键字段透传、verify 路由委托。
 * enroll/unenroll 业务逻辑已下沉至服务层（enroll/enrollStudent/unenroll 事务化方法）。
 * 仅 approve/reject 带 @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")，新增 STUDENT 越权 403 测试。
 */
@WebMvcTest(CourseEnrollmentController.class)
// 3E-05D：引入真实用例层（院系收口 / 关键字学生ID集 / 审核状态机已在 application 层）
@org.springframework.context.annotation.Import(
        com.aicourse.application.enrollment.CourseEnrollmentApplicationService.class)
class CourseEnrollmentControllerTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService enrollmentService;

    @MockitoBean
    private CourseService courseService;

    /** 全量选课列表的 keyword 过滤需要按姓名/用户名解析学生（2026-11-07 全量实现批） */
    @MockitoBean
    private com.aicourse.identity.domain.UserService userService;

    @MockitoBean
    private AdminScopeGuard adminScopeGuard;

    @MockitoBean
    private TeachingClassAccessControl teachingClassAccessControl;

    private Course course(Long id, Long teacherId) {
        Course c = new Course();
        c.setId(id);
        c.setTeacherId(teacherId);
        return c;
    }

    private CourseEnrollment sampleEnrollment(Long id, Long studentId, Long courseId) {
        CourseEnrollment e = new CourseEnrollment();
        e.setId(id);
        e.setStudentId(studentId);
        e.setCourseId(courseId);
        e.setApprovalStatus("PENDING");
        e.setIsActive(true);
        return e;
    }

    @Test
    @DisplayName("POST /enrollments - 返回200且报名记录透传")
    void enroll_authorized_returns_200() throws Exception {
        when(enrollmentService.enroll(eq(1L), eq(1L), isNull())).thenReturn(sampleEnrollment(1L, 1L, 1L));
        mockMvc.perform(post("/enrollments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1}")
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.courseId").value(1))
                .andExpect(jsonPath("$.data.approvalStatus").value("PENDING"));
        verify(enrollmentService).enroll(eq(1L), eq(1L), isNull());
    }

    @Test
    @DisplayName("POST /enrollments - 指定教学班时透传 teachingClassId")
    void enroll_withTeachingClass_passes_id() throws Exception {
        when(enrollmentService.enroll(eq(1L), eq(1L), eq(100L))).thenReturn(sampleEnrollment(1L, 1L, 1L));
        mockMvc.perform(post("/enrollments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"teachingClassId\":100}")
                        .with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(enrollmentService).enroll(1L, 1L, 100L);
    }


    @Test
    @DisplayName("POST /enrollments - 未认证返回401")
    void enroll_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/enrollments").contentType(MediaType.APPLICATION_JSON).content("{\"courseId\":1}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /enrollments/my - 返回200且我的报名分页透传")
    void myEnrollments_authorized_returns_200() throws Exception {
        Page<CourseEnrollment> p = new Page<>(1, 100);
        p.setRecords(List.of(sampleEnrollment(1L, 1L, 1L)));
        p.setTotal(1);
        when(enrollmentService.page(any(), any())).thenReturn(p);
        mockMvc.perform(get("/enrollments/my").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.list").isArray())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(1));
        verify(enrollmentService).page(any(), any());
    }


    @org.junit.jupiter.api.BeforeEach
    void initMybatisMeta() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""),
                CourseEnrollment.class);
    }

    @Test
    @DisplayName("GET /enrollments/my - 仅查询有效且 APPROVED 的选课（WP5）")
    void myEnrollments_filtersApprovedOnly() throws Exception {
        Page<CourseEnrollment> p = new Page<>(1, 100);
        p.setRecords(List.of());
        when(enrollmentService.page(any(), any())).thenReturn(p);

        mockMvc.perform(get("/enrollments/my").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk());

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(enrollmentService).page(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("approval_status"), "我的课程必须过滤审批状态：" + sql);
        assertTrue(sql.contains("is_active"), "我的课程必须过滤有效记录：" + sql);
    }


    @Test
    @DisplayName("GET /enrollments/my - 未认证返回401")
    void myEnrollments_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/enrollments/my"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("DELETE /enrollments/1 - 返回200且退课委托被调用")
    void unenroll_authorized_returns_200() throws Exception {
        mockMvc.perform(delete("/enrollments/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(enrollmentService).unenroll(eq(1L), eq(1L));
    }


    @Test
    @DisplayName("DELETE /enrollments/1 - 未认证返回401")
    void unenroll_unauthorized_returns_401() throws Exception {
        mockMvc.perform(delete("/enrollments/1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /enrollments/1/approve - 返回200且审核通过透传")
    void approve_authorized_returns_200() throws Exception {
        when(enrollmentService.getById(1L)).thenReturn(sampleEnrollment(1L, 1L, 1L));
        when(enrollmentService.updateById(any())).thenReturn(true);
        mockMvc.perform(post("/enrollments/1/approve").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.id").value(1));
        verify(enrollmentService).updateById(any(CourseEnrollment.class));
    }


    @Test
    @DisplayName("POST /enrollments/1/approve - STUDENT 越权返回403")
    void approve_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/enrollments/1/approve").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /enrollments/1/approve - 教师审批其他教师课程的选课返回403")
    void approve_otherTeachersCourse_forbidden_403() throws Exception {
        when(enrollmentService.getById(1L)).thenReturn(sampleEnrollment(1L, 1L, 1L));
        when(courseService.getById(1L)).thenReturn(course(1L, 20L));
        mockMvc.perform(post("/enrollments/1/approve").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(enrollmentService, never()).updateById(any());
    }


    @Test
    @DisplayName("POST /enrollments/1/approve - 未认证返回401")
    void approve_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/enrollments/1/approve"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /enrollments/1/reject - 返回200且审核驳回透传")
    void reject_authorized_returns_200() throws Exception {
        when(enrollmentService.getById(1L)).thenReturn(sampleEnrollment(1L, 1L, 1L));
        when(enrollmentService.updateById(any())).thenReturn(true);
        mockMvc.perform(post("/enrollments/1/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"不符合\"}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.id").value(1));
        verify(enrollmentService).updateById(any(CourseEnrollment.class));
    }


    @Test
    @DisplayName("POST /enrollments/1/reject - STUDENT 越权返回403")
    void reject_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/enrollments/1/reject").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /enrollments/1/reject - 教师驳回其他教师课程的选课返回403")
    void reject_otherTeachersCourse_forbidden_403() throws Exception {
        when(enrollmentService.getById(1L)).thenReturn(sampleEnrollment(1L, 1L, 1L));
        when(courseService.getById(1L)).thenReturn(course(1L, 20L));
        mockMvc.perform(post("/enrollments/1/reject").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"x\"}").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(enrollmentService, never()).updateById(any());
    }


    @Test
    @DisplayName("POST /enrollments/1/reject - 未认证返回401")
    void reject_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/enrollments/1/reject").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /enrollments - 管理员全量分页透传（2026-11-07 全量实现批）")
    void listAll_admin_returns_200() throws Exception {
        Page<CourseEnrollment> p = new Page<>(1, 10);
        p.setRecords(List.of(sampleEnrollment(7026197L, 1L, 4030L)));
        p.setTotal(1);
        when(enrollmentService.page(any(), any())).thenReturn(p);

        mockMvc.perform(get("/enrollments").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(7026197));
        verify(enrollmentService).page(any(), any());
    }

    @Test
    @DisplayName("GET /enrollments - STUDENT 403（管理员治理面）")
    void listAll_student_forbidden_403() throws Exception {
        mockMvc.perform(get("/enrollments").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
        verify(enrollmentService, never()).page(any(), any());
    }

    @Test
    @DisplayName("GET /enrollments?keyword= - 学生姓名过滤走 UserService 解析后入 SQL")
    void listAll_keyword_resolvesStudents() throws Exception {
        when(userService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(List.of(user(2154L)));
        Page<CourseEnrollment> p = new Page<>(1, 10);
        p.setRecords(List.of());
        p.setTotal(0);
        when(enrollmentService.page(any(), any())).thenReturn(p);

        mockMvc.perform(get("/enrollments").param("keyword", "王").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk());
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper<CourseEnrollment>> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(enrollmentService).page(any(), captor.capture());
        // 姓名解析到的学生 ID 必须进入 SQL 条件（而非分页后当页过滤）
        org.assertj.core.api.Assertions.assertThat(captor.getValue().getSqlSegment())
                .contains("IN").contains("student_id");
    }

    @Test
    @DisplayName("GET /enrollments - 院系管理员按本院学生集合过滤")
    void listAll_collegeAdmin_filtersCollegeStudents() throws Exception {
        when(adminScopeGuard.isCollegeAdmin()).thenReturn(true);
        when(adminScopeGuard.currentCollegeUserIds()).thenReturn(List.of(2L));
        Page<CourseEnrollment> p = new Page<>(1, 10);
        p.setRecords(List.of(sampleEnrollment(7026197L, 2L, 4030L)));
        p.setTotal(1);
        when(enrollmentService.page(any(), any())).thenReturn(p);

        mockMvc.perform(get("/enrollments").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        verify(adminScopeGuard).currentCollegeUserIds();
        verify(enrollmentService).page(any(), any());
    }

    @Test
    @DisplayName("GET /enrollments - 院系管理员本院无用户时返回空页，不退化为全校查询")
    void listAll_collegeAdmin_emptyCollege_returnsEmpty() throws Exception {
        when(adminScopeGuard.isCollegeAdmin()).thenReturn(true);
        when(adminScopeGuard.currentCollegeUserIds()).thenReturn(List.of());

        mockMvc.perform(get("/enrollments").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        verify(enrollmentService, never()).page(any(), any());
    }

    private CourseEnrollment sampleEnrollment2(Long id, Long studentId, Long courseId) {
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setId(id);
        enrollment.setStudentId(studentId);
        enrollment.setCourseId(courseId);
        enrollment.setApprovalStatus("APPROVED");
        enrollment.setIsActive(true);
        return enrollment;
    }

    private com.aicourse.identity.model.User user(Long id) {
        com.aicourse.identity.model.User user = new com.aicourse.identity.model.User();
        user.setId(id);
        user.setFullName("王同学");
        user.setUsername("student");
        return user;
    }

}
