package com.aicourse.assessment.api;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.assessment.api.GradeController;
import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.GradeItem;
import com.aicourse.assessment.model.GradePolicy;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.GradeService;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.assessment.model.FinalGradeVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * GradeController 接口测试（升级版：真实业务断言）。
 * 所有 endpoint 均限定教师/管理员，已为每一个新增越权 403 测试。
 * 对每个 endpoint 打桩 service 并断言实体 / Map / 列表字段透传，verify 确认路由委托。
 */
@WebMvcTest(GradeController.class)
class GradeControllerTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.assessment.domain.GradeService gradeService;

    @MockitoBean
    private CourseService courseService;

    @MockitoBean
    private AdminScopeGuard adminScopeGuard;

    @MockitoBean
    private com.aicourse.assessment.domain.GradeAggregationService gradeAggregationService;

    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService courseEnrollmentService;

    @MockitoBean
    private com.aicourse.assessment.domain.GradeAdjustmentService gradeAdjustmentService;

    private Course course(Long id, Long teacherId) {
        Course c = new Course();
        c.setId(id);
        c.setTeacherId(teacherId);
        return c;
    }

    @Test
    @DisplayName("POST /grade/policy - 教师保存成绩方案返回200，ID透传")
    void savePolicy_authorized_passes_security() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        when(gradeService.savePolicy(any(), eq(1L))).thenReturn(policy);
        mockMvc.perform(post("/grade/policy").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(gradeService).savePolicy(any(), eq(1L));
    }

    @Test
    @DisplayName("POST /grade/policy - 授课教师保存本课程方案返回200")
    void savePolicy_ownCourse_teacher_ok() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        when(gradeService.savePolicy(any(), eq(20L))).thenReturn(policy);
        mockMvc.perform(post("/grade/policy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":7,\"name\":\"平时成绩\"}")
                        .with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
    }

    @Test
    @DisplayName("POST /grade/policy - 教师为其他教师课程保存方案返回403")
    void savePolicy_otherTeachersCourse_forbidden_403() throws Exception {
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        mockMvc.perform(post("/grade/policy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":7,\"name\":\"平时成绩\"}")
                        .with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(gradeService, never()).savePolicy(any(), any());
    }

    @Test
    @DisplayName("POST /grade/policy - 未认证返回401")
    void savePolicy_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/grade/policy").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /grade/policy - STUDENT角色返回403")
    void savePolicy_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/grade/policy").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /grade/policy/course/1 - 教师查询成绩方案返回200，ID透传")
    void getPolicy_authorized_passes_security() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        when(gradeService.getPolicy(eq(1L))).thenReturn(policy);
        mockMvc.perform(get("/grade/policy/course/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(gradeService).getPolicy(eq(1L));
    }

    @Test
    @DisplayName("GET /grade/policy/course/7 - 授课教师查询本课程方案返回200")
    void getPolicy_ownCourse_teacher_ok() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        when(gradeService.getPolicy(eq(7L))).thenReturn(policy);
        mockMvc.perform(get("/grade/policy/course/7").with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
    }

    @Test
    @DisplayName("GET /grade/policy/course/7 - 教师查询其他教师课程方案返回403")
    void getPolicy_otherTeachersCourse_forbidden_403() throws Exception {
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        mockMvc.perform(get("/grade/policy/course/7").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(gradeService, never()).getPolicy(anyLong());
    }

    @Test
    @DisplayName("POST /grade/policy - 前端按数组提交构成项：应正常绑定为 JSON 文本（不是 400）")
    void savePolicy_componentsAsArray_bindsToJsonText() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        when(gradeService.savePolicy(any(), eq(1L))).thenReturn(policy);

        // 回归：CgPolicyDialog 提交 components 为对象数组，而实体字段是 String。
        // 修复前 Jackson 直接抛 HttpMessageNotReadableException -> 「保存成绩方案」必然 400。
        mockMvc.perform(post("/grade/policy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":7,\"name\":\"平时+期末\","
                                + "\"components\":[{\"key\":\"usual\",\"name\":\"平时\",\"weight\":40},"
                                + "{\"key\":\"final\",\"name\":\"期末\",\"weight\":60}]}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk());

        ArgumentCaptor<GradePolicy> cap = ArgumentCaptor.forClass(GradePolicy.class);
        verify(gradeService).savePolicy(cap.capture(), eq(1L));
        String json = cap.getValue().getComponents();
        assertTrue(json.startsWith("["), "构成项应绑定为 JSON 数组文本，实际=" + json);
        assertTrue(json.contains("\"key\":\"usual\"") && json.contains("\"weight\":60"),
                "数组内容须完整序列化，实际=" + json);
    }

    @Test
    @DisplayName("POST /grade/policy - 历史字符串入参仍兼容（前端旧版本/脚本调用）")
    void savePolicy_componentsAsJsonString_stillAccepted() throws Exception {
        when(gradeService.savePolicy(any(), any())).thenReturn(new GradePolicy());
        mockMvc.perform(post("/grade/policy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":7,\"components\":\"[{\\\"key\\\":\\\"usual\\\",\\\"weight\\\":40}]\"}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk());
        ArgumentCaptor<GradePolicy> cap = ArgumentCaptor.forClass(GradePolicy.class);
        verify(gradeService).savePolicy(cap.capture(), any());
        assertEquals("[{\"key\":\"usual\",\"weight\":40}]", cap.getValue().getComponents());
    }

    @Test
    @DisplayName("GET /grade/policy/course/1 - 库内 JSON 文本以数组出参（前端可直接 v-for/.map）")
    void getPolicy_componentsSerializedAsArray() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setComponents("[{\"key\":\"usual\",\"name\":\"平时\",\"weight\":40}]");
        when(gradeService.getPolicy(eq(1L))).thenReturn(policy);
        mockMvc.perform(get("/grade/policy/course/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                // 回归：修复前出参是字符串，CgPolicyDialog 的 .map 与 CgReportTable 的 v-for 都拿不到维度
                .andExpect(jsonPath("$.data.components").isArray())
                .andExpect(jsonPath("$.data.components[0].key").value("usual"))
                .andExpect(jsonPath("$.data.components[0].weight").value(40));
    }

    @Test
    @DisplayName("GET /grade/policy/course/1 - 脏数据（非法 JSON）降级为空数组而不是 500")
    void getPolicy_corruptedComponents_degradesToEmptyArray() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setComponents("这不是合法 JSON");
        when(gradeService.getPolicy(eq(1L))).thenReturn(policy);
        mockMvc.perform(get("/grade/policy/course/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.components").isArray())
                .andExpect(jsonPath("$.data.components.length()").value(0));
    }

    @Test
    @DisplayName("GET /grade/policy/course/1 - 未认证返回401")
    void getPolicy_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/grade/policy/course/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /grade/policy/course/1 - STUDENT角色返回403")
    void getPolicy_student_forbidden_403() throws Exception {
        mockMvc.perform(get("/grade/policy/course/1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /grade/item - 教师保存成绩项返回200，ID透传")
    void upsertItem_authorized_passes_security() throws Exception {
        GradeItem item = new GradeItem();
        item.setId(1L);
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(1L);
        when(gradeService.getPolicyById(eq(1L))).thenReturn(policy);
        when(gradeService.upsertItem(any(), any(), any(), any(), any(), any(), eq(1L), any()))
                .thenReturn(item);
        mockMvc.perform(post("/grade/item").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyId\":1,\"studentId\":1,\"componentKey\":\"quiz\",\"score\":90,\"rawScore\":90,\"sourceId\":1,\"remark\":\"x\"}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(gradeService).upsertItem(any(), any(), any(), any(), any(), any(), eq(1L), any());
    }

    @Test
    @DisplayName("POST /grade/item - 教师为其他教师课程方案录入成绩返回403")
    void upsertItem_otherTeachersPolicy_forbidden_403() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(5L);
        policy.setCourseId(7L);
        when(gradeService.getPolicyById(eq(5L))).thenReturn(policy);
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        mockMvc.perform(post("/grade/item").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyId\":5,\"studentId\":1,\"componentKey\":\"quiz\",\"score\":90,\"rawScore\":90,\"sourceId\":1,\"remark\":\"x\"}")
                        .with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(gradeService, never()).upsertItem(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("POST /grade/item - 未认证返回401")
    void upsertItem_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/grade/item").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /grade/item - STUDENT角色返回403")
    void upsertItem_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/grade/item").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /grade/final/1/student/1 - 教师计算最终成绩返回200，字段透传")
    void computeFinal_authorized_passes_security() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(1L);
        when(gradeService.getPolicyById(eq(1L))).thenReturn(policy);
        when(gradeService.computeFinal(eq(1L), eq(1L))).thenReturn(
                new FinalGradeVO(1L, 1L, List.of(), new BigDecimal("88.00"), List.of("示例提示")));
        mockMvc.perform(get("/grade/final/1/student/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.finalScore").value(88.0))
                // warnings 是 VO 的出参契约之一，控制器透传后前端据此渲染提示条
                .andExpect(jsonPath("$.data.warnings[0]").value("示例提示"));
        verify(gradeService).computeFinal(eq(1L), eq(1L));
    }

    @Test
    @DisplayName("GET /grade/final/5/student/1 - 教师计算其他教师课程学生成绩返回403")
    void computeFinal_otherTeachersPolicy_forbidden_403() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(5L);
        policy.setCourseId(7L);
        when(gradeService.getPolicyById(eq(5L))).thenReturn(policy);
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        mockMvc.perform(get("/grade/final/5/student/1").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(gradeService, never()).computeFinal(anyLong(), anyLong());
    }

    @Test
    @DisplayName("GET /grade/final/1/student/1 - 未认证返回401")
    void computeFinal_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/grade/final/1/student/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /grade/final/1/student/1 - STUDENT角色返回403")
    void computeFinal_student_forbidden_403() throws Exception {
        mockMvc.perform(get("/grade/final/1/student/1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /grade/report/course/1 - 教师查询成绩报告返回200，数组透传")
    void courseReport_authorized_passes_security() throws Exception {
        when(gradeService.courseReport(eq(1L)))
                .thenReturn(List.of(new com.aicourse.assessment.model.FinalGradeVO(null, 1L, null, null, List.of())));
        mockMvc.perform(get("/grade/report/course/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].studentId").value(1));
        verify(gradeService).courseReport(eq(1L));
    }

    @Test
    @DisplayName("GET /grade/report/course/7 - 教师查看其他教师课程成绩报告返回403")
    void courseReport_otherTeachersCourse_forbidden_403() throws Exception {
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        mockMvc.perform(get("/grade/report/course/7").with(withUser(21L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(gradeService, never()).courseReport(anyLong());
    }

    @Test
    @DisplayName("GET /grade/report/course/1 - 未认证返回401")
    void courseReport_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/grade/report/course/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /grade/report/course/1 - STUDENT角色返回403")
    void courseReport_student_forbidden_403() throws Exception {
        mockMvc.perform(get("/grade/report/course/1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("院系管理员查询本院课程成绩报告返回200")
    void courseReport_collegeAdmin_ownCollege_ok() throws Exception {
        Course c = course(7L, 20L);
        c.setCollegeId(3L);
        when(adminScopeGuard.isCollegeAdmin()).thenReturn(true);
        when(courseService.getById(7L)).thenReturn(c);
        when(gradeService.courseReport(7L)).thenReturn(List.of());

        mockMvc.perform(get("/grade/report/course/7").with(withUser(1L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(adminScopeGuard).assertCourseAccess(c);
    }

    @Test
    @DisplayName("院系管理员查询其他学院课程成绩报告返回403")
    void courseReport_collegeAdmin_otherCollege_forbidden() throws Exception {
        Course c = course(7L, 20L);
        c.setCollegeId(3L);
        when(adminScopeGuard.isCollegeAdmin()).thenReturn(true);
        when(courseService.getById(7L)).thenReturn(c);
        doThrow(new AccessDeniedException("无权访问其他学院的课程"))
                .when(adminScopeGuard).assertCourseAccess(c);

        mockMvc.perform(get("/grade/report/course/7").with(withUser(1L, "ADMIN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(gradeService, never()).courseReport(anyLong());
    }

    @Test
    @DisplayName("POST /grade/item - 手工改分写入留痕，旧分取改前值、原因取备注")
    void upsertItem_recordsAdjustment() throws Exception {
        GradePolicy policy = new GradePolicy();
        policy.setId(1L);
        policy.setCourseId(1L);
        when(gradeService.getPolicyById(eq(1L))).thenReturn(policy);
        when(courseService.getById(1L)).thenReturn(course(1L, 1L));

        GradeItem old = new GradeItem();
        old.setId(1L);
        old.setScore(new BigDecimal("80"));
        when(gradeService.findItem(eq(1L), eq(2L), eq("quiz"))).thenReturn(old);

        GradeItem saved = new GradeItem();
        saved.setId(1L);
        saved.setPolicyId(1L);
        saved.setStudentId(2L);
        saved.setComponentKey("quiz");
        saved.setScore(new BigDecimal("90"));
        when(gradeService.upsertItem(any(), any(), any(), any(), any(), any(), eq(1L), any()))
                .thenReturn(saved);

        mockMvc.perform(post("/grade/item").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyId\":1,\"studentId\":2,\"componentKey\":\"quiz\",\"score\":90,\"rawScore\":90,\"sourceId\":1,\"remark\":\"补考\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk());

        verify(gradeAdjustmentService).record(eq(1L), eq(saved), eq(new BigDecimal("80")),
                eq(new BigDecimal("90")), eq(1L), eq("补考"));
    }

    @Test
    @DisplayName("GET /grade/changes/course/{id} - 返回改分记录列表")
    void courseAdjustments_lists() throws Exception {
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        com.aicourse.assessment.model.GradeAdjustmentVO vo = new com.aicourse.assessment.model.GradeAdjustmentVO();
        vo.setStudentName("张三");
        vo.setComponentKey("quiz");
        vo.setNewScore(new BigDecimal("90"));
        when(gradeAdjustmentService.listByCourse(eq(7L), eq(20))).thenReturn(List.of(vo));

        mockMvc.perform(get("/grade/changes/course/7?limit=20").with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].studentName").value("张三"))
                .andExpect(jsonPath("$.data[0].newScore").value(90));
    }

    @Test
    @DisplayName("GET /grade/report/course/{id}/export - CSV 含 BOM、表头、姓名与总评，未评分维度留空")
    void exportCourseReport_csv() throws Exception {
        when(courseService.getById(7L)).thenReturn(course(7L, 20L));
        com.aicourse.course.model.Course named = course(7L, 20L);
        named.setName("计算机网络");
        when(courseService.getById(7L)).thenReturn(named);

        FinalGradeVO row = new FinalGradeVO();
        row.setStudentId(2L);
        row.setStudentName("张三");
        row.setFinalScore(new BigDecimal("85.50"));
        row.setComponents(List.of(
                new com.aicourse.assessment.model.GradeComponentDetailVO("quiz", "章节测验", 30,
                        new BigDecimal("90.00"), new BigDecimal("27.00"), true),
                new com.aicourse.assessment.model.GradeComponentDetailVO("exam", "期末考试", 70,
                        null, null, false)));
        when(gradeService.courseReport(eq(7L))).thenReturn(List.of(row));

        String body = mockMvc.perform(get("/grade/report/course/7/export").with(withUser(20L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("filename*=UTF-8''")))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        assertTrue(body.startsWith("\uFEFF学生ID,姓名"));
        assertTrue(body.contains("\"章节测验\""));
        assertTrue(body.contains("\"张三\""));
        assertTrue(body.contains("85.5"));
        assertTrue(body.contains("90,,85.5"), "未评分维度输出空单元格，不冒充 0 分");
    }
}
