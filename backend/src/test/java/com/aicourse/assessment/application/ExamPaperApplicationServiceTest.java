package com.aicourse.assessment.application;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.command.AutoComposeDTO;
import com.aicourse.assessment.api.dto.ExamPaperSaveDTO;
import com.aicourse.assessment.model.command.ExamQuestionBatchDTO;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.ActivityVisibilityGuard;
import com.aicourse.shared.security.ExamPaperAccessControl;
import com.aicourse.learning.domain.ActivityTargetService;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.domain.ExamQuestionService;
import com.aicourse.assessment.domain.ExamSessionService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.model.ExamKnowledgeAnalysisVO;
import com.aicourse.assessment.model.ExamKnowledgePointStatVO;
import com.aicourse.assessment.model.ExamPaperQuestionVO;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

/**
 * 试卷域用例编排（3E-03A）。
 *
 * <p>盯三件事：① 建卷/改卷的动作顺序（授权先于落库、可见范围归一化在落库之前）；
 * ② 删卷的 409 保护；③ 题目读取的答案裁剪与批量取题（原 N+1 已改批量，但顺序与缺失跳过语义不变）。</p>
 */
class ExamPaperApplicationServiceTest {

    private ExamPaperService examPaperService;
    private ExamQuestionService examQuestionService;
    private QuestionService questionService;
    private ExamSessionService examSessionService;
    private ExamPaperAccessControl examPaperAccessControl;
    private CourseService courseService;
    private CourseChapterService courseChapterService;
    private ChapterKnowledgePointService chapterKnowledgePointService;
    private ActivityVisibilityGuard activityVisibilityGuard;
    private ActivityTargetService activityTargetService;

    private ExamPaperApplicationService service;
    private Authentication teacher;
    private Authentication student;

