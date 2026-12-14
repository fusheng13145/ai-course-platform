package com.aicourse.knowledge.api;
import com.aicourse.testsupport.ControllerTestBase;
import com.aicourse.knowledge.api.KnowledgeController;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointRelation;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.KnowledgeAccessSupport;
import com.aicourse.knowledge.model.KnowledgeTreeNodeVO;
import com.aicourse.ai.domain.AIService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.knowledge.domain.KnowledgeGraphService;
import com.aicourse.knowledge.domain.KnowledgePointRelationService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.knowledge.model.KnowledgeGraphDataVO;
import com.aicourse.learning.model.MasteryVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * KnowledgeController 接口测试（升级版）。
 * 将「伪覆盖弱断言」改造为真实业务断言：对每个 endpoint 依赖的 service 方法打桩返回合理业务对象，
 * 断言 HTTP 200 + ApiResponse.code=200 + 关键字段透传（jsonPath），并 verify 路由正确委托与参数透传。
 */
@WebMvcTest({KnowledgeController.class, KnowledgeRelationController.class,
        KnowledgeSearchController.class, KnowledgeExtractionController.class})
@Import({KnowledgeAccessSupport.class,
        com.aicourse.knowledge.application.KnowledgePointApplicationService.class,
        com.aicourse.knowledge.application.KnowledgeSearchApplicationService.class})
class KnowledgeControllerTest extends ControllerTestBase {

    @MockitoBean
    private KnowledgePointService knowledgePointService;
    @MockitoBean
    private KnowledgePointRelationService relationService;
    @MockitoBean
    private AIService aiService;
    @MockitoBean
    private KnowledgeGraphService knowledgeGraphService;
    @MockitoBean
    private CourseAccessControl courseAccessControl;
    @MockitoBean
    private CourseEnrollmentService courseEnrollmentService;
    @MockitoBean
    private com.aicourse.course.domain.CourseService courseService;
    // 课程学习地图：KnowledgeController 新增的聚合端点依赖
    @MockitoBean
    private com.aicourse.knowledge.application.CourseLearningMapService courseLearningMapService;
    @MockitoBean
    private com.aicourse.knowledge.application.KnowledgeStudyContextService knowledgeStudyContextService;
    @MockitoBean
    private com.aicourse.knowledge.application.KnowledgeGraphStudyOverviewService knowledgeGraphStudyOverviewService;
    @MockitoBean
    private com.aicourse.knowledge.application.KnowledgeExtractionApplicationService knowledgeExtractionApplicationService;

    private KnowledgePoint samplePoint() {
        KnowledgePoint p = new KnowledgePoint();
        p.setId(1L);
        p.setCourseId(1L);
        p.setName("sample-point");
        return p;
    }

    private KnowledgePointRelation sampleRelation() {
        KnowledgePointRelation r = new KnowledgePointRelation();
        r.setId(1L);
        r.setSourceId(1L);
        r.setTargetId(2L);
        return r;
    }

