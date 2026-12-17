package com.aicourse.assessment.api;
import com.aicourse.ai.domain.AiGenerationPolicy;
import com.aicourse.learning.domain.QuestionPracticeService;
import com.aicourse.ai.api.QuestionAiController;

import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.knowledge.domain.KnowledgePointRelationService;
import com.aicourse.assessment.api.QuestionController;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.ai.domain.AIService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.model.QuestionBankStatisticsVO;
import com.aicourse.assessment.model.QuestionStatsVO;
import com.aicourse.assessment.model.QuestionUsagesVO;
import com.aicourse.assessment.model.QuestionVersionVO;
import com.aicourse.assessment.model.TeacherQuestionVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.mockito.ArgumentCaptor;

import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * QuestionController 接口测试（升级版）。
 * 将「伪覆盖弱断言」改造为真实业务断言：对每个 endpoint 依赖的 service 方法打桩返回合理业务对象，
 * 断言 HTTP 200 + ApiResponse.code=200 + 关键字段透传（jsonPath），并 verify 路由正确委托与参数透传。
 */
@WebMvcTest({QuestionController.class, QuestionCommandController.class, QuestionAiController.class})
// 3E-03C：引入真实用例层，让既有 service/ACL 打桩与 wrapper 断言继续作用于真实编排
@Import({com.aicourse.shared.security.QuestionAccessSupport.class,
        com.aicourse.assessment.application.QuestionBankApplicationService.class,
        com.aicourse.knowledge.application.KnowledgePointApplicationService.class})
class QuestionControllerTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.knowledge.domain.KnowledgePointRelationService knowledgePointRelationService;

    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService courseEnrollmentService;

    @MockitoBean
    private com.aicourse.course.domain.CourseService courseService;

    @MockitoBean
    private com.aicourse.shared.security.KnowledgeAccessSupport knowledgeAccessSupport;

    @MockitoBean
    private QuestionService questionService;
    @MockitoBean
    private AIService aiService;
    @MockitoBean
    private com.aicourse.knowledge.domain.KnowledgePointService knowledgePointService;
    @MockitoBean
    private com.aicourse.ai.domain.AiGenerationPolicy aiGenerationPolicy;
    @MockitoBean
    private CourseAccessControl courseAccessControl;
    @MockitoBean
    private com.aicourse.learning.domain.QuestionPracticeService questionPracticeService;

    /** L1-07：追溯用例层单独打桩，控制器只验证路由与响应封装。 */
    @MockitoBean
    private com.aicourse.assessment.application.QuestionTraceApplicationService questionTraceApplicationService;

    /**
     * 治理开关缺省即「允许」（与 {@code AiGenerationPolicy} 口径一致，缺省必须等于现状）：
     * 既有出题用例的行为不因此改变；被禁用的用例在自身内部覆盖该桩。
     */
    @BeforeEach
    void allowAiGenerationByDefault() {
        lenient().when(aiGenerationPolicy.isTeacherQuestionGenerationEnabled()).thenReturn(true);
        // Mockito 对 List 返回值默认给空集合；本测试统一按「校级/不限制」口径处理，
        // 课程收口用例在各自测试内单独打桩。
        lenient().when(courseAccessControl.readableCourseIds(any())).thenReturn(null);
        // LambdaQueryWrapper 的列名与参数在 getSqlSegment() 时才落地，先注册实体元数据
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Question.class);
    }

    /** 触发 wrapper 生成 SQL 片段并取出参数值（等价于真实 SQL 的过滤条件）。 */
    private static Collection<Object> wrapperParams(Wrapper<?> wrapper) {
        assertTrue(wrapper != null, "查询条件 wrapper 不得为 null");
        AbstractWrapper<?, ?, ?> aw = (AbstractWrapper<?, ?, ?>) wrapper;
        aw.getSqlSegment();
        return aw.getParamNameValuePairs().values();
    }

    private Question sampleQuestion() {
        Question q = new Question();
        q.setId(1L);
        q.setCourseId(1L);
        q.setType("SINGLE");
        return q;
    }

    @Test
    @DisplayName("GET /questions?page=1&size=1&courseId=1&type=test&difficulty=test - 返回200且data.list为数组")
    void list_authorized_returns_success() throws Exception {
        when(questionService.page(any(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        mockMvc.perform(get("/questions?page=1&size=1&courseId=1&type=test&difficulty=test").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list").isArray());
        verify(questionService).page(any(), any());
    }

    @SuppressWarnings("unchecked")
    @Test
    @DisplayName("GET /questions?keyword=闭包 - 关键词进入题干 LIKE 条件")
    void list_keyword_buildsLikeFilter() throws Exception {
        when(questionService.page(any(), any())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        mockMvc.perform(get("/questions?keyword=闭包").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        ArgumentCaptor<Wrapper<Question>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(questionService).page(any(), captor.capture());
        Collection<Object> params = wrapperParams(captor.getValue());
        assertTrue(params.stream().anyMatch(v -> v != null && v.toString().contains("闭包")),
                "关键词需进入 LIKE 条件，实际=" + params);
    }

    @Test
    @DisplayName("GET /questions?page=1&size=1&courseId=1&type=test&difficulty=test - 未认证返回401")
    void list_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/questions?page=1&size=1&courseId=1&type=test&difficulty=test"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /questions/1 - 返回200且data透传题目id")
    void getById_authorized_returns_success() throws Exception {
        when(questionService.getById(any())).thenReturn(sampleQuestion());
        mockMvc.perform(get("/questions/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(questionService).getById(eq(1L));
    }

    @Test
    @DisplayName("GET /questions/1 - 未认证返回401")
    void getById_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/questions/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/create - TEACHER角色返回200且data透传创建题目")
    void create_authorized_returns_success() throws Exception {
        when(questionService.createQuestion(any())).thenReturn(sampleQuestion());
        mockMvc.perform(post("/questions/create").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"题干\",\"courseId\":1,\"type\":\"SINGLE_CHOICE\"}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(questionService).createQuestion(any(Question.class));
    }

    @Test
    @DisplayName("POST /questions/create - 缺 courseId 返回400（DTO 创建组校验）")
    void create_missingCourseId_returns400() throws Exception {
        mockMvc.perform(post("/questions/create").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"题干\"}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isBadRequest());
        verify(questionService, never()).createQuestion(any(Question.class));
    }

    @Test
    @DisplayName("POST /questions/create - JSON 列字段按文本原样透传")
    void create_jsonColumnFieldsPassThrough() throws Exception {
        when(questionService.createQuestion(any())).thenReturn(sampleQuestion());
        mockMvc.perform(post("/questions/create").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"题干\",\"courseId\":1,"
                                + "\"options\":\"[\\\"A. 甲\\\",\\\"B. 乙\\\"]\","
                                + "\"correctAnswers\":\"[\\\"A\\\",\\\"B\\\"]\","
                                + "\"knowledgePoints\":\"[]\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk());
        verify(questionService).createQuestion(argThat(q ->
                "[\"A. 甲\",\"B. 乙\"]".equals(q.getOptions())
                        && "[\"A\",\"B\"]".equals(q.getCorrectAnswers())
                        && "[]".equals(q.getKnowledgePoints())));
    }

    @Test
    @DisplayName("POST /questions/create - 未认证返回401")
    void create_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/questions/create").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/create - STUDENT角色返回403")
    void create_student_forbidden_403() throws Exception {
        // 载荷必须是合法入参：DTO 校验在方法调用前执行，非法载荷会先得到 400，测不到角色闸门
        mockMvc.perform(post("/questions/create").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"题干\",\"courseId\":1,\"type\":\"SINGLE_CHOICE\"}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /questions/generate-by-ai - TEACHER角色返回200且data透传题目")
    void generateByAI_authorized_returns_success() throws Exception {
        when(questionService.generateByAI(any(), any(), any(), any())).thenReturn(sampleQuestion());
        mockMvc.perform(post("/questions/generate-by-ai").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\",\"knowledgePointNames\":\"x\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(questionService).generateByAI(eq(1L), eq("SINGLE"), eq("EASY"), any());
    }

    @Test
    @DisplayName("POST /questions/generate-by-ai - 未认证返回401")
    void generateByAI_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/questions/generate-by-ai").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/generate-by-ai - STUDENT角色返回403")
    void generateByAI_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/questions/generate-by-ai").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /questions/1/review - TEACHER角色返回200且正确委托reviewQuestion")
    void review_authorized_returns_success() throws Exception {
        when(questionService.getById(1L)).thenReturn(sampleQuestion());
        doNothing().when(questionService).reviewQuestion(any(), anyBoolean());
        mockMvc.perform(post("/questions/1/review").contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(questionService).reviewQuestion(eq(1L), eq(true), any(), eq(1L));
    }

    @Test
    @DisplayName("POST /questions/1/review - 未认证返回401")
    void review_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/questions/1/review").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/1/review - STUDENT角色返回403")
    void review_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/questions/1/review").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /questions/1/copy - TEACHER角色返回200且data透传复制题目")
    void copy_authorized_returns_success() throws Exception {
        when(questionService.getById(1L)).thenReturn(sampleQuestion());
        when(questionService.copyQuestion(any())).thenReturn(sampleQuestion());
        mockMvc.perform(post("/questions/1/copy").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(questionService).copyQuestion(eq(1L));
    }

    @Test
    @DisplayName("POST /questions/1/copy - 未认证返回401")
    void copy_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/questions/1/copy"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/1/copy - STUDENT角色返回403")
    void copy_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/questions/1/copy").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("GET /questions/search?... - 返回200且data.list为数组")
    void search_authorized_returns_success() throws Exception {
        when(questionService.searchQuestions(any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());
        mockMvc.perform(get("/questions/search?courseId=1&type=test&difficulty=test&keyword=test&page=1&size=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.list").isArray());
        verify(questionService).searchQuestions(any(), any(), any(), any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("GET /questions/search?... - 未认证返回401")
    void search_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/questions/search?courseId=1&type=test&difficulty=test&keyword=test&page=1&size=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /questions/random?... - 返回200且data为数组")
    void randomSelect_authorized_returns_success() throws Exception {
        when(questionService.randomSelect(any(), any(), any(), anyInt())).thenReturn(List.of(sampleQuestion()));
        mockMvc.perform(get("/questions/random?courseId=1&type=test&difficulty=test&count=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(questionService).randomSelect(eq(1L), any(), any(), eq(1));
    }

    @Test
    @DisplayName("GET /questions/random?... - 未认证返回401")
    void randomSelect_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/questions/random?courseId=1&type=test&difficulty=test&count=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/generate-by-ai - 出题治理总闸关闭时403且不触达生成（D3 收口）")
    void generateByAI_policyDisabled_returns_403() throws Exception {
        when(aiGenerationPolicy.isTeacherQuestionGenerationEnabled()).thenReturn(false);
        mockMvc.perform(post("/questions/generate-by-ai").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(questionService, never()).generateByAI(any(), any(), any(), any());
    }

    @Test
    @DisplayName("GET /questions/random - 未选课学生跨课程取题403且不触达查询（U2 收口）")
    void randomSelect_studentNotEnrolled_forbidden_403() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程"))
                .when(questionPracticeService).assertPracticeAllowed(eq(1L), any());
        mockMvc.perform(get("/questions/random?courseId=1&count=1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
        verify(questionService, never()).randomSelect(any(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("GET /questions/kp/1 - 返回200且data为数组")
    void getByKnowledgePoint_authorized_returns_success() throws Exception {
        when(questionService.getByKnowledgePoint(any())).thenReturn(List.of(sampleQuestion()));
        mockMvc.perform(get("/questions/kp/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(questionService).getByKnowledgePoint(eq(1L));
    }

    @Test
    @DisplayName("GET /questions/kp/1 - 未认证返回401")
    void getByKnowledgePoint_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/questions/kp/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /questions/statistics - 返回总题数与今日新增")
    void bankStatistics_authorized_returns_success() throws Exception {
        when(questionService.getBankStatistics()).thenReturn(new QuestionBankStatisticsVO(213L, 5L));
        mockMvc.perform(get("/questions/statistics").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.totalCount").value(213))
                .andExpect(jsonPath("$.data.todayCount").value(5));
        verify(questionService).getBankStatistics();
    }

    @Test
    @DisplayName("GET /questions/statistics - 未认证返回401")
    void bankStatistics_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/questions/statistics"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /questions/1/stats - 返回200且data透传统计")
    void getStats_authorized_returns_success() throws Exception {
        when(questionService.getById(any())).thenReturn(sampleQuestion());
        when(questionService.getQuestionStats(any())).thenReturn(
                new QuestionStatsVO(1L, 5, null, "MEDIUM", "SINGLE", null, true, null));
        mockMvc.perform(get("/questions/1/stats").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.questionId").value(1))
                .andExpect(jsonPath("$.data.usageCount").value(5));
        verify(questionService).getQuestionStats(eq(1L));
    }

    @Test
    @DisplayName("GET /questions/1/stats - 未认证返回401")
    void getStats_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/questions/1/stats"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /questions/error-prone?courseId=1&limit=1 - 返回200且data为数组")
    void errorProne_authorized_returns_success() throws Exception {
        when(questionService.getErrorProneQuestions(any(), anyInt())).thenReturn(List.of(sampleQuestion()));
        mockMvc.perform(get("/questions/error-prone?courseId=1&limit=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(questionService).getErrorProneQuestions(eq(1L), eq(1));
    }

    @Test
    @DisplayName("GET /questions/error-prone?courseId=1&limit=1 - 未认证返回401")
    void errorProne_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/questions/error-prone?courseId=1&limit=1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions - TEACHER角色返回200且正确委托createQuestion")
    void createBasic_authorized_returns_success() throws Exception {
        when(questionService.createQuestion(any())).thenReturn(sampleQuestion());
        mockMvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"题干\",\"courseId\":1,\"type\":\"SINGLE_CHOICE\"}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists());
        verify(questionService).createQuestion(any(Question.class));
    }

    @Test
    @DisplayName("POST /questions - JSON 文本原样落库（QuestionSaveDTO 契约：String 入参不做二次规范化）")
    void createBasic_keepsJsonTextAsIs() throws Exception {
        when(questionService.createQuestion(any())).thenReturn(sampleQuestion());
        mockMvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"题干\",\"courseId\":1,\"type\":\"MULTIPLE_CHOICE\","
                                + "\"correctAnswers\":\"[\\\"A\\\",\\\"B\\\"]\","
                                + "\"options\":\"[\\\"选项1\\\",\\\"选项2\\\"]\","
                                + "\"knowledgePoints\":\"[\\\"闭包\\\"]\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        ArgumentCaptor<Question> captor = ArgumentCaptor.forClass(Question.class);
        verify(questionService).createQuestion(captor.capture());
        Question saved = captor.getValue();
        assertEquals("[\"A\",\"B\"]", saved.getCorrectAnswers(), "JSON 文本必须原样落库");
        assertEquals("[\"选项1\",\"选项2\"]", saved.getOptions());
        assertEquals("[\"闭包\"]", saved.getKnowledgePoints());
    }

    @Test
    @DisplayName("POST /questions - 缺 courseId 返回 400 且不落库（Create 组必填校验）")
    void createBasic_missingCourseId_returns400() throws Exception {
        mockMvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"题干\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        verify(questionService, never()).createQuestion(any(Question.class));
    }

    @Test
    @DisplayName("POST /questions - options 传数组返回 400（契约要求字符串式 JSON 文本）")
    void createBasic_optionsNotText_returns400() throws Exception {
        mockMvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"题干\",\"courseId\":1,\"type\":\"SINGLE_CHOICE\",\"options\":[\"A. 选项一\"]}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        verify(questionService, never()).createQuestion(any(Question.class));
    }

    @Test
    @DisplayName("PUT /questions/1 - 更新忽略客户端 courseId，且 content 必填（QuestionSaveDTO 契约）")
    void update_keepsStoredCourseOwnership() throws Exception {
        Question existing = sampleQuestion();
        existing.setCourseId(9L);
        when(questionService.getById(1L)).thenReturn(existing);
        when(questionService.updateQuestion(any())).thenReturn(true);

        mockMvc.perform(put("/questions/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"更新后的题干\",\"courseId\":123,\"explanation\":\"解析\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk());

        ArgumentCaptor<Question> captor = ArgumentCaptor.forClass(Question.class);
        verify(questionService).updateQuestion(captor.capture());
        assertEquals(9L, captor.getValue().getCourseId(), "课程归属必须取库内值");
        assertEquals("解析", captor.getValue().getExplanation());
    }

    @Test
    @DisplayName("POST /questions - 未认证返回401")
    void createBasic_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions - STUDENT角色返回403")
    void createBasic_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/questions").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"题干\",\"courseId\":1,\"type\":\"SINGLE_CHOICE\"}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PUT /questions/1 - TEACHER角色返回200且data透传更新题目")
    void update_authorized_returns_success() throws Exception {
        when(questionService.updateQuestion(any())).thenReturn(true);
        when(questionService.getById(any())).thenReturn(sampleQuestion());
        mockMvc.perform(put("/questions/1").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"题干\"}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(1));
        verify(questionService).updateQuestion(any(Question.class));
        verify(questionService, times(2)).getById(eq(1L));
    }

    @Test
    @DisplayName("PUT /questions/1 - 未认证返回401")
    void update_unauthorized_returns_401() throws Exception {
        mockMvc.perform(put("/questions/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PUT /questions/1 - STUDENT角色返回403")
    void update_student_forbidden_403() throws Exception {
        mockMvc.perform(put("/questions/1").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /questions/1 - TEACHER角色返回200且正确委托deleteQuestion")
    void delete_authorized_returns_success() throws Exception {
        when(questionService.getById(1L)).thenReturn(sampleQuestion());
        when(questionService.deleteQuestion(any(Long.class))).thenReturn(true);
        mockMvc.perform(delete("/questions/1").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(questionService).deleteQuestion(eq(1L));
    }

    @Test
    @DisplayName("DELETE /questions/1 - 未认证返回401")
    void delete_unauthorized_returns_401() throws Exception {
        mockMvc.perform(delete("/questions/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("DELETE /questions/1 - STUDENT角色返回403")
    void delete_student_forbidden_403() throws Exception {
        mockMvc.perform(delete("/questions/1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /questions/ai-generate - TEACHER角色返回200且data透传生成结果")
    void generateByAIBasic_authorized_returns_success() throws Exception {
        when(aiService.generateQuestion(any(), any(), any(), anyInt())).thenReturn("generated-text");
        mockMvc.perform(post("/questions/ai-generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\"}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.questions").value("generated-text"));
        verify(aiService).generateQuestion(eq(1L), eq("SINGLE"), eq("EASY"), eq(1));
    }

    @Test
    @DisplayName("POST /questions/ai-generate - 未认证返回401")
    void generateByAIBasic_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/questions/ai-generate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/ai-generate - STUDENT角色返回403")
    void generateByAIBasic_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/questions/ai-generate").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /questions/generate-by-ai/batch - TEACHER角色返回200且data为数组")
    void generateBatchByAI_authorized_returns_success() throws Exception {
        when(questionService.generateBatchByAI(any(), any(), any(), any(), anyInt(), any())).thenReturn(List.of(sampleQuestion()));
        mockMvc.perform(post("/questions/generate-by-ai/batch").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\",\"count\":1}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray());
        verify(questionService).generateBatchByAI(eq(1L), eq("SINGLE"), eq("EASY"), any(), eq(1), eq(1L));
    }

    @Test
    @DisplayName("POST /questions/generate-by-ai/batch - 未认证返回401")
    void generateBatchByAI_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/questions/generate-by-ai/batch").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/generate-by-ai/batch - STUDENT角色返回403")
    void generateBatchByAI_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/questions/generate-by-ai/batch").contentType(MediaType.APPLICATION_JSON).content("{}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    // ==================== 角色矩阵：限制教师出题权限（治理开关） ====================

    @Test
    @DisplayName("治理开关关闭：TEACHER 出题返回 403，且不得委托生成（阴性对照：不只是状态码）")
    void generateByAIBasic_disabledForTeacher_returns403() throws Exception {
        when(aiGenerationPolicy.isTeacherQuestionGenerationEnabled()).thenReturn(false);
        mockMvc.perform(post("/questions/ai-generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\"}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(aiService, never()).generateQuestion(any(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("治理开关关闭：ADMIN 不受限，仍可出题（治理者保留能力）")
    void generateByAIBasic_disabledButAdmin_returns200() throws Exception {
        when(aiGenerationPolicy.isTeacherQuestionGenerationEnabled()).thenReturn(false);
        when(aiService.generateQuestion(any(), any(), any(), anyInt())).thenReturn("admin-text");
        mockMvc.perform(post("/questions/ai-generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\"}").with(withUser(9L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.questions").value("admin-text"));
    }

    @Test
    @DisplayName("治理开关关闭：批量出题入口同样 403，且不得落库（两个入口必须同口径）")
    void generateBatchByAI_disabledForTeacher_returns403() throws Exception {
        when(aiGenerationPolicy.isTeacherQuestionGenerationEnabled()).thenReturn(false);
        mockMvc.perform(post("/questions/generate-by-ai/batch").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\",\"count\":1}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(questionService, never()).generateBatchByAI(any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    @DisplayName("逐人名单（V10 修订）：被点名限制的教师出题 403，且不得委托生成")
    void generateByAIBasic_userRestricted_returns403() throws Exception {
        when(aiGenerationPolicy.isUserRestricted(1L)).thenReturn(true);
        mockMvc.perform(post("/questions/ai-generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\"}").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verify(aiService, never()).generateQuestion(any(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("逐人名单：即使被点名，ADMIN 仍不受限（治理者保留能力，判定优先级如实钉住）")
    void generateByAIBasic_restrictedAdmin_returns200() throws Exception {
        when(aiGenerationPolicy.isUserRestricted(9L)).thenReturn(true);
        when(aiService.generateQuestion(any(), any(), any(), anyInt())).thenReturn("admin-text");
        mockMvc.perform(post("/questions/ai-generate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"courseId\":1,\"type\":\"SINGLE\",\"difficulty\":\"EASY\"}").with(withUser(9L, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.questions").value("admin-text"));
    }

    @Test
    @DisplayName("POST /questions/batch-import - TEACHER角色返回200且data透传导入数量")
    void batchImport_authorized_returns_success() throws Exception {
        when(questionService.batchImport(any(), any())).thenReturn(1);
        mockMvc.perform(post("/questions/batch-import").contentType(MediaType.APPLICATION_JSON).content("[]").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.imported").value(1));
        verify(questionService).batchImport(any(), eq(1L));
    }

    @Test
    @DisplayName("POST /questions/batch-import - 未认证返回401")
    void batchImport_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/questions/batch-import").contentType(MediaType.APPLICATION_JSON).content("[]"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /questions/batch-import - STUDENT角色返回403")
    void batchImport_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/questions/batch-import").contentType(MediaType.APPLICATION_JSON).content("[]").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /questions - 跨教师课程创建返回403")
    void createBasic_crossTeacher_forbidden_403() throws Exception {
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(post("/questions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"题干\",\"courseId\":1,\"type\":\"SINGLE_CHOICE\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(questionService, never()).createQuestion(any(Question.class));
    }

    @Test
    @DisplayName("PUT /questions/1 - 跨教师更新返回403")
    void update_crossTeacher_forbidden_403() throws Exception {
        when(questionService.getById(1L)).thenReturn(sampleQuestion());
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(put("/questions/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"越权更新\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(questionService, never()).updateQuestion(any(Question.class));
    }

    @Test
    @DisplayName("DELETE /questions/1 - 跨教师删除返回403")
    void delete_crossTeacher_forbidden_403() throws Exception {
        when(questionService.getById(1L)).thenReturn(sampleQuestion());
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(delete("/questions/1").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(questionService, never()).deleteQuestion(1L);
    }

    @Test
    @DisplayName("POST /questions/1/review - 跨教师审核返回403")
    void review_crossTeacher_forbidden_403() throws Exception {
        when(questionService.getById(1L)).thenReturn(sampleQuestion());
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(post("/questions/1/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approved\":true}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(questionService, never()).reviewQuestion(anyLong(), anyBoolean(), any(), any());
    }

    @Test
    @DisplayName("POST /questions/1/copy - 跨教师复制返回403")
    void copy_crossTeacher_forbidden_403() throws Exception {
        when(questionService.getById(1L)).thenReturn(sampleQuestion());
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程"))
                .when(courseAccessControl).assertCanManageCourseForWrite(eq(1L), any());
        mockMvc.perform(post("/questions/1/copy").with(withUser(1L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(questionService, never()).copyQuestion(1L);
    }

    /**
     * 入参收实体回归：批量导入用 {@code QuestionSaveDTO} 接收，请求体里的 id/createdBy/usageCount/correctRate
     * 等实体服务端字段必须被挡掉，只落到业务字段；否则一次导入即可伪造统计数或指定主键。
     */
    @Test
    @DisplayName("POST /questions/batch-import - 注入 id/createdBy/usageCount/correctRate 一律忽略")
    void batchImport_ignoresInjectedServerFields() throws Exception {
        when(questionService.batchImport(anyList(), anyLong())).thenReturn(1);
        String body = "[{\"id\":777,\"createdBy\":999,\"usageCount\":99,\"correctRate\":100,"
                + "\"courseId\":4007,\"content\":\"题干\",\"type\":\"single\",\"correctAnswers\":\"A\"}]";
        mockMvc.perform(post("/questions/batch-import").contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.imported").value(1));

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(questionService).batchImport(captor.capture(), eq(1L));
        @SuppressWarnings("unchecked")
        List<Question> importedList = captor.getValue();
        Question imported = importedList.get(0);
        assertNull(imported.getId(), "主键不能被请求体指定");
        assertNull(imported.getCreatedBy(), "创建人由 service 写入");
        assertNull(imported.getUsageCount(), "使用次数是服务端统计字段");
        assertNull(imported.getCorrectRate(), "正确率是服务端统计字段");
        assertEquals(4007L, imported.getCourseId().longValue());
        assertEquals("题干", imported.getContent());
    }

    /**
     * 批量导入保持「单条不合法只跳过、不整批 400」的既有语义：DTO 不做 Bean Validation 级联。
     */
    @Test
    @DisplayName("POST /questions/batch-import - 单条缺题干仍返回200，交给 service 跳过")
    void batchImport_invalidItem_isSkippedNotRejected() throws Exception {
        when(questionService.batchImport(anyList(), anyLong())).thenReturn(0);
        mockMvc.perform(post("/questions/batch-import").contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"courseId\":4007}]").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.total").value(1));
    }

    // ===== L1-07：题目引用反查与版本 =====

    @Test
    @DisplayName("GET /questions/1/usages - 返回作业/章节测验/试卷三类分解")
    void usages_returnsBreakdown() throws Exception {
        QuestionUsagesVO usages = new QuestionUsagesVO(3, 1, 1, 1, List.of(
                new QuestionUsagesVO.Item(QuestionUsagesVO.SOURCE_TASK, 21L, "第一次作业", 4178L, "计算机网络", "进行中"),
                new QuestionUsagesVO.Item(QuestionUsagesVO.SOURCE_CHAPTER_QUIZ, 7204301L, "第1章测验", 4178L, "计算机网络", "章节测验"),
                new QuestionUsagesVO.Item(QuestionUsagesVO.SOURCE_EXAM_PAPER, 31L, "期中试卷", 4178L, "计算机网络", "已发布")));
        when(questionTraceApplicationService.usages(eq(1L), any())).thenReturn(usages);

        mockMvc.perform(get("/questions/1/usages").with(withUser(9L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.taskCount").value(1))
                .andExpect(jsonPath("$.data.chapterQuizCount").value(1))
                .andExpect(jsonPath("$.data.examPaperCount").value(1))
                .andExpect(jsonPath("$.data.items[0].sourceType").value("TASK"))
                .andExpect(jsonPath("$.data.items[0].sourceTitle").value("第一次作业"));

        verify(questionTraceApplicationService).usages(eq(1L), any());
    }

    @Test
    @DisplayName("GET /questions/1/usages - 学生返回403")
    void usages_student_forbidden_403() throws Exception {
        mockMvc.perform(get("/questions/1/usages").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(questionTraceApplicationService);
    }

    @Test
    @DisplayName("GET /questions/1/versions - latest 标记最新一版")
    void versions_returnsLatestFlag() throws Exception {
        QuestionVersionVO latest = new QuestionVersionVO(2, null, 9L, "改后题干", "SINGLE_CHOICE", null, "MEDIUM", true);
        QuestionVersionVO older = new QuestionVersionVO(1, null, 9L, "原题干", "SINGLE_CHOICE", null, "MEDIUM", false);
        when(questionTraceApplicationService.versions(eq(1L), any())).thenReturn(List.of(latest, older));

        mockMvc.perform(get("/questions/1/versions").with(withUser(9L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].versionNo").value(2))
                .andExpect(jsonPath("$.data[0].latest").value(true))
                .andExpect(jsonPath("$.data[1].content").value("原题干"))
                .andExpect(jsonPath("$.data[1].latest").value(false));
    }

    @Test
    @DisplayName("POST /questions/1/versions/1/restore - 透传版本号并返回还原后的题目")
    void restore_passesVersionNo() throws Exception {
        Question restored = sampleQuestion();
        restored.setContent("原题干");
        when(questionTraceApplicationService.restore(eq(1L), eq(1), any()))
                .thenReturn(TeacherQuestionVO.from(restored));

        mockMvc.perform(post("/questions/1/versions/1/restore").with(withUser(9L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.content").value("原题干"));

        verify(questionTraceApplicationService).restore(eq(1L), eq(1), any());
    }

    @Test
    @DisplayName("DELETE /questions/1 - 被引用时 400 并给出分解，不落删")
    void delete_referenced_returns_400() throws Exception {
        when(questionService.getById(1L)).thenReturn(sampleQuestion());
        doThrow(new BusinessException(ApiCode.BAD_REQUEST, "该题仍被引用（作业 1 / 章节测验 0 / 试卷 0），请先解除引用后再删除"))
                .when(questionTraceApplicationService).assertDeletable(1L);

        mockMvc.perform(delete("/questions/1").with(withUser(9L, "TEACHER")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("该题仍被引用（作业 1 / 章节测验 0 / 试卷 0），请先解除引用后再删除"));

        verify(questionService, never()).deleteQuestion(anyLong());
    }
}
