package com.aicourse.course.api;
import com.aicourse.course.domain.CourseApprovalService;
import com.aicourse.testsupport.ControllerTestBase;
import com.aicourse.course.api.CourseController;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseApprovalRecord;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.identity.model.User;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.shared.security.AdminScopeGuard;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * CourseController 接口测试（升级版：真实业务断言）。
 * 对每个 endpoint 打桩 service 并断言 PagedResponse / 实体字段透传，verify 确认路由正确委托。
 */
@WebMvcTest(CourseController.class)
// 3E-04B：引入真实用例层，让既有 service/守卫打桩与 verify 继续作用于真实编排
@Import({AdminScopeGuard.class,com.aicourse.course.application.CourseApplicationService.class})
class CourseControllerTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.course.domain.CourseService courseService;
    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService enrollmentService;
    @MockitoBean
    private com.aicourse.course.domain.CourseApprovalService courseApprovalService;
    @MockitoBean
    private com.aicourse.course.domain.CourseDefinitionService courseDefinitionService;
    @MockitoBean
    private com.aicourse.course.domain.CourseCollaborationService courseCollaborationService;
    @MockitoBean
    private UserService userService;

    @BeforeEach
    void registerEntityMetadata() {
        // LambdaQueryWrapper 的 select 会立即解析列名，@WebMvcTest 切片需先注册实体元数据
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Course.class);
    }

    private Page<Course> coursePageWith(Long id) {
        Course c = new Course();
        c.setId(id);
        Page<Course> p = new Page<>();
        p.setRecords(List.of(c));
        p.setTotal(1L);
        return p;
    }

    private Page<CourseEnrollment> enrollmentPageWith(Long id) {
        CourseEnrollment e = new CourseEnrollment();
        e.setId(id);
        Page<CourseEnrollment> p = new Page<>();
        p.setRecords(List.of(e));
        p.setTotal(1L);
        return p;
    }

    @Test
    @DisplayName("GET /courses - 分页查询课程返回200，列表与总数透传")
    void list_authorized_passes_security() throws Exception {
        when(courseService.page(any(), any())).thenReturn(coursePageWith(1L));
        mockMvc.perform(get("/courses?page=1&size=1&keyword=test&status=test").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list").isArray())
                .andExpect(jsonPath("$.data.list[0].id").value(1))
                .andExpect(jsonPath("$.data.total").value(1));
        verify(courseService).page(any(), any());
    }

    @Test
    @DisplayName("GET /courses?page=1&size=1&keyword=test&status=test - 未认证返回401")
    void list_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/courses?page=1&size=1&keyword=test&status=test"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /courses/1 - 查询课程详情返回200，ID透传")
    void getById_authorized_passes_security() throws Exception {
        Course course = new Course();
        course.setId(1L);
        when(courseService.getById(eq(1L))).thenReturn(course);
        mockMvc.perform(get("/courses/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(courseService).getById(eq(1L));
    }

    @Test
    @DisplayName("GET /courses/1 - 未认证返回401")
    void getById_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/courses/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /courses - 教师创建课程返回200，teacherId透传")
    void create_authorized_passes_security() throws Exception {
        Course created = new Course();
        created.setId(1L);
        created.setTeacherId(1L);
        when(courseService.createCourse(any(), eq(1L))).thenReturn(created);
        mockMvc.perform(post("/courses").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.teacherId").value(1));
        verify(courseService).createCourse(any(), eq(1L));
        verify(courseApprovalService).applyOwnerCollege(any(), eq(1L));
        verify(courseApprovalService).recordSubmission(eq(1L), eq(1L));
    }

    @Test
    @DisplayName("POST /courses - 未认证返回401")
    void create_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/courses").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /courses - STUDENT角色返回403")
    void create_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/courses").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PUT /courses/1 - 教师更新课程返回200，ID透传")
    void update_authorized_passes_security() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(1L);
        when(courseService.updateCourse(eq(1L), any(), eq(1L), anyBoolean())).thenReturn(course);
        mockMvc.perform(put("/courses/1").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(courseService).updateCourse(eq(1L), any(), eq(1L), anyBoolean());
    }

    @Test
    @DisplayName("PUT /courses/1 - 未认证返回401")
    void update_unauthorized_returns_401() throws Exception {
        mockMvc.perform(put("/courses/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PUT /courses/1 - STUDENT角色返回403")
    void update_student_forbidden_403() throws Exception {
        mockMvc.perform(put("/courses/1").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /courses/1 - 教师删除课程返回200")
    void delete_authorized_passes_security() throws Exception {
        mockMvc.perform(delete("/courses/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(courseService).deleteCourseById(eq(1L));
    }

    @Test
    @DisplayName("DELETE /courses/1 - 未认证返回401")
    void delete_unauthorized_returns_401() throws Exception {
        mockMvc.perform(delete("/courses/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("DELETE /courses/1 - STUDENT角色返回403")
    void delete_student_forbidden_403() throws Exception {
        mockMvc.perform(delete("/courses/1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /courses/1 - 教师删除其他教师课程返回403")
    void delete_otherTeachersCourse_forbidden_403() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(20L);
        when(courseService.getById(eq(1L))).thenReturn(course);
        mockMvc.perform(delete("/courses/1").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(courseService, never()).deleteCourseById(anyLong());
    }

    @Test
    @DisplayName("POST /courses/1/approve - 管理员审批返回200，ID透传")
    void approve_authorized_passes_security() throws Exception {
        Course course = new Course();
        course.setId(1L);
        when(courseApprovalService.approve(eq(1L), eq(1L))).thenReturn(course);
        mockMvc.perform(post("/courses/1/approve").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(courseApprovalService).approve(eq(1L), eq(1L));
    }

    @Test
    @DisplayName("POST /courses/1/approve - 未认证返回401")
    void approve_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/courses/1/approve"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /courses/1/approve - STUDENT角色返回403")
    void approve_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/courses/1/approve").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PATCH /courses/1/toggle - 教师切换状态返回200，ID透传")
    void toggle_authorized_passes_security() throws Exception {
        Course course = new Course();
        course.setId(1L);
        when(courseService.toggleCourseStatus(eq(1L))).thenReturn(course);
        mockMvc.perform(patch("/courses/1/toggle").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(courseService).toggleCourseStatus(eq(1L));
    }

    @Test
    @DisplayName("PATCH /courses/1/toggle - 未认证返回401")
    void toggle_unauthorized_returns_401() throws Exception {
        mockMvc.perform(patch("/courses/1/toggle"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PATCH /courses/1/toggle - STUDENT角色返回403")
    void toggle_student_forbidden_403() throws Exception {
        mockMvc.perform(patch("/courses/1/toggle").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PATCH /courses/1/toggle - 教师切换其他教师课程状态返回403")
    void toggle_otherTeachersCourse_forbidden_403() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(20L);
        when(courseService.getById(eq(1L))).thenReturn(course);
        mockMvc.perform(patch("/courses/1/toggle").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(courseService, never()).toggleCourseStatus(anyLong());
    }

    @Test
    @DisplayName("POST /courses/1/reject - 管理员驳回返回200，ID透传")
    void reject_authorized_passes_security() throws Exception {
        Course course = new Course();
        course.setId(1L);
        when(courseApprovalService.reject(eq(1L), eq(1L), any())).thenReturn(course);
        mockMvc.perform(post("/courses/1/reject").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(courseApprovalService).reject(eq(1L), eq(1L), any());
    }

    @Test
    @DisplayName("POST /courses/1/reject - 未认证返回401")
    void reject_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/courses/1/reject").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /courses/1/reject - STUDENT角色返回403")
    void reject_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/courses/1/reject").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /courses/enrolled - 查询已报名课程返回200，列表透传")
    void enrolledCourses_authorized_passes_security() throws Exception {
        when(enrollmentService.page(any(), any())).thenReturn(enrollmentPageWith(1L));
        mockMvc.perform(get("/courses/enrolled?page=1&size=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list").isArray())
                .andExpect(jsonPath("$.data.list[0].id").value(1));
        verify(enrollmentService).page(any(), any());
    }

    @Test
    @DisplayName("GET /courses/enrolled?page=1&size=1 - 未认证返回401")
    void enrolledCourses_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/courses/enrolled?page=1&size=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /courses/my - 教师查询我的课程返回200，列表透传")
    void myCourses_authorized_passes_security() throws Exception {
        when(courseService.page(any(), any())).thenReturn(coursePageWith(1L));
        mockMvc.perform(get("/courses/my?page=1&size=1").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list").isArray())
                .andExpect(jsonPath("$.data.list[0].id").value(1));
        verify(courseService).page(any(), any());
    }

    @Test
    @DisplayName("GET /courses/my?page=1&size=1 - 未认证返回401")
    void myCourses_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/courses/my?page=1&size=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /courses/my - STUDENT角色返回403")
    void myCourses_student_forbidden_403() throws Exception {
        mockMvc.perform(get("/courses/my?page=1&size=1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /courses/1/students - 查询课程学生返回200，列表透传")
    void students_authorized_passes_security() throws Exception {
        when(enrollmentService.page(any(), any())).thenReturn(enrollmentPageWith(1L));
        mockMvc.perform(get("/courses/1/students?page=1&size=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list").isArray())
                .andExpect(jsonPath("$.data.list[0].id").value(1));
        verify(enrollmentService).page(any(), any());
    }

    @Test
    @DisplayName("GET /courses/1/students?page=1&size=1 - 未认证返回401")
    void students_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/courses/1/students?page=1&size=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /courses/1/students - 教师查看其他教师课程学生列表返回403")
    void students_otherTeachersCourse_forbidden_403() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(20L);
        when(courseService.getById(eq(1L))).thenReturn(course);
        mockMvc.perform(get("/courses/1/students?page=1&size=1").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(enrollmentService, never()).page(any(), any());
    }

    @Test
    @DisplayName("GET /courses/1/stats - 查询课程统计返回200，字段透传")
    void getStats_authorized_passes_security() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setName("数学");
        course.setStatus("ACTIVE");
        course.setApprovalStatus("APPROVED");
        when(courseService.getById(eq(1L))).thenReturn(course);
        mockMvc.perform(get("/courses/1/stats").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.courseName").value("数学"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
        verify(courseService).getById(eq(1L));
    }

    @Test
    @DisplayName("GET /courses/1/stats - 未认证返回401")
    void getStats_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/courses/1/stats"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /courses/1/stats - 教师查看其他教师课程统计返回403")
    void getStats_otherTeachersCourse_forbidden_403() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(20L);
        when(courseService.getById(eq(1L))).thenReturn(course);
        mockMvc.perform(get("/courses/1/stats").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    // ── WP2：院系管理员课程边界（学院归属按授课教师推导） ──

    private com.aicourse.identity.model.User user(Long id, Long collegeId, String role) {
        com.aicourse.identity.model.User u = new com.aicourse.identity.model.User();
        u.setId(id);
        u.setCollegeId(collegeId);
        u.setRole(role);
        return u;
    }

    private Course course(Long id, Long teacherId) {
        Course c = new Course();
        c.setId(id);
        c.setTeacherId(teacherId);
        return c;
    }

    @Test
    @DisplayName("GET /courses/1 - 院系管理员访问本院教师课程 200")
    void getById_collegeAdmin_sameCollege_200() throws Exception {
        when(userService.getById(3L)).thenReturn(user(3L, 10L, "ADMIN"));
        when(courseService.getById(1L)).thenReturn(course(1L, 20L));
        when(userService.getById(20L)).thenReturn(user(20L, 10L, "TEACHER"));

        mockMvc.perform(get("/courses/1").with(withCollegeAdmin(3L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
    }

    @Test
    @DisplayName("GET /courses/1 - 院系管理员访问他院教师课程 403")
    void getById_collegeAdmin_otherCollege_403() throws Exception {
        when(userService.getById(3L)).thenReturn(user(3L, 10L, "ADMIN"));
        when(courseService.getById(1L)).thenReturn(course(1L, 20L));
        when(userService.getById(20L)).thenReturn(user(20L, 11L, "TEACHER"));

        mockMvc.perform(get("/courses/1").with(withCollegeAdmin(3L)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("POST /courses/1/approve - 院系管理员审批他院课程 403")
    void approve_collegeAdmin_otherCollege_403() throws Exception {
        when(userService.getById(3L)).thenReturn(user(3L, 10L, "ADMIN"));
        when(courseService.getById(1L)).thenReturn(course(1L, 20L));
        when(userService.getById(20L)).thenReturn(user(20L, 11L, "TEACHER"));

        mockMvc.perform(post("/courses/1/approve").with(withCollegeAdmin(3L)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(courseApprovalService, never()).approve(anyLong(), anyLong());
    }

    @Test
    @DisplayName("GET /courses - 院系管理员列表按本院课程学院过滤")
    void list_collegeAdmin_filtersByCollege() throws Exception {
        when(userService.getById(3L)).thenReturn(user(3L, 10L, "ADMIN"));
        when(courseService.page(any(), any())).thenReturn(coursePageWith(2L));

        mockMvc.perform(get("/courses?page=1&size=10").with(withCollegeAdmin(3L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list[0].id").value(2));
        verify(courseService).page(any(), any());
    }

    @Test
    @DisplayName("GET /courses?collegeId=11 - 院系管理员请求他院课程 403")
    void list_collegeAdmin_otherCollege_403() throws Exception {
        when(userService.getById(3L)).thenReturn(user(3L, 10L, "ADMIN"));

        mockMvc.perform(get("/courses?collegeId=11").with(withCollegeAdmin(3L)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(courseService, never()).page(any(), any());
    }

    @Test
    @DisplayName("GET /courses?approvalStatus=PENDING - 审批队列返回200")
    void list_approvalQueue_200() throws Exception {
        when(courseService.page(any(), any())).thenReturn(coursePageWith(3L));

        mockMvc.perform(get("/courses?approvalStatus=PENDING").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list[0].id").value(3));
        verify(courseService).page(any(), any());
    }

    @Test
    @DisplayName("POST /courses/1/approve - 院系管理员审批本院课程成功并落审批人")
    void approve_collegeAdmin_sameCollege_200() throws Exception {
        when(userService.getById(3L)).thenReturn(user(3L, 10L, "ADMIN"));
        Course course = course(1L, 20L);
        course.setCollegeId(10L);
        when(courseService.getById(1L)).thenReturn(course);
        when(courseApprovalService.approve(eq(1L), eq(3L))).thenReturn(course);

        mockMvc.perform(post("/courses/1/approve").with(withCollegeAdmin(3L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(courseApprovalService).approve(eq(1L), eq(3L));
    }

    @Test
    @DisplayName("POST /courses/1/resubmit - 教师重提本人被驳回课程 200")
    void resubmit_owner_200() throws Exception {
        Course course = course(1L, 1L);
        course.setApprovalStatus("PENDING");
        when(courseService.getById(1L)).thenReturn(course);
        when(courseApprovalService.resubmit(eq(1L), eq(1L))).thenReturn(course);

        mockMvc.perform(post("/courses/1/resubmit").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(courseApprovalService).resubmit(eq(1L), eq(1L));
    }

    @Test
    @DisplayName("POST /courses/1/resubmit - 教师重提他人课程 403")
    void resubmit_otherTeacherCourse_403() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 20L));

        mockMvc.perform(post("/courses/1/resubmit").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(courseApprovalService, never()).resubmit(anyLong(), anyLong());
    }

    @Test
    @DisplayName("GET /courses/1/approval-records - 教师查看本人课程审批流水 200")
    void approvalRecords_owner_200() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 1L));
        CourseApprovalRecord record = new CourseApprovalRecord();
        record.setId(10L);
        record.setCourseId(1L);
        record.setAction("SUBMIT");
        when(courseApprovalService.listByCourse(1L)).thenReturn(List.of(record));

        mockMvc.perform(get("/courses/1/approval-records").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].action").value("SUBMIT"));
        verify(courseApprovalService).listByCourse(1L);
    }

    // ==================== 入参收实体加固（批次 3B-3） ====================

    @Test
    @DisplayName("POST /courses - 注入 id/审批字段/学期快照一律忽略（审批只能走审批端点）")
    void create_ignoresInjectedApprovalFields() throws Exception {
        when(courseService.createCourse(any(Course.class), eq(1L))).thenReturn(course(1L, 1L));

        mockMvc.perform(post("/courses").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":777,\"approvalStatus\":\"APPROVED\",\"approvedBy\":999,"
                                + "\"approvalTime\":\"2026-01-01T00:00:00\",\"completedAt\":\"2026-01-01T00:00:00\","
                                + "\"semester\":\"2026春\",\"year\":2025,\"code\":\"CS101\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        ArgumentCaptor<Course> captor = ArgumentCaptor.forClass(Course.class);
        verify(courseService).createCourse(captor.capture(), eq(1L));
        Course created = captor.getValue();
        assertNull(created.getId(), "主键由数据库生成");
        assertNull(created.getApprovalStatus(), "审批状态由 service 强制 PENDING");
        assertNull(created.getApprovedBy());
        assertNull(created.getApprovalTime());
        assertNull(created.getCompletedAt(), "结课归档时间只能由结课端点写入");
        assertNull(created.getSemester(), "学期名由 service 按 semesterId 回填");
        assertNull(created.getYear(), "学年由服务端解析");
        assertEquals("CS101", created.getCode(), "旧建课入口的课程字段保留");
    }

    @Test
    @DisplayName("PUT /courses/1 - 注入审批字段被丢弃")
    void update_ignoresInjectedApprovalFields() throws Exception {
        when(courseService.updateCourse(eq(1L), any(Course.class), eq(1L), anyBoolean())).thenReturn(course(1L, 1L));

        mockMvc.perform(put("/courses/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approvalStatus\":\"APPROVED\",\"approvedBy\":999,\"semester\":\"2026春\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk());

        ArgumentCaptor<Course> captor = ArgumentCaptor.forClass(Course.class);
        verify(courseService).updateCourse(eq(1L), captor.capture(), eq(1L), eq(false));
        assertNull(captor.getValue().getApprovalStatus());
        assertNull(captor.getValue().getApprovedBy());
        assertNull(captor.getValue().getSemester());
    }

    // ==================== V80 / SC-09：课程协作者与负责人移交 ====================

    @Test
    @DisplayName("GET /courses/1/collaborators - 负责人查询协作者列表，字段透传")
    void collaborators_ownerLists() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 2L));
        com.aicourse.course.model.CourseCollaborator row = new com.aicourse.course.model.CourseCollaborator();
        row.setId(5L);
        row.setCourseId(1L);
        row.setUserId(8L);
        row.setGrantedBy(2L);
        when(courseCollaborationService.listCollaborators(1L)).thenReturn(List.of(row));

        mockMvc.perform(get("/courses/1/collaborators").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(5))
                .andExpect(jsonPath("$.data[0].userId").value(8));
    }

    @Test
    @DisplayName("POST /courses/1/collaborators - 负责人添加协作者，委托服务并回显")
    void addCollaborator_ownerAdds() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 2L));
        com.aicourse.course.model.CourseCollaborator row = new com.aicourse.course.model.CourseCollaborator();
        row.setId(6L);
        row.setCourseId(1L);
        row.setUserId(8L);
        row.setGrantedBy(2L);
        when(courseCollaborationService.addCollaborator(1L, 8L, 2L)).thenReturn(row);

        mockMvc.perform(post("/courses/1/collaborators").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":8}").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(8));
        verify(courseCollaborationService).addCollaborator(1L, 8L, 2L);
    }

    @Test
    @DisplayName("POST /courses/1/collaborators - 缺少 userId 被参数校验拒绝（400）")
    void addCollaborator_missingUserId_badRequest() throws Exception {
        mockMvc.perform(post("/courses/1/collaborators").contentType(MediaType.APPLICATION_JSON)
                        .content("{}").with(withUser(2L, "TEACHER")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(courseCollaborationService);
    }

    @Test
    @DisplayName("POST /courses/1/collaborators - 非负责人 403，不触碰协作者服务")
    void addCollaborator_nonOwner_forbidden() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 2L));

        mockMvc.perform(post("/courses/1/collaborators").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":8}").with(withUser(9L, "TEACHER")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(courseCollaborationService);
    }

    @Test
    @DisplayName("DELETE /courses/1/collaborators/8 - 负责人移除协作者")
    void removeCollaborator_ownerRemoves() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 2L));

        mockMvc.perform(delete("/courses/1/collaborators/8").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk());
        verify(courseCollaborationService).removeCollaborator(1L, 8L);
    }

    @Test
    @DisplayName("POST /courses/1/handover - 负责人移交，回显流水与转班数")
    void handover_ownerHandsOver() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 2L));
        com.aicourse.course.model.CourseHandoverRecord record = new com.aicourse.course.model.CourseHandoverRecord();
        record.setId(9L);
        record.setCourseId(1L);
        record.setFromTeacherId(2L);
        record.setToTeacherId(8L);
        record.setReason("工作调整");
        record.setTransferredClasses(3);
        when(courseCollaborationService.handover(1L, 8L, "工作调整", 2L)).thenReturn(record);

        mockMvc.perform(post("/courses/1/handover").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toTeacherId\":8,\"reason\":\"工作调整\"}").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.toTeacherId").value(8))
                .andExpect(jsonPath("$.data.transferredClasses").value(3));
    }

    @Test
    @DisplayName("POST /courses/1/handover - 协作者不能移交（403）")
    void handover_collaboratorForbidden() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 2L));

        mockMvc.perform(post("/courses/1/handover").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toTeacherId\":8}").with(withUser(7L, "TEACHER")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(courseCollaborationService);
    }

    @Test
    @DisplayName("POST /courses/1/handover - 缺少 toTeacherId 被参数校验拒绝（400）")
    void handover_missingTarget_badRequest() throws Exception {
        mockMvc.perform(post("/courses/1/handover").contentType(MediaType.APPLICATION_JSON)
                        .content("{}").with(withUser(2L, "TEACHER")))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /courses/1/handover-records - 负责人查询移交流水")
    void handoverRecords_ownerLists() throws Exception {
        when(courseService.getById(1L)).thenReturn(course(1L, 2L));
        com.aicourse.course.model.CourseHandoverRecord record = new com.aicourse.course.model.CourseHandoverRecord();
        record.setId(9L);
        record.setCourseId(1L);
        record.setFromTeacherId(2L);
        record.setToTeacherId(8L);
        when(courseCollaborationService.listHandoverRecords(1L)).thenReturn(List.of(record));

        mockMvc.perform(get("/courses/1/handover-records").with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].toTeacherId").value(8));
    }
}