    /**
     * 读端点现在先解析 pointId → courseId 再执行课程 ACL；默认给任意 pointId 一个同课程节点，
     * 让原有用例继续聚焦在业务返回，跨课程 403 由 ScopeTest 专测。
     */
    @BeforeEach
    void stubPointLookup() {
        lenient().when(knowledgePointService.getById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            KnowledgePoint p = samplePoint();
            p.setId(id);
            return p;
        });
        lenient().when(courseEnrollmentService.hasApprovedEnrollment(anyLong(), anyLong())).thenReturn(true);
    }

    @Test
    @DisplayName("GET /knowledge/points?courseId=1&keyword=test - 返回200且data为知识点列表")
    void listPoints_authorized_returns_success() throws Exception {
        when(knowledgePointService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class))).thenReturn(List.of(samplePoint()));
        mockMvc.perform(get("/knowledge/points?courseId=1&keyword=test").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(knowledgePointService).list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));
    }

    @Test
    @DisplayName("GET /knowledge/points?courseId=1&keyword=test - 未认证返回401")
    void listPoints_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points?courseId=1&keyword=test"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/points/1 - 返回200且data透传知识点id")
    void getPointDetail_authorized_returns_success() throws Exception {
        when(knowledgePointService.getById(any())).thenReturn(samplePoint());
        mockMvc.perform(get("/knowledge/points/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(knowledgePointService).getById(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/points/1 - 未认证返回401")
    void getPointDetail_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /knowledge/points - TEACHER角色返回200且data透传创建对象")
    void createPoint_authorized_returns_success() throws Exception {
        when(knowledgePointService.save(any())).thenReturn(true);
        mockMvc.perform(post("/knowledge/points").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"知识点\",\"courseId\":1}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists());
        verify(knowledgePointService).save(any(KnowledgePoint.class));
    }

    @Test
    @DisplayName("POST /knowledge/points - 未认证返回401")
    void createPoint_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/knowledge/points").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /knowledge/points - STUDENT角色返回403")
    void createPoint_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/knowledge/points").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PUT /knowledge/points/1 - TEACHER角色返回200且data透传更新后id")
    void updatePoint_authorized_returns_success() throws Exception {
        when(knowledgePointService.updateById(any())).thenReturn(true);
        when(knowledgePointService.getById(any())).thenReturn(samplePoint());
        mockMvc.perform(put("/knowledge/points/1").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"知识点\"}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(knowledgePointService).updateById(any(KnowledgePoint.class));
        verify(knowledgePointService, times(2)).getById(eq(1L));
    }

    @Test
    @DisplayName("PUT /knowledge/points/1 - 未认证返回401")
    void updatePoint_unauthorized_returns_401() throws Exception {
        mockMvc.perform(put("/knowledge/points/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PUT /knowledge/points/1 - STUDENT角色返回403")
    void updatePoint_student_forbidden_403() throws Exception {
        mockMvc.perform(put("/knowledge/points/1").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /knowledge/points/1 - TEACHER角色返回200且正确委托removeById")
    void deletePoint_authorized_returns_success() throws Exception {
        when(knowledgePointService.getById(1L)).thenReturn(samplePoint());
        when(knowledgePointService.removeById(any(Long.class))).thenReturn(true);
        mockMvc.perform(delete("/knowledge/points/1").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(knowledgePointService).removeById(eq(1L));
    }

    @Test
    @DisplayName("DELETE /knowledge/points/1 - 未认证返回401")
    void deletePoint_unauthorized_returns_401() throws Exception {
        mockMvc.perform(delete("/knowledge/points/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("DELETE /knowledge/points/1 - STUDENT角色返回403")
    void deletePoint_student_forbidden_403() throws Exception {
        mockMvc.perform(delete("/knowledge/points/1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /knowledge/points/1/relations - 返回200且data含nodes/edges数组")
    void getPointRelations_authorized_returns_success() throws Exception {
        when(relationService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class))).thenReturn(List.of(sampleRelation()));
        when(knowledgePointService.listByIds(any())).thenReturn(List.of(samplePoint()));
        mockMvc.perform(get("/knowledge/points/1/relations").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.nodes").isArray())
                .andExpect(jsonPath("$.data.edges").isArray());
        verify(relationService).list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));
    }

    @Test
    @DisplayName("GET /knowledge/points/1/relations - 未认证返回401")
    void getPointRelations_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/1/relations"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/points/1/prerequisites - 返回200且data为列表")
    void getPrerequisites_authorized_returns_success() throws Exception {
        when(knowledgePointService.getPrerequisites(any())).thenReturn(List.of(samplePoint()));
        mockMvc.perform(get("/knowledge/points/1/prerequisites").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(knowledgePointService).getPrerequisites(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/points/1/prerequisites - 未认证返回401")
    void getPrerequisites_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/1/prerequisites"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/points/1/successors - 返回200且data为列表")
    void getSubsequentPoints_authorized_returns_success() throws Exception {
        when(knowledgePointService.getSubsequentPoints(any())).thenReturn(List.of(samplePoint()));
        mockMvc.perform(get("/knowledge/points/1/successors").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(knowledgePointService).getSubsequentPoints(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/points/1/successors - 未认证返回401")
    void getSubsequentPoints_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/1/successors"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/points/1/children - 返回200且data为列表")
    void getChildPoints_authorized_returns_success() throws Exception {
        when(knowledgePointService.getChildPoints(any())).thenReturn(List.of(samplePoint()));
        mockMvc.perform(get("/knowledge/points/1/children").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(knowledgePointService).getChildPoints(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/points/1/children - 未认证返回401")
    void getChildPoints_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/1/children"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/points/1/mastery/1 - 返回200且data透传掌握度对象")
    void calculateMastery_authorized_returns_success() throws Exception {
        MasteryVO mastery = new MasteryVO();
        mastery.setScore(java.math.BigDecimal.valueOf(85));
        mastery.setLevel("优秀");
        mastery.setAnswered(true);
        mastery.setTotalQuestions(4);
        mastery.setAnsweredQuestions(3);
        mastery.setCorrectQuestions(3);
        when(knowledgePointService.calculateMasteryDetail(eq(1L), eq(1L))).thenReturn(mastery);
        mockMvc.perform(get("/knowledge/points/1/mastery/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.score").value(85))
                .andExpect(jsonPath("$.data.level").value("优秀"))
                .andExpect(jsonPath("$.data.answered").value(true));
        verify(knowledgePointService).calculateMasteryDetail(1L, 1L);
        verify(courseEnrollmentService).hasApprovedEnrollment(1L, 1L);
    }

    @Test
    @DisplayName("GET /knowledge/points/1/mastery/2 - 教师查未选课学生：403，不进入计算")
    void calculateMastery_teacherTargetNotEnrolled_returns_403() throws Exception {
        when(courseEnrollmentService.hasApprovedEnrollment(2L, 1L)).thenReturn(false);

        mockMvc.perform(get("/knowledge/points/1/mastery/2").with(withUser(9L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(knowledgePointService, never()).calculateMasteryDetail(anyLong(), anyLong());
    }

    @Test
    @DisplayName("GET /knowledge/points/1/mastery/1 - 未认证返回401")
    void calculateMastery_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/1/mastery/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/points/1/prerequisite-guard - WARN 只提示不锁")
    void prerequisiteGuard_warnDoesNotBlock() throws Exception {
        com.aicourse.course.model.Course course = new com.aicourse.course.model.Course();
        course.setId(1L);
        course.setPrerequisiteMode("WARN");
        when(courseService.getById(1L)).thenReturn(course);
        KnowledgePoint prerequisite = samplePoint();
        prerequisite.setId(2L);
        prerequisite.setName("TCP");
        when(knowledgePointService.getPrerequisites(1L)).thenReturn(List.of(prerequisite));
        MasteryVO weak = new MasteryVO();
        weak.setScore(java.math.BigDecimal.valueOf(40));
        weak.setLevel("薄弱");
        weak.setAnswered(true);
        when(knowledgePointService.calculateMasteryDetail(2L, 1L)).thenReturn(weak);

        mockMvc.perform(get("/knowledge/points/1/prerequisite-guard?userId=1").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("WARN"))
                .andExpect(jsonPath("$.data.blocked").value(false))
                .andExpect(jsonPath("$.data.items[0].status").value("WEAK"))
                .andExpect(jsonPath("$.data.message").value(org.hamcrest.Matchers.containsString("先修提醒")));
    }

    @Test
    @DisplayName("GET /knowledge/points/1/prerequisite-guard - LOCK 未掌握时 blocked=true")
    void prerequisiteGuard_lockBlocksWhenPrerequisiteUnmastered() throws Exception {
        com.aicourse.course.model.Course course = new com.aicourse.course.model.Course();
        course.setId(1L);
        course.setPrerequisiteMode("LOCK");
        when(courseService.getById(1L)).thenReturn(course);
        KnowledgePoint prerequisite = samplePoint();
        prerequisite.setId(2L);
        prerequisite.setName("TCP");
        when(knowledgePointService.getPrerequisites(1L)).thenReturn(List.of(prerequisite));
        when(knowledgePointService.calculateMasteryDetail(2L, 1L)).thenReturn(MasteryVO.unknown(0, "暂无作答"));

        mockMvc.perform(get("/knowledge/points/1/prerequisite-guard?userId=1").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("LOCK"))
                .andExpect(jsonPath("$.data.blocked").value(true))
                .andExpect(jsonPath("$.data.items[0].status").value("UNASSESSED"));
    }


    void getKnowledgeTree_authorized_returns_success() throws Exception {
        when(knowledgePointService.getKnowledgeTree(any())).thenReturn(
                List.of(new KnowledgeTreeNodeVO(1L, "root", null, null, null, null, null, null, List.of())));
        mockMvc.perform(get("/knowledge/points/tree/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(knowledgePointService).getKnowledgeTree(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/points/tree/1 - 未认证返回401")
    void getKnowledgeTree_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/tree/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/points/root/1 - 返回200且data为列表")
    void getRootPoints_authorized_returns_success() throws Exception {
        when(knowledgePointService.getRootPoints(any())).thenReturn(List.of(samplePoint()));
        mockMvc.perform(get("/knowledge/points/root/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(knowledgePointService).getRootPoints(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/points/root/1 - 未认证返回401")
    void getRootPoints_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/root/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/points/graph?courseId=1 - 返回200且data含nodes/totalPoints，边按课程内知识点过滤")
    void getGraph_authorized_returns_success() throws Exception {
        when(knowledgePointService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class))).thenReturn(List.of(samplePoint()));
        when(relationService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class))).thenReturn(List.of(sampleRelation()));
        mockMvc.perform(get("/knowledge/points/graph?courseId=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.nodes").isArray())
                .andExpect(jsonPath("$.data.totalPoints").value(1))
                .andExpect(jsonPath("$.data.totalRelations").value(1));
        verify(knowledgePointService).list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));
        // DR-27：关系必须走带课程域过滤的查询，不得回落到 relationService.list() 全表
        verify(relationService).list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));
        verify(relationService, never()).list();
    }

    @Test
    @DisplayName("GET /knowledge/points/graph?courseId=999 - 课程无知识点时边为空且不发出 IN () 查询")
    void getGraph_withoutPoints_returns_emptyEdges() throws Exception {
        when(knowledgePointService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class))).thenReturn(List.of());
        mockMvc.perform(get("/knowledge/points/graph?courseId=999").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalPoints").value(0))
                .andExpect(jsonPath("$.data.totalRelations").value(0));
        verify(relationService, never()).list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));
        verify(relationService, never()).list();
    }

    @Test
    @DisplayName("GET /knowledge/points/graph?courseId=1 - 未认证返回401")
    void getGraph_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/points/graph?courseId=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /knowledge/relations - TEACHER角色返回200且data透传id")
    void createRelation_authorized_returns_success() throws Exception {
        when(knowledgePointService.getById(1L)).thenReturn(samplePoint());
        when(knowledgePointService.getById(2L)).thenReturn(samplePoint());
        when(relationService.createRelation(any(), any(), any(), any(), any())).thenReturn(sampleRelation());
        mockMvc.perform(post("/knowledge/relations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":1,\"targetId\":2,\"relationType\":\"RELATED_TO\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(relationService).createRelation(eq(1L), eq(2L), eq("RELATED_TO"), any(), any());
    }

    @Test
    @DisplayName("POST /knowledge/relations - 未认证返回401")
    void createRelation_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/knowledge/relations").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /knowledge/relations - STUDENT角色返回403")
    void createRelation_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/knowledge/relations").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /knowledge/relations/1 - TEACHER角色返回200且正确委托deleteRelation")
    void deleteRelation_authorized_returns_success() throws Exception {
        when(relationService.getById(1L)).thenReturn(sampleRelation());
        when(knowledgePointService.getById(1L)).thenReturn(samplePoint());
        when(knowledgePointService.getById(2L)).thenReturn(samplePoint());
        doNothing().when(relationService).deleteRelation(any());
        mockMvc.perform(delete("/knowledge/relations/1").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(relationService).deleteRelation(eq(1L));
    }

    @Test
    @DisplayName("DELETE /knowledge/relations/1 - 未认证返回401")
    void deleteRelation_unauthorized_returns_401() throws Exception {
        mockMvc.perform(delete("/knowledge/relations/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("DELETE /knowledge/relations/1 - STUDENT角色返回403")
    void deleteRelation_student_forbidden_403() throws Exception {
        mockMvc.perform(delete("/knowledge/relations/1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /knowledge/points - 学生无课程时按可读课程集合过滤，不退化为全站")
    void listPoints_studentScopedByReadableCourses() throws Exception {
        when(courseAccessControl.readableCourseIds(any())).thenReturn(List.of(1L));

        mockMvc.perform(get("/knowledge/points").with(withUser(1L, "STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        verify(knowledgePointService).list(org.mockito.ArgumentMatchers.any(
                com.baomidou.mybatisplus.core.conditions.Wrapper.class));
    }

    @Test
    @DisplayName("GET /knowledge 读端点 - 他课 courseId/pointId 一律 403")
    void readEndpoints_crossCourseRejected() throws Exception {
        KnowledgePoint otherCoursePoint = samplePoint();
        otherCoursePoint.setCourseId(2L);
        when(knowledgePointService.getById(1L)).thenReturn(otherCoursePoint);
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权访问其他教师的课程"))
                .when(courseAccessControl).assertCanReadCourse(eq(2L), any());

        String[] paths = {
                "/knowledge/points?courseId=2",
                "/knowledge/points/page?courseId=2",
                "/knowledge/points/1",
                "/knowledge/points/1/relations",
                "/knowledge/points/1/prerequisites",
                "/knowledge/points/1/successors",
                "/knowledge/points/1/children",
                "/knowledge/points/1/mastery/1",
                "/knowledge/points/tree/2",
                "/knowledge/points/root/2",
                "/knowledge/points/graph?courseId=2",
                "/knowledge/relations?courseId=2",
                "/knowledge/relations/point/1",
                "/knowledge/relations/source/1",
                "/knowledge/relations/target/1",
                "/knowledge/relations/graph/2",
                "/knowledge/search?keyword=TCP&courseId=2",
                "/knowledge/overview?courseId=2"
        };
        for (String path : paths) {
            mockMvc.perform(get(path).with(withUser(1L, "STUDENT")))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(403));
        }
    }

    @Test
    @DisplayName("GET /knowledge/subgraph/{courseId} - 教师只能查看本人课程")
    void subGraph_teacherOtherCourseRejected() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权管理其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourse(eq(2L), any());

        mockMvc.perform(get("/knowledge/subgraph/2").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("GET /knowledge/relations - 校级管理员不带 courseId：全平台关系列表")
    void getRelationList_schoolAdminWithoutCourse_all() throws Exception {
        when(courseAccessControl.readableCourseIds(any())).thenReturn(null);
        when(relationService.getRelationList(eq(1), eq(10), isNull()))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());

        mockMvc.perform(get("/knowledge/relations").with(withSchoolAdmin(9L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        verify(relationService).getRelationList(eq(1), eq(10), isNull());
    }

    @Test
    @DisplayName("GET /knowledge/relations - 院系管理员不带 courseId：只查本学院可读课程")
    void getRelationList_collegeAdminWithoutCourse_scoped() throws Exception {
        when(courseAccessControl.readableCourseIds(any())).thenReturn(List.of(1L, 2L));
        when(relationService.getRelationListByCourses(eq(1), eq(10), eq(List.of(1L, 2L))))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());

        mockMvc.perform(get("/knowledge/relations").with(withCollegeAdmin(9L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        verify(relationService).getRelationListByCourses(eq(1), eq(10), eq(List.of(1L, 2L)));
        verify(relationService, never()).getRelationList(anyInt(), anyInt(), (Long) any());
    }

    @Test
    @DisplayName("GET /knowledge/relations - 学生不带 courseId：400，不落到全站关系查询")
    void getRelationList_studentWithoutCourseRejected() throws Exception {
        mockMvc.perform(get("/knowledge/relations").with(withUser(1L, "STUDENT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        verify(relationService, never()).getRelationList(org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(), any());
    }

    @Test
    @DisplayName("GET /knowledge/relations?page=1&size=1&courseId=1 - 返回200且data.list为数组")
    void getRelationList_authorized_returns_success() throws Exception {
        when(relationService.getRelationList(anyInt(), anyInt(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        mockMvc.perform(get("/knowledge/relations?page=1&size=1&courseId=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list").isArray());
        verify(relationService).getRelationList(eq(1), eq(1), eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/relations?page=1&size=1&courseId=1 - 未认证返回401")
    void getRelationList_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/relations?page=1&size=1&courseId=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/relations/point/1 - 返回200且data为列表")
    void getRelationsByPoint_authorized_returns_success() throws Exception {
        when(relationService.getRelationsByPoint(any())).thenReturn(List.of(sampleRelation()));
        mockMvc.perform(get("/knowledge/relations/point/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(relationService).getRelationsByPoint(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/relations/point/1 - 未认证返回401")
    void getRelationsByPoint_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/relations/point/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/relations/source/1 - 返回200且data为列表")
    void getSourceRelations_authorized_returns_success() throws Exception {
        when(relationService.getSourceRelations(any())).thenReturn(List.of(sampleRelation()));
        mockMvc.perform(get("/knowledge/relations/source/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(relationService).getSourceRelations(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/relations/source/1 - 未认证返回401")
    void getSourceRelations_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/relations/source/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/relations/target/1 - 返回200且data为列表")
    void getTargetRelations_authorized_returns_success() throws Exception {
        when(relationService.getTargetRelations(any())).thenReturn(List.of(sampleRelation()));
        mockMvc.perform(get("/knowledge/relations/target/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(relationService).getTargetRelations(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/relations/target/1 - 未认证返回401")
    void getTargetRelations_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/relations/target/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/relations/graph/1 - 返回200且data为图数据")
    void getRelationGraphData_authorized_returns_success() throws Exception {
        when(relationService.getGraphData(any())).thenReturn(new KnowledgeGraphDataVO(List.of(), List.of()));
        mockMvc.perform(get("/knowledge/relations/graph/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.nodes").isArray());
        verify(relationService).getGraphData(eq(1L));
    }

    @Test
    @DisplayName("GET /knowledge/relations/graph/1 - 未认证返回401")
    void getRelationGraphData_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/relations/graph/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/search?keyword=test&courseId=1 - 返回200且data为列表")
    void search_authorized_returns_success() throws Exception {
        when(knowledgePointService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class))).thenReturn(List.of(samplePoint()));
        mockMvc.perform(get("/knowledge/search?keyword=test&courseId=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(knowledgePointService).list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));
    }

    @Test
    @DisplayName("GET /knowledge/search?keyword=test&courseId=1 - 未认证返回401")
    void search_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/search?keyword=test&courseId=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /knowledge/overview?courseId=1 - 返回课程口径统计（关系/核心点/覆盖度）")
    void overview_authorized_returns_success() throws Exception {
        KnowledgePoint p1 = samplePoint();
        KnowledgePoint p2 = samplePoint();
        p2.setId(2L);
        p2.setImportance(9);
        when(knowledgePointService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class)))
                .thenReturn(List.of(p1, p2));
        KnowledgePointRelation rel = sampleRelation();
        rel.setSourceId(1L);
        rel.setTargetId(2L);
        when(relationService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class)))
                .thenReturn(List.of(rel));
        mockMvc.perform(get("/knowledge/overview?courseId=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalPoints").value(2))
                .andExpect(jsonPath("$.data.totalRelations").value(1))
                .andExpect(jsonPath("$.data.corePoints").value(1))
                .andExpect(jsonPath("$.data.coverageRate").value(1.0));
        verify(relationService)
                .list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));
    }

    @Test
    @DisplayName("GET /knowledge/overview?courseId=1 - 未认证返回401")
    void overview_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/knowledge/overview?courseId=1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /knowledge/path/plan - 找到路径返回200且data透传")
    void planLearningPath_found_returns_success() throws Exception {
        com.aicourse.knowledge.model.KnowledgePathPlanVO vo = new com.aicourse.knowledge.model.KnowledgePathPlanVO();
        vo.setSourceId(1L);
        vo.setTargetId(2L);
        vo.setFound(true);
        vo.setHops(1);
        vo.setMode("LOCAL");
        vo.setPath(List.of(samplePoint()));
        vo.setEdges(List.of(sampleRelation()));
        when(knowledgeGraphService.planLearningPath(eq(1L), eq(2L), anyInt())).thenReturn(vo);
        mockMvc.perform(post("/knowledge/path/plan").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":1,\"targetId\":2}").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.found").value(true))
                .andExpect(jsonPath("$.data.hops").value(1));
        verify(knowledgeGraphService).planLearningPath(eq(1L), eq(2L), anyInt());
    }

    @Test
    @DisplayName("POST /knowledge/path/plan - 未找到路径返回404")
    void planLearningPath_notFound_returns_404() throws Exception {
        com.aicourse.knowledge.model.KnowledgePathPlanVO vo = new com.aicourse.knowledge.model.KnowledgePathPlanVO();
        vo.setSourceId(1L);
        vo.setTargetId(99L);
        vo.setFound(false);
        vo.setMode("LOCAL");
        vo.setNote("在 2 跳范围内未找到从起点到目标的可达路径");
        when(knowledgeGraphService.planLearningPath(eq(1L), eq(99L), anyInt())).thenReturn(vo);
        mockMvc.perform(post("/knowledge/path/plan").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":1,\"targetId\":99}").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    @DisplayName("POST /knowledge/extract - TEACHER角色返回200且委托AI抽取")
    void extractGraph_authorized_returns_success() throws Exception {
        when(aiService.extractKnowledgeGraphJson(any())).thenReturn("{}");
        when(knowledgePointService.list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class))).thenReturn(List.of());
        when(relationService.list()).thenReturn(List.of());
        MvcResult result = mockMvc.perform(post("/knowledge/extract").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"content\":\"some text\"}").with(withUser(1L, "TEACHER")))
                .andExpect(request().asyncStarted())
                .andReturn();
        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(aiService).extractKnowledgeGraphJson(any());
    }

    @Test
    @DisplayName("POST /knowledge/extract - 未认证返回401")
    void extractGraph_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/knowledge/extract").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /knowledge/extract - STUDENT角色返回403")
    void extractGraph_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/knowledge/extract").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /knowledge/points - 跨教师课程创建返回403")
    void createPoint_crossTeacher_forbidden_403() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(post("/knowledge/points").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"越权知识点\",\"courseId\":1}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(knowledgePointService, never()).save(any(KnowledgePoint.class));
    }

    @Test
    @DisplayName("PUT /knowledge/points/1 - 跨教师更新返回403")
    void updatePoint_crossTeacher_forbidden_403() throws Exception {
        when(knowledgePointService.getById(1L)).thenReturn(samplePoint());
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(put("/knowledge/points/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"越权更新\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(knowledgePointService, never()).updateById(any(KnowledgePoint.class));
    }

    @Test
    @DisplayName("DELETE /knowledge/points/1 - 跨教师删除返回403")
    void deletePoint_crossTeacher_forbidden_403() throws Exception {
        when(knowledgePointService.getById(1L)).thenReturn(samplePoint());
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(delete("/knowledge/points/1").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(knowledgePointService, never()).removeById(eq(1L));
    }

    @Test
    @DisplayName("POST /knowledge/relations - 跨教师知识点建边返回403")
    void createRelation_crossTeacher_forbidden_403() throws Exception {
        when(knowledgePointService.getById(1L)).thenReturn(samplePoint());
        when(knowledgePointService.getById(2L)).thenReturn(samplePoint());
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(post("/knowledge/relations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":1,\"targetId\":2,\"relationType\":\"RELATED_TO\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(relationService, never()).createRelation(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("DELETE /knowledge/relations/1 - 跨教师删边返回403")
    void deleteRelation_crossTeacher_forbidden_403() throws Exception {
        when(relationService.getById(1L)).thenReturn(sampleRelation());
        when(knowledgePointService.getById(1L)).thenReturn(samplePoint());
        when(knowledgePointService.getById(2L)).thenReturn(samplePoint());
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(delete("/knowledge/relations/1").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(relationService, never()).deleteRelation(eq(1L));
    }

    // ==================== 入参收实体加固（批次 3B-3） ====================

    @Test
    @DisplayName("POST /knowledge/points - 注入 id/createdAt 一律忽略")
    void createPoint_ignoresInjectedServerFields() throws Exception {
        when(knowledgePointService.save(any())).thenReturn(true);

        mockMvc.perform(post("/knowledge/points").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":777,\"createdAt\":\"2026-01-01T00:00:00\",\"name\":\"知识点\",\"courseId\":1}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk());

        ArgumentCaptor<KnowledgePoint> captor = ArgumentCaptor.forClass(KnowledgePoint.class);
        verify(knowledgePointService).save(captor.capture());
        assertNull(captor.getValue().getId());
        assertNull(captor.getValue().getCreatedAt());
    }

    @Test
    @DisplayName("PUT /knowledge/points/1 - 注入 courseId 被丢弃，改用既有归属（防跨课程搬运）")
    void updatePoint_courseIdInjection_isDropped() throws Exception {
        KnowledgePoint existing = samplePoint();
        when(knowledgePointService.getById(1L)).thenReturn(existing);
        when(knowledgePointService.updateById(any())).thenReturn(true);

        mockMvc.perform(put("/knowledge/points/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":777,\"courseId\":99,\"name\":\"改名\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk());

        ArgumentCaptor<KnowledgePoint> captor = ArgumentCaptor.forClass(KnowledgePoint.class);
        verify(knowledgePointService).updateById(captor.capture());
        assertEquals(1L, captor.getValue().getCourseId().longValue(), "归属只认库里既有课程");
        assertEquals(1L, captor.getValue().getId().longValue(), "主键恒取路径变量");
    }
}
