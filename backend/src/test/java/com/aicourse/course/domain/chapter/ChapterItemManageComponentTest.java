package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.domain.chapter.ChapterItemRules;
import com.aicourse.course.model.command.ChapterItemReorderDTO;
import com.aicourse.course.model.command.ChapterItemSaveDTO;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.assessment.model.Question;
import com.aicourse.storage.model.Resource;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.domain.TaskService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 教师端章节任务点编排（V46）：载荷校验、引用绑定、删除解绑、排序归属。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChapterItemManageComponentTest {

    private static final Long COURSE = 10L;
    private static final Long CHAPTER = 1L;
    private static final Long TEACHER = 7L;

    @Mock private CourseChapterService chapterService;
    @Mock private ChapterItemMapper itemMapper;
    @Mock private ChapterItemReconcileComponent reconcile;
    @Mock private ResourceService resourceService;
    @Mock private TaskService taskService;
    @Mock private QuestionService questionService;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private LegacyCompletionBackfillComponent legacyBackfill;
    @InjectMocks private ChapterItemManageComponent component;

    private final ObjectMapper json = new ObjectMapper();
    private Authentication auth;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ChapterItem.class);
        TableInfoHelper.initTableInfo(assistant, CourseChapter.class);
        TableInfoHelper.initTableInfo(assistant, Resource.class);
        TableInfoHelper.initTableInfo(assistant, Task.class);
        auth = new UsernamePasswordAuthenticationToken(TEACHER, null,
                List.of(new SimpleGrantedAuthority("ROLE_TEACHER")));

        CourseChapter chapter = new CourseChapter();
        chapter.setId(CHAPTER);
        chapter.setCourseId(COURSE);
        chapter.setTitle("第1章");
        when(chapterService.getById(CHAPTER)).thenReturn(chapter);
        when(reconcile.nextOrderIndex(CHAPTER)).thenReturn(3);
        when(itemMapper.insert(any(ChapterItem.class))).thenReturn(1);
    }

    private ChapterItemSaveDTO dto(String type) {
        ChapterItemSaveDTO dto = new ChapterItemSaveDTO();
        dto.setItemType(type);
        return dto;
    }

    private Resource resource(Long id, Long courseId, String fileName, String fileType) {
        Resource resource = new Resource();
        resource.setId(id);
        resource.setCourseId(courseId);
        resource.setFileName(fileName);
        resource.setFileType(fileType);
        return resource;
    }

    private Question question(Long id, String type, String score) {
        Question question = new Question();
        question.setId(id);
        question.setCourseId(COURSE);
        question.setType(type);
        question.setIsActive(true);
        question.setScore(new BigDecimal(score));
        return question;
    }

    @Test
    @DisplayName("新增图文-默认不计任务点、停留阈值 60 秒、归属与创建人由服务端写入")
    void createPage_defaults() {
        ChapterItemSaveDTO dto = dto(ChapterItem.TYPE_PAGE);
        dto.setContent("<p>正文</p>");

        ChapterItem saved = component.create(CHAPTER, dto, auth);

        ArgumentCaptor<ChapterItem> captor = ArgumentCaptor.forClass(ChapterItem.class);
        verify(itemMapper).insert(captor.capture());
        assertEquals(CHAPTER, captor.getValue().getChapterId());
        assertEquals(COURSE, captor.getValue().getCourseId(), "课程由章节解析，不取客户端入参");
        assertEquals(TEACHER, captor.getValue().getCreatedBy());
        assertEquals(3, captor.getValue().getOrderIndex(), "未传排序时排到章末");
        assertFalse(captor.getValue().getIsTaskPoint());
        assertEquals(60, captor.getValue().getRequiredValue());
        assertTrue(captor.getValue().getIsPublished());
        assertFalse(captor.getValue().getFromLegacyContent());
        verify(courseAccessControl).assertCanManageCourseForWrite(COURSE, auth);
    }

    @Test
    @DisplayName("新增视频-非视频资料 / 跨课程资料一律拒绝")
    void createVideo_rejectsInvalidResource() {
        when(resourceService.getById(55L)).thenReturn(resource(55L, COURSE, "讲义.pdf", "application/pdf"));
        ChapterItemSaveDTO pdf = dto(ChapterItem.TYPE_VIDEO);
        pdf.setResourceId(55L);
        BusinessException ex = assertThrows(BusinessException.class, () -> component.create(CHAPTER, pdf, auth));
        assertEquals("所选资料不是视频，请改用「文档」类型", ex.getMessage());

        when(resourceService.getById(56L)).thenReturn(resource(56L, 99L, "别的课.mp4", "video/mp4"));
        ChapterItemSaveDTO foreign = dto(ChapterItem.TYPE_VIDEO);
        foreign.setResourceId(56L);
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, foreign, auth));

        verify(itemMapper, never()).insert(any(ChapterItem.class));
    }

    @Test
    @DisplayName("新增视频-默认计入任务点、观看阈值 90%，并把资料绑到本章")
    void createVideo_bindsResource() {
        Resource lecture = resource(55L, COURSE, "Lecture.mp4", "video/mp4");
        when(resourceService.getById(55L)).thenReturn(lecture);
        ChapterItemSaveDTO dto = dto(ChapterItem.TYPE_VIDEO);
        dto.setResourceId(55L);

        ChapterItem saved = component.create(CHAPTER, dto, auth);

        assertTrue(saved.getIsTaskPoint());
        assertEquals(90, saved.getRequiredValue());
        assertEquals("Lecture.mp4", saved.getTitle(), "未填标题时取文件名");
        assertEquals(CHAPTER, lecture.getChapterId());
        verify(resourceService).updateById(lecture);
    }

    @Test
    @DisplayName("新增章节测验-主观题 / 停用题 / 跨课程题拒绝，且必须计入任务点")
    void createQuiz_validatesQuestions() {
        Question essay = question(101L, "ESSAY", "10");
        when(questionService.listByIds(any())).thenReturn(List.of(essay));
        ChapterItemSaveDTO bad = dto(ChapterItem.TYPE_QUIZ);
        bad.setQuestionIds(List.of(101L));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.create(CHAPTER, bad, auth));
        assertEquals("章节测验只支持单选 / 多选 / 判断 / 填空，暂不支持主观题", ex.getMessage());

        ChapterItemSaveDTO empty = dto(ChapterItem.TYPE_QUIZ);
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, empty, auth));

        Question inactive = question(102L, "SINGLE_CHOICE", "5");
        inactive.setIsActive(false);
        when(questionService.listByIds(any())).thenReturn(List.of(inactive));
        ChapterItemSaveDTO disabled = dto(ChapterItem.TYPE_QUIZ);
        disabled.setQuestionIds(List.of(102L));
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, disabled, auth));

        verify(itemMapper, never()).insert(any(ChapterItem.class));
    }

    @Test
    @DisplayName("新增章节测验-题目有序落库、分值缺省取题目分值、作业与测验的任务点不可关闭")
    void createQuiz_persistsPayload() throws Exception {
        when(questionService.listByIds(any())).thenReturn(List.of(
                question(101L, "SINGLE_CHOICE", "10"), question(102L, "TRUE_FALSE", "3")));
        ChapterItemSaveDTO dto = dto(ChapterItem.TYPE_QUIZ);
        dto.setQuestionIds(List.of(101L, 102L));
        dto.setIsTaskPoint(false);
        dto.setMaxAttempts(3);

        ChapterItem saved = component.create(CHAPTER, dto, auth);

        assertEquals(json.readTree("[101,102]"), json.readTree(saved.getQuestionIds()));
        Map<Long, BigDecimal> scores = json.readValue(saved.getQuestionScores(),
                new TypeReference<Map<Long, BigDecimal>>() {
                });
        assertEquals(0, BigDecimal.valueOf(10).compareTo(scores.get(101L)));
        assertEquals(0, BigDecimal.valueOf(3).compareTo(scores.get(102L)));
        assertTrue(saved.getIsTaskPoint(), "章节测验恒为任务点");
        assertNull(saved.getRequiredValue());
        assertEquals(3, saved.getMaxAttempts());
        assertEquals("章节测验", saved.getTitle());
    }

    @Test
    @DisplayName("资料已挂在别的章节-不另起一行，接管既有任务点并搬到本章")
    void create_adoptsExistingItemForSameResource() {
        Resource lecture = resource(55L, COURSE, "Lecture.mp4", "video/mp4");
        when(resourceService.getById(55L)).thenReturn(lecture);
        ChapterItem existing = new ChapterItem();
        existing.setId(900L);
        existing.setResourceId(55L);
        existing.setChapterId(77L);
        existing.setItemType(ChapterItem.TYPE_DOCUMENT);
        when(itemMapper.selectOne(any())).thenReturn(existing);
        when(itemMapper.selectById(900L)).thenReturn(existing);
        ChapterItemSaveDTO dto = dto(ChapterItem.TYPE_VIDEO);
        dto.setResourceId(55L);

        ChapterItem saved = component.create(CHAPTER, dto, auth);

        assertEquals(900L, saved.getId(), "复用既有任务点，学生进度不丢");
        assertEquals(CHAPTER, saved.getChapterId());
        assertEquals(ChapterItem.TYPE_VIDEO, saved.getItemType());
        verify(itemMapper, never()).insert(any(ChapterItem.class));
        verify(itemMapper).updateById(existing);
    }

    @Test
    @DisplayName("修改-类型不可更改；可空字段按列显式写入（清空标题不会被 updateById 跳过）")
    void update_rejectsTypeChangeAndClearsNullableColumns() {
        ChapterItem stored = new ChapterItem();
        stored.setId(5L);
        stored.setChapterId(CHAPTER);
        stored.setCourseId(COURSE);
        stored.setItemType(ChapterItem.TYPE_PAGE);
        stored.setTitle("旧标题");
        stored.setContent("旧正文");
        when(itemMapper.selectById(5L)).thenReturn(stored);

        ChapterItemSaveDTO wrong = dto(ChapterItem.TYPE_VIDEO);
        wrong.setResourceId(55L);
        assertThrows(BusinessException.class, () -> component.update(5L, wrong, auth));

        ChapterItemSaveDTO page = dto(ChapterItem.TYPE_PAGE);
        page.setContent("<p>新正文</p>");
        component.update(5L, page, auth);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<ChapterItem>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(itemMapper).update(isNull(), captor.capture());
        String sql = captor.getValue().getSqlSet();
        assertTrue(sql.contains("content") && sql.contains("title"), "可空字段必须出现在 SET 子句里");
        assertFalse(Pattern.compile("(^|,)\\s*id=").matcher(sql).find(), "主键不得被改写");
        verify(itemMapper, never()).updateById(any(ChapterItem.class));
    }

    @Test
    @DisplayName("删除-引用型任务点解除资料 / 作业的章节归属，否则对账会把它补回来")
    void delete_unbindsReferences() {
        ChapterItem video = new ChapterItem();
        video.setId(5L);
        video.setChapterId(CHAPTER);
        video.setResourceId(55L);
        video.setItemType(ChapterItem.TYPE_VIDEO);
        when(itemMapper.selectById(5L)).thenReturn(video);
        when(resourceService.getById(55L)).thenReturn(resource(55L, COURSE, "Lecture.mp4", "video/mp4"));

        component.delete(5L, auth);

        verify(itemMapper).deleteById(5L);
        verify(resourceService).update(any(LambdaUpdateWrapper.class));
        verify(chapterService, never()).update(any());
    }

    @Test
    @DisplayName("删除-旧正文迁入的图文被删时同步清空旧正文")
    void delete_legacyPageClearsLegacyContent() {
        ChapterItem legacy = new ChapterItem();
        legacy.setId(5L);
        legacy.setChapterId(CHAPTER);
        legacy.setItemType(ChapterItem.TYPE_PAGE);
        legacy.setFromLegacyContent(true);
        when(itemMapper.selectById(5L)).thenReturn(legacy);

        component.delete(5L, auth);

        verify(chapterService).update(any(LambdaUpdateWrapper.class));
        verify(resourceService, never()).update(any());
    }

    @Test
    @DisplayName("排序-只接受本章任务点；越界任务点整批拒绝")
    void reorder_rejectsForeignItem() {
        ChapterItem own = new ChapterItem();
        own.setId(5L);
        own.setChapterId(CHAPTER);
        ChapterItem foreign = new ChapterItem();
        foreign.setId(6L);
        foreign.setChapterId(99L);
        when(itemMapper.selectById(5L)).thenReturn(own);
        when(itemMapper.selectById(6L)).thenReturn(foreign);
        ChapterItemReorderDTO dto = new ChapterItemReorderDTO();
        ChapterItemReorderDTO.OrderItem a = new ChapterItemReorderDTO.OrderItem();
        a.setId(5L);
        a.setOrderIndex(0);
        ChapterItemReorderDTO.OrderItem b = new ChapterItemReorderDTO.OrderItem();
        b.setId(6L);
        b.setOrderIndex(1);
        dto.setOrderList(List.of(a, b));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.reorder(CHAPTER, dto, auth));

        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        verify(itemMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("章节不存在-404，且不进入权限判定之后的写路径")
    void missingChapter_notFound() {
        when(chapterService.getById(404L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.create(404L, dto(ChapterItem.TYPE_PAGE), auth));

        assertEquals(ApiCode.NOT_FOUND, ex.getCode());
        verify(itemMapper, never()).insert(any(ChapterItem.class));
    }

    @Test
    @DisplayName("任务点阈值夹取-教师填 200% 或 0 秒也不会落库为不可完成的条件")
    void requiredValueIsClamped() {
        ChapterItemSaveDTO video = dto(ChapterItem.TYPE_VIDEO);
        video.setResourceId(55L);
        video.setRequiredValue(200);
        when(resourceService.getById(55L)).thenReturn(resource(55L, COURSE, "Lecture.mp4", "video/mp4"));

        assertEquals(ChapterItemRules.MAX_VIDEO_PERCENT,
                component.create(CHAPTER, video, auth).getRequiredValue());
    }

    // ------------------------------------------------------------------ 载荷校验与引用变更

    private Task task(Long id, Long courseId) {
        Task task = new Task();
        task.setId(id);
        task.setCourseId(courseId);
        task.setTitle("作业" + id);
        return task;
    }

    @Test
    @DisplayName("新增-类型缺失 400；类型大小写与空白归一；空标题存 null、未传正文存空串")
    void create_normalizesType() {
        BusinessException noType = assertThrows(BusinessException.class,
                () -> component.create(CHAPTER, dto(null), auth));
        assertEquals("任务点类型不合法", noType.getMessage());

        ChapterItemSaveDTO page = dto(" page ");
        page.setTitle("   ");
        ChapterItem saved = component.create(CHAPTER, page, auth);
        assertEquals(ChapterItem.TYPE_PAGE, saved.getItemType());
        assertNull(saved.getTitle());
        assertEquals("", saved.getContent());
    }

    @Test
    @DisplayName("新增文档-未选 / 不存在的资料 400；文档默认 60 秒、不计任务点，可显式不发布")
    void createDocument_validation() {
        assertThrows(BusinessException.class,
                () -> component.create(CHAPTER, dto(ChapterItem.TYPE_DOCUMENT), auth));
        ChapterItemSaveDTO missing = dto(ChapterItem.TYPE_VIDEO);
        missing.setResourceId(77L);
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, missing, auth));

        Resource bound = resource(56L, COURSE, "讲义.pdf", "application/pdf");
        bound.setChapterId(CHAPTER);
        when(resourceService.getById(56L)).thenReturn(bound);
        ChapterItemSaveDTO document = dto(ChapterItem.TYPE_DOCUMENT);
        document.setResourceId(56L);
        document.setIsPublished(false);
        document.setOrderIndex(0);

        ChapterItem saved = component.create(CHAPTER, document, auth);

        assertFalse(saved.getIsTaskPoint());
        assertEquals(60, saved.getRequiredValue());
        assertFalse(saved.getIsPublished());
        assertEquals(0, saved.getOrderIndex());
        assertEquals("讲义.pdf", saved.getTitle());
        verify(resourceService, never()).updateById(any(Resource.class));
    }

    @Test
    @DisplayName("新增作业-未选 / 不存在 / 跨课程 400；合法时标题取作业名、恒计入任务点、已绑本章不再写库")
    void createAssignment_validation() {
        assertThrows(BusinessException.class,
                () -> component.create(CHAPTER, dto(ChapterItem.TYPE_ASSIGNMENT), auth));
        ChapterItemSaveDTO missing = dto(ChapterItem.TYPE_ASSIGNMENT);
        missing.setTaskId(77L);
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, missing, auth));
        when(taskService.getById(21L)).thenReturn(task(21L, 99L));
        ChapterItemSaveDTO foreign = dto(ChapterItem.TYPE_ASSIGNMENT);
        foreign.setTaskId(21L);
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, foreign, auth));

        Task own = task(22L, COURSE);
        own.setChapterId(CHAPTER);
        when(taskService.getById(22L)).thenReturn(own);
        ChapterItemSaveDTO dto = dto(ChapterItem.TYPE_ASSIGNMENT);
        dto.setTaskId(22L);
        dto.setIsTaskPoint(false);

        ChapterItem saved = component.create(CHAPTER, dto, auth);

        assertTrue(saved.getIsTaskPoint(), "作业恒为任务点");
        assertEquals("作业22", saved.getTitle());
        assertNull(saved.getRequiredValue());
        verify(taskService, never()).updateById(any(Task.class));
    }

    @Test
    @DisplayName("新增章节测验-显式分值优先并保留两位小数；题目缺分值时按 5 分；重复与空 ID 被剔除")
    void createQuiz_scores() throws Exception {
        Question unscored = question(101L, "SINGLE_CHOICE", "10");
        unscored.setScore(null);
        Question fill = question(102L, "FILL_BLANK", "3");
        fill.setScore(null);
        when(questionService.listByIds(any())).thenReturn(List.of(unscored, fill));
        ChapterItemSaveDTO dto = dto(ChapterItem.TYPE_QUIZ);
        dto.setQuestionIds(Arrays.asList(101L, 102L, 101L, null));
        dto.setQuestionScores(Map.of(101L, new BigDecimal("7.5")));

        ChapterItem saved = component.create(CHAPTER, dto, auth);

        assertEquals(json.readTree("[101,102]"), json.readTree(saved.getQuestionIds()));
        Map<Long, BigDecimal> scores = json.readValue(saved.getQuestionScores(),
                new TypeReference<Map<Long, BigDecimal>>() {
                });
        assertEquals(new BigDecimal("7.50"), scores.get(101L));
        assertEquals(new BigDecimal("5.00"), scores.get(102L), "题目自身没有分值时缺省 5 分");
        assertEquals(0, saved.getMaxAttempts(), "未传次数即不限次");
    }

    @Test
    @DisplayName("新增章节测验-分值越界、题目缺失 / 跨课程、超过 100 题、负次数的处置")
    void createQuiz_limits() {
        when(questionService.listByIds(any())).thenReturn(List.of(question(101L, "SINGLE_CHOICE", "10")));
        ChapterItemSaveDTO zero = dto(ChapterItem.TYPE_QUIZ);
        zero.setQuestionIds(List.of(101L));
        zero.setQuestionScores(Map.of(101L, BigDecimal.ZERO));
        BusinessException ex = assertThrows(BusinessException.class, () -> component.create(CHAPTER, zero, auth));
        assertEquals("题目分值须在 0–100 之间", ex.getMessage());
        ChapterItemSaveDTO huge = dto(ChapterItem.TYPE_QUIZ);
        huge.setQuestionIds(List.of(101L));
        huge.setQuestionScores(Map.of(101L, new BigDecimal("100.01")));
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, huge, auth));

        ChapterItemSaveDTO missing = dto(ChapterItem.TYPE_QUIZ);
        missing.setQuestionIds(List.of(104L));
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, missing, auth));
        Question foreignQuestion = question(103L, "SINGLE_CHOICE", "5");
        foreignQuestion.setCourseId(99L);
        when(questionService.listByIds(any())).thenReturn(List.of(foreignQuestion));
        ChapterItemSaveDTO foreign = dto(ChapterItem.TYPE_QUIZ);
        foreign.setQuestionIds(List.of(103L));
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, foreign, auth));

        ChapterItemSaveDTO tooMany = dto(ChapterItem.TYPE_QUIZ);
        tooMany.setQuestionIds(LongStream.rangeClosed(1, ChapterItemRules.MAX_QUIZ_QUESTIONS + 1).boxed().toList());
        assertThrows(BusinessException.class, () -> component.create(CHAPTER, tooMany, auth));

        when(questionService.listByIds(any())).thenReturn(List.of(question(101L, "SINGLE_CHOICE", "10")));
        ChapterItemSaveDTO negative = dto(ChapterItem.TYPE_QUIZ);
        negative.setQuestionIds(List.of(101L));
        negative.setMaxAttempts(-3);
        assertEquals(0, component.create(CHAPTER, negative, auth).getMaxAttempts(), "负数按不限次落库");
    }

    @Test
    @DisplayName("新增-同一资料再次添加：撞键后接管先落库的那一行；没有可接管的行则原样抛出；已在则原位接管")
    void create_duplicateKeyAdoption() {
        when(resourceService.getById(55L)).thenReturn(resource(55L, COURSE, "Lecture.mp4", "video/mp4"));
        ChapterItemSaveDTO dto = dto(ChapterItem.TYPE_VIDEO);
        dto.setResourceId(55L);
        ChapterItem racing = new ChapterItem();
        racing.setId(900L);
        racing.setChapterId(CHAPTER);
        racing.setItemType(ChapterItem.TYPE_VIDEO);
        racing.setResourceId(55L);
        // 第一轮：预检查与撞键后的兜底查找都没有可接管的行 → 原样抛出
        // 第二轮：预检查没有、insert 撞键后对账那行才出现 → 兜底查找接管
        // 第三轮：那一行已经在了 → 预检查直接接管，不再 insert
        AtomicInteger lookups = new AtomicInteger();
        when(itemMapper.selectOne(any())).thenAnswer(invocation -> switch (lookups.incrementAndGet()) {
            case 4, 5 -> racing;
            default -> null;
        });
        when(itemMapper.selectById(900L)).thenReturn(racing);
        when(itemMapper.insert(any(ChapterItem.class))).thenThrow(new DuplicateKeyException("uk_chapter_items_resource"));

        assertThrows(DuplicateKeyException.class, () -> component.create(CHAPTER, dto, auth), "没有可接管的行");

        ChapterItem adopted = component.create(CHAPTER, dto, auth);
        assertEquals(900L, adopted.getId(), "接管后 ID 不变，学生进度不丢");
        verify(itemMapper, times(2)).insert(any(ChapterItem.class));

        ChapterItem again = component.create(CHAPTER, dto, auth);
        assertEquals(900L, again.getId(), "同一资料再次添加：原位接管，不另起一行");
        verify(itemMapper, times(2)).insert(any(ChapterItem.class));
        assertEquals(0, racing.getMaxAttempts());
        verify(itemMapper, times(2)).updateById(racing);
    }

    @Test
    @DisplayName("修改-同一资料已挂在别的章节 400；换资料时旧资料解除章节绑定，新资料绑到本章")
    void update_rebindsResource() {
        ChapterItem stored = new ChapterItem();
        stored.setId(5L);
        stored.setChapterId(CHAPTER);
        stored.setCourseId(COURSE);
        stored.setItemType(ChapterItem.TYPE_VIDEO);
        stored.setResourceId(55L);
        stored.setOrderIndex(4);
        when(itemMapper.selectById(5L)).thenReturn(stored);
        ChapterItem elsewhere = new ChapterItem();
        elsewhere.setId(77L);
        elsewhere.setChapterId(99L);
        elsewhere.setItemType(ChapterItem.TYPE_VIDEO);
        elsewhere.setResourceId(56L);
        when(itemMapper.selectOne(any())).thenReturn(elsewhere);
        when(resourceService.getById(56L)).thenReturn(resource(56L, COURSE, "b.mp4", "video/mp4"));
        ChapterItemSaveDTO conflict = dto(ChapterItem.TYPE_VIDEO);
        conflict.setResourceId(56L);
        assertEquals(ApiCode.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> component.update(5L, conflict, auth)).getCode());
        verify(itemMapper, never()).update(any(), any());

        when(itemMapper.selectOne(any())).thenReturn(null);
        when(resourceService.getById(55L)).thenReturn(resource(55L, COURSE, "a.mp4", "video/mp4"));
        Resource fresh = resource(57L, COURSE, "c.mp4", "video/mp4");
        when(resourceService.getById(57L)).thenReturn(fresh);
        ChapterItemSaveDTO change = dto(ChapterItem.TYPE_VIDEO);
        change.setResourceId(57L);

        component.update(5L, change, auth);

        verify(resourceService).update(any(LambdaUpdateWrapper.class));
        assertEquals(CHAPTER, fresh.getChapterId());
        verify(resourceService).updateById(fresh);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<ChapterItem>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(itemMapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(4), "未传排序时保留原序号");
    }

    @Test
    @DisplayName("修改作业-换作业后旧作业解除章节绑定；旧作业已不存在则跳过")
    void update_assignmentRebind() {
        Task next = task(22L, COURSE);
        when(taskService.getById(22L)).thenReturn(next);
        when(itemMapper.selectOne(any())).thenReturn(null);
        ChapterItem gone = new ChapterItem();
        gone.setId(5L);
        gone.setChapterId(CHAPTER);
        gone.setItemType(ChapterItem.TYPE_ASSIGNMENT);
        gone.setTaskId(21L);
        when(itemMapper.selectById(5L)).thenReturn(gone);
        when(taskService.getById(21L)).thenReturn(null);
        ChapterItemSaveDTO change = dto(ChapterItem.TYPE_ASSIGNMENT);
        change.setTaskId(22L);

        component.update(5L, change, auth);

        verify(taskService, never()).update(any(LambdaUpdateWrapper.class));
        assertEquals(CHAPTER, next.getChapterId());
        verify(taskService).updateById(next);

        ChapterItem stored = new ChapterItem();
        stored.setId(6L);
        stored.setChapterId(CHAPTER);
        stored.setItemType(ChapterItem.TYPE_ASSIGNMENT);
        stored.setTaskId(21L);
        when(itemMapper.selectById(6L)).thenReturn(stored);
        when(taskService.getById(21L)).thenReturn(task(21L, COURSE));

        component.update(6L, change, auth);

        verify(taskService).update(any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("修改-迁入图文编辑后回写旧正文；类型缺失 400（与新增同口径）；未迁入的图文不动旧正文")
    void update_legacyPageMirrorsContent() {
        ChapterItem legacy = new ChapterItem();
        legacy.setId(5L);
        legacy.setChapterId(CHAPTER);
        legacy.setItemType(ChapterItem.TYPE_PAGE);
        legacy.setFromLegacyContent(true);
        when(itemMapper.selectById(5L)).thenReturn(legacy);
        assertEquals("任务点类型不合法", assertThrows(BusinessException.class,
                () -> component.update(5L, dto(null), auth)).getMessage());
        ChapterItemSaveDTO page = dto(ChapterItem.TYPE_PAGE);
        page.setContent("<p>新正文</p>");

        component.update(5L, page, auth);

        verify(chapterService).update(any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("删除-作业型任务点解除作业章节归属；引用已不存在时静默跳过")
    void delete_assignmentAndMissingReference() {
        ChapterItem assignment = new ChapterItem();
        assignment.setId(5L);
        assignment.setChapterId(CHAPTER);
        assignment.setItemType(ChapterItem.TYPE_ASSIGNMENT);
        assignment.setTaskId(21L);
        when(itemMapper.selectById(5L)).thenReturn(assignment);
        when(taskService.getById(21L)).thenReturn(task(21L, COURSE));
        ChapterItem ghost = new ChapterItem();
        ghost.setId(6L);
        ghost.setChapterId(CHAPTER);
        ghost.setItemType(ChapterItem.TYPE_VIDEO);
        ghost.setResourceId(55L);
        when(itemMapper.selectById(6L)).thenReturn(ghost);
        when(resourceService.getById(55L)).thenReturn(null);

        component.delete(5L, auth);
        component.delete(6L, auth);

        verify(taskService).update(any(LambdaUpdateWrapper.class));
        verify(resourceService, never()).update(any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("排序-本章任务点逐条写入新序号；含不存在的任务点 400")
    void reorder_writesOrder() {
        ChapterItem a = new ChapterItem();
        a.setId(5L);
        a.setChapterId(CHAPTER);
        ChapterItem b = new ChapterItem();
        b.setId(7L);
        b.setChapterId(CHAPTER);
        when(itemMapper.selectById(5L)).thenReturn(a);
        when(itemMapper.selectById(6L)).thenReturn(null);
        when(itemMapper.selectById(7L)).thenReturn(b);
        ChapterItemReorderDTO dto = new ChapterItemReorderDTO();
        ChapterItemReorderDTO.OrderItem first = new ChapterItemReorderDTO.OrderItem();
        first.setId(5L);
        first.setOrderIndex(0);
        ChapterItemReorderDTO.OrderItem second = new ChapterItemReorderDTO.OrderItem();
        second.setId(6L);
        second.setOrderIndex(1);
        dto.setOrderList(List.of(first, second));
        assertEquals(ApiCode.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> component.reorder(CHAPTER, dto, auth)).getCode());

        second.setId(7L);
        component.reorder(CHAPTER, dto, auth);
        verify(itemMapper, times(2)).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("读取-章节 / 任务点 ID 为空按不存在处理")
    void require_missingIds() {
        assertEquals(ApiCode.NOT_FOUND,
                assertThrows(BusinessException.class, () -> component.requireChapter(null)).getCode());
        assertEquals(ApiCode.NOT_FOUND,
                assertThrows(BusinessException.class, () -> component.requireItem(null)).getCode());
        assertEquals(CHAPTER, component.requireChapter(CHAPTER).getId());
    }
}