    @BeforeEach
    void setUp() {
        // LambdaQueryWrapper 的列名与参数在 getSqlSegment() 时才落地，先注册实体元数据
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ExamPaper.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ExamSession.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ExamQuestion.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Question.class);
        examPaperService = mock(ExamPaperService.class);
        examQuestionService = mock(ExamQuestionService.class);
        questionService = mock(QuestionService.class);
        examSessionService = mock(ExamSessionService.class);
        examPaperAccessControl = mock(ExamPaperAccessControl.class);
        courseService = mock(CourseService.class);
        courseChapterService = mock(CourseChapterService.class);
        chapterKnowledgePointService = mock(ChapterKnowledgePointService.class);
        activityVisibilityGuard = mock(ActivityVisibilityGuard.class);
        activityTargetService = mock(ActivityTargetService.class);
        service = new ExamPaperApplicationService(examPaperService, examQuestionService, questionService,
                examSessionService, examPaperAccessControl, courseService, courseChapterService,
                chapterKnowledgePointService, activityVisibilityGuard, activityTargetService);
        teacher = new UsernamePasswordAuthenticationToken(20L, "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_TEACHER")));
        student = new UsernamePasswordAuthenticationToken(10L, "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    }

    // ------------------------------------------------ 建卷

    @Test
    @DisplayName("建卷：授权 → 创建者取登录身份 → 归一化可见范围 → 落库 → 回写目标教学班")
    void create_runsOrchestrationInOrder() {
        ExamPaperSaveDTO dto = saveDTO(9L, "ALL");
        when(activityTargetService.normalizeAndValidate(isNull(), eq(9L), eq("ALL"), isNull(), eq(true)))
                .thenReturn("COURSE");

        ExamPaper paper = service.create(dto, teacher);

        verify(examPaperAccessControl).assertCanCompose(9L, teacher);
        assertEquals(20L, paper.getCreatorId());
        assertEquals("COURSE", paper.getVisibility(), "落库前必须用服务端归一化后的可见范围");
        verify(examPaperService).save(any(ExamPaper.class));
        verify(activityTargetService).replaceExamPaperTargets(isNull(), eq("COURSE"), isNull());
    }

    @Test
    @DisplayName("建卷：授权失败时不得落库、不得回写目标")
    void create_authorizationFailure_stopsBeforeWrite() {
        ExamPaperSaveDTO dto = saveDTO(9L, "ALL");
        org.mockito.Mockito.doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权组卷"))
                .when(examPaperAccessControl).assertCanCompose(9L, teacher);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(dto, teacher));

        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
        verify(examPaperService, never()).save(any());
        verify(activityTargetService, never()).replaceExamPaperTargets(any(), any(), any());
    }

    @Test
    @DisplayName("建卷：管理员指定教学班可见范围时被拦（WP6）")
    void create_adminCannotScopeTeachingClasses() {
        ExamPaperSaveDTO dto = saveDTO(9L, "CLASSES");
        dto.setTeachingClassIds(List.of(3L));

        service.create(dto, teacher);

        verify(activityVisibilityGuard).assertNotAdmin(teacher);
    }

    // ------------------------------------------------ 改卷

    @Test
    @DisplayName("改卷：未触碰目标教学班时不做范围校验、不回写")
    void update_withoutTargets_skipsScopeWork() {
        ExamPaperSaveDTO dto = saveDTO(9L, null);
        ExamPaper existing = paper(1L, 9L);
        when(examPaperService.getById(1L)).thenReturn(existing);
        when(examPaperService.updateExamPaper(eq(1L), any())).thenReturn(existing);

        service.update(1L, dto, teacher);

        verify(activityTargetService, never()).normalizeAndValidate(any(), any(), any(), any(), any(Boolean.class));
        verify(activityTargetService, never()).replaceExamPaperTargets(any(), any(), any());
        verify(examPaperService).updateExamPaper(eq(1L), any());
    }

    @Test
    @DisplayName("改卷：触碰可见范围时用「旧卷可见范围」作为兜底再归一化")
    void update_touchingTargets_normalizesAgainstExistingVisibility() {
        ExamPaperSaveDTO dto = saveDTO(9L, null);
        dto.setTeachingClassIds(List.of(3L));
        ExamPaper existing = paper(1L, 9L);
        existing.setVisibility("COURSE");
        when(examPaperService.getById(1L)).thenReturn(existing);
        when(activityTargetService.normalizeAndValidate(eq(1L), eq(9L), eq("COURSE"), eq(List.of(3L)), eq(true)))
                .thenReturn("CLASSES");
        when(examPaperService.updateExamPaper(eq(1L), any())).thenReturn(existing);

        service.update(1L, dto, teacher);

        verify(activityVisibilityGuard).assertNotAdmin(teacher);
        verify(activityTargetService).replaceExamPaperTargets(eq(1L), eq("CLASSES"), eq(List.of(3L)));
    }

    // ------------------------------------------------ 删卷 / 归档

    @Test
    @DisplayName("删卷：已有考试记录时 409，不物理删除")
    void delete_withSessions_conflicts() {
        when(examPaperService.getById(1L)).thenReturn(paper(1L, 9L));
        when(examSessionService.count(any(Wrapper.class))).thenReturn(3L);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.delete(1L, teacher));

        assertEquals(ApiCode.CONFLICT, ex.getCode());
        assertTrue(ex.getMessage().contains("3 条考试记录"));
        verify(examPaperService, never()).removeById(anyLong());
    }

    @Test
    @DisplayName("删卷：无考试记录时执行物理删除")
    void delete_withoutSessions_removes() {
        when(examPaperService.getById(1L)).thenReturn(paper(1L, 9L));
        when(examSessionService.count(any(Wrapper.class))).thenReturn(0L);

        service.delete(1L, teacher);

        verify(examPaperService).removeById(1L);
    }

    @Test
    @DisplayName("归档：归属校验后调服务层归档，并回读最新实体")
    void archive_reloadsAfterTransition() {
        ExamPaper archived = paper(1L, 9L);
        when(examPaperService.getById(1L)).thenReturn(paper(1L, 9L), archived);

        ExamPaper result = service.archive(1L, teacher);

        assertNotNull(result);
        verify(examPaperService).archiveExamPaper(1L);
    }

    // ------------------------------------------------ 审核流转

    @Test
    @DisplayName("提交审核：管理员被拦（管理员只能走 /approve）")
    void publish_adminBlocked() {
        Authentication admin = new UsernamePasswordAuthenticationToken(1L, "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
        org.mockito.Mockito.doThrow(new BusinessException(ApiCode.FORBIDDEN, "管理员不得直接发布"))
                .when(activityVisibilityGuard).assertNotAdmin(admin);

        assertThrows(BusinessException.class, () -> service.publish(1L, admin));
        verify(examPaperService, never()).submitExamPaperForReview(anyLong());
    }

    // ------------------------------------------------ 题目读取

    @Test
    @DisplayName("题目读取：学生只拿作答字段（去标准答案/解析），且批量取题不吃 N+1")
    void listQuestions_studentGetsMaskedQuestions() {
        ExamPaper paper = paper(1L, 9L);
        when(examPaperService.getById(1L)).thenReturn(paper);
        ExamQuestion row = new ExamQuestion();
        row.setId(11L);
        row.setQuestionId(9L);
        row.setOrderIndex(1);
        row.setPoints(new java.math.BigDecimal("5"));
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(List.of(row));
        Question q = question(9L);
        q.setCorrectAnswers("A");
        q.setExplanation("因为 A");
        when(questionService.listByIds(any())).thenReturn(List.of(q));

        List<ExamPaperQuestionVO> result = service.listQuestions(1L, student);

        assertEquals(1, result.size());
        Question projected = result.get(0).getQuestion();
        assertEquals(9L, projected.getId());
        org.junit.jupiter.api.Assertions.assertNull(projected.getCorrectAnswers(), "学生不得拿到标准答案");
        org.junit.jupiter.api.Assertions.assertNull(projected.getExplanation(), "学生不得拿到解析");
        verify(questionService).listByIds(any());
        verify(questionService, never()).getById(anyLong());
    }

    @Test
    @DisplayName("题目读取：学生访问未发布草稿返回404，且不查题目")
    void listQuestions_studentDraft_returns404() {
        ExamPaper paper = paper(1L, 9L);
        paper.setStatus("DRAFT");
        when(examPaperService.getById(1L)).thenReturn(paper);

        assertThrows(com.aicourse.shared.web.exception.BusinessException.class,
                () -> service.listQuestions(1L, student));
        verify(examQuestionService, never()).list(any(Wrapper.class));
    }

    @Test
    @DisplayName("题目读取：教师拿到完整题目；题目缺失的行被跳过")
    void listQuestions_teacherGetsFullQuestionsAndSkipsMissing() {
        when(examPaperService.getById(1L)).thenReturn(paper(1L, 9L));
        ExamQuestion present = new ExamQuestion();
        present.setId(11L);
        present.setQuestionId(9L);
        present.setOrderIndex(1);
        present.setPoints(new java.math.BigDecimal("5"));
        ExamQuestion missing = new ExamQuestion();
        missing.setId(12L);
        missing.setQuestionId(404L);
        missing.setOrderIndex(2);
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(List.of(present, missing));
        Question q = question(9L);
        q.setCorrectAnswers("A");
        when(questionService.listByIds(any())).thenReturn(List.of(q));

        List<ExamPaperQuestionVO> result = service.listQuestions(1L, teacher);

        assertEquals(1, result.size(), "题目缺失的行必须跳过而不是抛异常");
        assertEquals("A", result.get(0).getQuestion().getCorrectAnswers());
    }

    @Test
    @DisplayName("题目读取：试卷不存在时 404")
    void listQuestions_paperMissing_404() {
        when(examPaperService.getById(1L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.listQuestions(1L, teacher));

        assertEquals(ApiCode.NOT_FOUND, ex.getCode());
        verify(examQuestionService, never()).list(any(Wrapper.class));
    }

    // ------------------------------------------------ 列表

    @Test
    @DisplayName("列表：学生强制只看已发布；courseName 批量回填")
    void listByParams_studentOnlyPublished_andCourseNamesFilled() {
        ExamPaper p = paper(1L, 9L);
        Page<ExamPaper> page = new Page<>(1, 10);
        page.setRecords(List.of(p));
        page.setTotal(1);
        when(examPaperService.page(any(), any())).thenReturn(page);
        Course course = new Course();
        course.setId(9L);
        course.setName("数据结构");
        when(courseService.listByIds(any())).thenReturn(List.of(course));

        Page<ExamPaper> result = service.listByParams(1, 10, 9L, null, "DRAFT", "数据", student);

        assertEquals("数据结构", result.getRecords().get(0).getCourseName(), "courseName 必须回填");
        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(examPaperService).page(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        java.util.Collection<Object> params = captor.getValue() instanceof com.baomidou.mybatisplus.core.conditions.AbstractWrapper
                ? ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue())
                    .getParamNameValuePairs().values()
                : java.util.List.of();
        assertTrue(sql.contains("status"), "学生列表必须带 status 过滤，实际 SQL 片段=" + sql);
        assertTrue(params.contains("PUBLISHED"), "学生列表的状态过滤值必须是 PUBLISHED，实际参数=" + params);
    }

    // ------------------------------------------------ 组卷 / 复制

    @Test
    @DisplayName("自动组卷：按目标课程授权后调服务层")
    void autoCompose_checksComposePermission() {
        AutoComposeDTO dto = new AutoComposeDTO();
        dto.setCourseId(9L);
        when(examPaperService.autoComposeExamPaper(eq(dto), eq(20L))).thenReturn(paper(2L, 9L));

        ExamPaper result = service.autoCompose(dto, 20L, teacher);

        assertEquals(2L, result.getId());
        verify(examPaperAccessControl).assertCanCompose(eq(9L), eq(teacher));
    }

    @Test
    @DisplayName("按章节组卷：校验章节归属并把章节知识点写入覆盖名单")
    void autoCompose_chapterScope_resolvesKnowledgePoints() {
        AutoComposeDTO dto = new AutoComposeDTO();
        dto.setCourseId(9L);
        dto.setScope("CHAPTER");
        dto.setChapterId(3L);
        CourseChapter chapter = new CourseChapter();
        chapter.setId(3L);
        chapter.setCourseId(9L);
        chapter.setTitle("网络层");
        when(courseChapterService.getById(3L)).thenReturn(chapter);
        KnowledgePoint point = new KnowledgePoint();
        point.setId(31L);
        point.setName("IP 协议");
        when(chapterKnowledgePointService.getPointsByChapter(3L)).thenReturn(List.of(point));
        when(examPaperService.autoComposeExamPaper(eq(dto), eq(20L))).thenReturn(paper(2L, 9L));

        service.autoCompose(dto, 20L, teacher);

        assertEquals(List.of("IP 协议"), dto.getKnowledgePointNames());
        assertEquals("网络层 · 章节测验", dto.getTitle());
        assertTrue(dto.getDescription().contains("网络层"));
    }

    @Test
    @DisplayName("按章节组卷：章节无知识点时拒绝，不退化为整门课随机抽题")
    void autoCompose_chapterWithoutKnowledgePoints_rejects() {
        AutoComposeDTO dto = new AutoComposeDTO();
        dto.setCourseId(9L);
        dto.setScope("CHAPTER");
        dto.setChapterId(3L);
        CourseChapter chapter = new CourseChapter();
        chapter.setId(3L);
        chapter.setCourseId(9L);
        when(courseChapterService.getById(3L)).thenReturn(chapter);
        when(chapterKnowledgePointService.getPointsByChapter(3L)).thenReturn(List.of());

        assertThrows(BusinessException.class, () -> service.autoCompose(dto, 20L, teacher));
        verify(examPaperService, never()).autoComposeExamPaper(any(), anyLong());
    }

    @Test
    @DisplayName("学情回流：只统计已阅卷会话，按知识点聚合得分率并把薄弱点排前")
    void knowledgeAnalysis_aggregatesGradedSessions() {
        ExamPaper paper = paper(2L, 9L);
        paper.setTitle("期中卷");
        when(examPaperService.getById(2L)).thenReturn(paper);
        ExamQuestion first = new ExamQuestion();
        first.setQuestionId(11L);
        first.setPoints(new BigDecimal("10"));
        ExamQuestion second = new ExamQuestion();
        second.setQuestionId(12L);
        second.setPoints(new BigDecimal("10"));
        when(examQuestionService.list(org.mockito.ArgumentMatchers.<Wrapper<ExamQuestion>>any()))
                .thenReturn(List.of(first, second));
        Question firstQuestion = new Question();
        firstQuestion.setId(11L);
        firstQuestion.setKnowledgePoints("[\"IP 协议\"]");
        Question secondQuestion = new Question();
        secondQuestion.setId(12L);
        secondQuestion.setKnowledgePoints("[\"路由算法\"]");
        when(questionService.listByIds(any())).thenReturn(List.of(firstQuestion, secondQuestion));
        ExamSession session = new ExamSession();
        session.setQuestionScores("{\"11\":10,\"12\":0}");
        when(examSessionService.list(org.mockito.ArgumentMatchers.<Wrapper<ExamSession>>any()))
                .thenReturn(List.of(session));

        ExamKnowledgeAnalysisVO result = service.knowledgeAnalysis(2L, teacher);

        assertEquals(1, result.getGradedSessionCount());
        assertEquals(2, result.getKnowledgePoints().size());
        assertEquals("路由算法", result.getKnowledgePoints().get(0).getKnowledgePoint());
        assertEquals(0, result.getKnowledgePoints().get(0).getScoreRate().compareTo(BigDecimal.ZERO));
        assertEquals("IP 协议", result.getKnowledgePoints().get(1).getKnowledgePoint());
        assertEquals(0, result.getKnowledgePoints().get(1).getScoreRate().compareTo(new BigDecimal("100")));
    }

    @Test
    @DisplayName("学情回流：兼容历史逗号分隔、带引号与以 [ 开头的脏标签")
    void knowledgeAnalysis_normalizesLegacyKnowledgeTags() {
        ExamPaper paper = paper(2L, 9L);
        when(examPaperService.getById(2L)).thenReturn(paper);
        ExamQuestion first = new ExamQuestion();
        first.setQuestionId(11L);
        first.setPoints(new BigDecimal("10"));
        ExamQuestion second = new ExamQuestion();
        second.setQuestionId(12L);
        second.setPoints(new BigDecimal("10"));
        ExamQuestion third = new ExamQuestion();
        third.setQuestionId(13L);
        third.setPoints(new BigDecimal("10"));
        when(examQuestionService.list(org.mockito.ArgumentMatchers.<Wrapper<ExamQuestion>>any()))
                .thenReturn(List.of(first, second, third));
        Question firstQuestion = new Question();
        firstQuestion.setId(11L);
        firstQuestion.setKnowledgePoints("IP 协议, 路由算法");
        Question secondQuestion = new Question();
        secondQuestion.setId(12L);
        secondQuestion.setKnowledgePoints("[分层模型");
        Question thirdQuestion = new Question();
        thirdQuestion.setId(13L);
        thirdQuestion.setKnowledgePoints("\"拥塞控制\"");
        when(questionService.listByIds(any()))
                .thenReturn(List.of(firstQuestion, secondQuestion, thirdQuestion));
        ExamSession session = new ExamSession();
        session.setQuestionScores("{\"11\":10,\"12\":0,\"13\":5}");
        when(examSessionService.list(org.mockito.ArgumentMatchers.<Wrapper<ExamSession>>any()))
                .thenReturn(List.of(session));

        ExamKnowledgeAnalysisVO result = service.knowledgeAnalysis(2L, teacher);

        assertEquals(4, result.getKnowledgePoints().size());
        assertEquals(0, findPoint(result, "IP 协议").getScoreRate().compareTo(new BigDecimal("100")));
        assertEquals(0, findPoint(result, "路由算法").getScoreRate().compareTo(new BigDecimal("100")));
        assertEquals(0, findPoint(result, "分层模型").getScoreRate().compareTo(BigDecimal.ZERO));
        assertEquals(0, findPoint(result, "拥塞控制").getScoreRate().compareTo(new BigDecimal("50")));
    }

    private static ExamKnowledgePointStatVO findPoint(ExamKnowledgeAnalysisVO result, String name) {
        return result.getKnowledgePoints().stream()
                .filter(point -> name.equals(point.getKnowledgePoint()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未聚合知识点: " + name));
    }

    @Test
    @DisplayName("按章节组卷：缺 chapterId 或章节不属课程时拒绝")
    void autoCompose_chapterScope_rejectsInvalidChapter() {
        AutoComposeDTO missingId = new AutoComposeDTO();
        missingId.setCourseId(9L);
        missingId.setScope("CHAPTER");
        assertThrows(BusinessException.class, () -> service.autoCompose(missingId, 20L, teacher));

        AutoComposeDTO wrongCourse = new AutoComposeDTO();
        wrongCourse.setCourseId(9L);
        wrongCourse.setScope("CHAPTER");
        wrongCourse.setChapterId(3L);
        CourseChapter chapter = new CourseChapter();
        chapter.setId(3L);
        chapter.setCourseId(8L);
        when(courseChapterService.getById(3L)).thenReturn(chapter);
        assertThrows(BusinessException.class, () -> service.autoCompose(wrongCourse, 20L, teacher));
        verify(examPaperService, never()).autoComposeExamPaper(any(), anyLong());
    }

    @Test
    @DisplayName("按章节组卷：显式知识点与标题优先，不被章节默认值覆盖")
    void autoCompose_chapterScope_keepsExplicitOverrides() {
        AutoComposeDTO dto = new AutoComposeDTO();
        dto.setCourseId(9L);
        dto.setScope("CHAPTER");
        dto.setChapterId(3L);
        dto.setTitle("自定义标题");
        dto.setDescription("自定义描述");
        dto.setKnowledgePointNames(List.of("指定点"));
        CourseChapter chapter = new CourseChapter();
        chapter.setId(3L);
        chapter.setCourseId(9L);
        chapter.setTitle("网络层");
        when(courseChapterService.getById(3L)).thenReturn(chapter);
        when(examPaperService.autoComposeExamPaper(eq(dto), eq(20L))).thenReturn(paper(2L, 9L));

        service.autoCompose(dto, 20L, teacher);

        assertEquals(List.of("指定点"), dto.getKnowledgePointNames());
        assertEquals("自定义标题", dto.getTitle());
        assertEquals("自定义描述", dto.getDescription());
        verify(chapterKnowledgePointService, never()).getPointsByChapter(anyLong());
    }

    @Test
    @DisplayName("学情回流：无题目无会话时返回空结构而不是报错")
    void knowledgeAnalysis_emptyPaper_returnsEmptyStructure() {
        ExamPaper paper = paper(2L, 9L);
        when(examPaperService.getById(2L)).thenReturn(paper);
        when(examQuestionService.list(org.mockito.ArgumentMatchers.<Wrapper<ExamQuestion>>any()))
                .thenReturn(List.of());
        when(examSessionService.list(org.mockito.ArgumentMatchers.<Wrapper<ExamSession>>any()))
                .thenReturn(List.of());

        ExamKnowledgeAnalysisVO result = service.knowledgeAnalysis(2L, teacher);

        assertEquals(0, result.getQuestionCount());
        assertEquals(0, result.getGradedSessionCount());
        assertTrue(result.getKnowledgePoints().isEmpty());
    }

    @Test
    @DisplayName("学情回流：损坏的得分快照跳过，未标知识点与零满分题不伪造掌握")
    void knowledgeAnalysis_toleratesCorruptAndUnmappedData() {
        ExamPaper paper = paper(2L, 9L);
        when(examPaperService.getById(2L)).thenReturn(paper);
        ExamQuestion first = new ExamQuestion();
        first.setQuestionId(11L);
        first.setPoints(new BigDecimal("10"));
        ExamQuestion second = new ExamQuestion();
        second.setQuestionId(12L);
        ExamQuestion third = new ExamQuestion();
        third.setQuestionId(13L);
        third.setPoints(new BigDecimal("5"));
        when(examQuestionService.list(org.mockito.ArgumentMatchers.<Wrapper<ExamQuestion>>any()))
                .thenReturn(List.of(first, second, third));
        Question firstQuestion = new Question();
        firstQuestion.setId(11L);
        firstQuestion.setKnowledgePoints("A，B");
        Question secondQuestion = new Question();
        secondQuestion.setId(12L);
        secondQuestion.setKnowledgePoints("B");
        Question thirdQuestion = new Question();
        thirdQuestion.setId(13L);
        when(questionService.listByIds(any())).thenReturn(List.of(firstQuestion, secondQuestion, thirdQuestion));
        ExamSession corrupt = new ExamSession();
        corrupt.setQuestionScores("not-json");
        ExamSession valid = new ExamSession();
        valid.setQuestionScores("{\"11\":-2,\"12\":5}");
        when(examSessionService.list(org.mockito.ArgumentMatchers.<Wrapper<ExamSession>>any()))
                .thenReturn(List.of(corrupt, valid));

        ExamKnowledgeAnalysisVO result = service.knowledgeAnalysis(2L, teacher);

        assertEquals(2, result.getGradedSessionCount());
        assertEquals(1, result.getUnmappedQuestionCount());
        assertEquals(2, result.getKnowledgePoints().size());
        assertTrue(result.getKnowledgePoints().stream().allMatch(point -> point.getScoreRate() != null));
    }

    @Test
    @DisplayName("复制：源卷不可管理时拒绝复制（否则可借复制拿到他人标准答案）")
    void copy_requiresManageOnSource() {
        when(examPaperService.getById(1L)).thenReturn(paper(1L, 9L));
        org.mockito.Mockito.doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权复制"))
                .when(examPaperAccessControl).assertCanManage(any(), eq(teacher));

        assertThrows(BusinessException.class, () -> service.copy(1L, "副本", teacher));
        verify(examPaperService, never()).copyExamPaper(anyLong(), anyString());
    }

    // ------------------------------------------------ helpers

    private static ExamPaperSaveDTO saveDTO(Long courseId, String visibility) {
        ExamPaperSaveDTO dto = new ExamPaperSaveDTO();
        dto.setTitle("期中测验");
        dto.setCourseId(courseId);
        dto.setVisibility(visibility);
        return dto;
    }

    private static ExamPaper paper(Long id, Long courseId) {
        ExamPaper paper = new ExamPaper();
        paper.setId(id);
        paper.setCourseId(courseId);
        paper.setStatus("PUBLISHED");
        return paper;
    }

    private static Question question(Long id) {
        Question q = new Question();
        q.setId(id);
        q.setContent("题干");
        return q;
    }
}
