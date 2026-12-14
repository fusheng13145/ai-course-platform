package com.aicourse.application.ai;

import com.aicourse.application.knowledge.CourseLearningMapService;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.learning.model.CourseLearningMapVO;
import com.aicourse.storage.model.ResourceVOs;
import com.aicourse.course.model.TaskVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 学习上下文解析：章节/知识点 → 课程内容、资料、作业与先修后继。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("AI 学习上下文解析")
class AiTutorContextServiceTest {

    @Mock private CourseLearningMapService learningMapService;
    @Mock private CourseChapterService chapterService;
    @Mock private KnowledgePointService knowledgePointService;
    @Mock private Authentication auth;

    private AiTutorContextService service;

    @BeforeEach
    void setUp() {
        service = new AiTutorContextService(learningMapService, chapterService, knowledgePointService);
    }

    @Test
    @DisplayName("未指定章节与知识点时不解析上下文，保持原问答行为")
    void resolve_returnsNullWithoutTarget() {
        assertThat(service.resolve(2L, null, null, auth)).isNull();
        verify(learningMapService, never()).build(any(), any());
    }

    @Test
    @DisplayName("章节上下文：包含子章节资料/作业、本章知识点与课程考试")
    void resolve_chapterContext_includesChapterLearningContent() {
        CourseChapter root = chapter(10L, 2L, 0L, "第3章 传输层");
        when(chapterService.getById(10L)).thenReturn(root);
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of(
                point(101L, "TCP 拥塞控制", 2L, null),
                point(102L, "UDP", 2L, null)));
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(10L, 0L, "第3章 传输层", List.of(101L), List.of(100L)),
                        chapterNode(11L, 10L, "3.2 拥塞控制", List.of(102L), List.of())),
                List.of(resource(201L, 11L, "拥塞控制讲义.pdf")),
                List.of(task(301L, 11L, "本章测验")),
                List.of(exam(401L, "期中考试"))));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, 10L, null, auth);

        assertThat(context).isNotNull();
        assertThat(context.courseId()).isEqualTo(2L);
        assertThat(context.promptText())
                .contains("当前章节：第3章 传输层")
                .contains("本章知识点：TCP 拥塞控制、UDP")
                .contains("本章资料：拥塞控制讲义.pdf")
                .contains("本章作业：本章测验")
                .contains("课程考试：期中考试");
        assertThat(context.payload().get("chapterTitle")).isEqualTo("第3章 传输层");
        assertThat(context.payload().get("chapterPath")).isEqualTo(List.of("第3章 传输层"));
        assertThat(context.payload().get("knowledgeChapterIds")).isEqualTo(List.of(100L));
        assertThat(asList(context.payload().get("resources"))).hasSize(1);
        assertThat(asList(context.payload().get("tasks"))).hasSize(1);
        assertThat(asList(context.payload().get("exams"))).hasSize(1);
    }

    @Test
    @DisplayName("章节只对齐教材章节节点时，用其后代补齐本章知识点")
    void resolve_chapterContext_fallsBackToChapterNodeDescendants() {
        when(chapterService.getById(10L)).thenReturn(chapter(10L, 2L, 0L, "第3章 传输层"));
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of(
                chapterPoint(100L, "传输层", 2L, null),
                point(101L, "TCP 拥塞控制", 2L, 100L)));
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(10L, 0L, "第3章 传输层", List.of(), List.of(100L))),
                List.of(),
                List.of(),
                List.of()));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, 10L, null, auth);

        assertThat(context.promptText()).contains("本章知识点：TCP 拥塞控制");
    }

    @Test
    @DisplayName("知识点上下文：反查所属章节并带入先修/后继")
    void resolve_pointContext_resolvesChapterAndRelations() {
        when(knowledgePointService.getById(101L))
                .thenReturn(point(101L, "TCP 拥塞控制", 2L, 100L));
        when(knowledgePointService.getById(100L))
                .thenReturn(chapterPoint(100L, "传输层", 2L, null));
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of(
                chapterPoint(100L, "传输层", 2L, null),
                point(101L, "TCP 拥塞控制", 2L, 100L)));
        when(knowledgePointService.getPrerequisites(101L)).thenReturn(List.of(
                point(103L, "TCP 可靠传输", 2L, null)));
        when(knowledgePointService.getSubsequentPoints(101L)).thenReturn(List.of(
                point(104L, "拥塞避免", 2L, null)));
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(10L, 0L, "第3章 传输层", List.of(100L), List.of()),
                        chapterNode(11L, 10L, "3.2 拥塞控制", List.of(101L), List.of())),
                List.of(resource(201L, 11L, "拥塞控制讲义.pdf")),
                List.of(),
                List.of()));

        AiTutorContextService.ResolvedContext context = service.resolve(null, null, 101L, auth);

        assertThat(context).isNotNull();
        assertThat(context.courseId()).isEqualTo(2L);
        assertThat(context.payload().get("chapterId")).isEqualTo(11L);
        assertThat(context.payload().get("knowledgePointName")).isEqualTo("TCP 拥塞控制");
        assertThat(context.promptText())
                .contains("当前知识点：TCP 拥塞控制")
                .contains("先修知识点：TCP 可靠传输")
                .contains("后继知识点：拥塞避免");
    }

    @Test
    @DisplayName("章节不属于请求课程：400，且不读取学习地图")
    void resolve_rejectsChapterFromAnotherCourse() {
        when(chapterService.getById(10L)).thenReturn(chapter(10L, 3L, 0L, "其他课程章节"));

        assertThatThrownBy(() -> service.resolve(2L, 10L, null, auth))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("章节不属于该课程");
        verify(learningMapService, never()).build(any(), any());
    }

    @Test
    @DisplayName("章节不存在：400")
    void resolve_rejectsMissingChapter() {
        when(chapterService.getById(99L)).thenReturn(null);

        assertThatThrownBy(() -> service.resolve(2L, 99L, null, auth))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("章节不存在");
    }

    @Test
    @DisplayName("章节上下文：章节ID反查课程、多级路径与子章节内容一并带入")
    void resolve_chapterContext_derivesCourseAndBuildsMultiLevelPath() {
        when(chapterService.getById(20L)).thenReturn(chapter(20L, 2L, 10L, "3.2 拥塞控制"));
        String longName = "传输层拥塞控制与流量控制的核心机制及其端到端协同".repeat(3);
        String longDescription = "这一段说明用于验证长文本会被截断，不会把整章内容都塞进提示词里。".repeat(4);
        KnowledgePoint point = point(101L, longName, 2L, null);
        point.setDescription(longDescription);
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of(point));
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(10L, 0L, "第3章 传输层", List.of(), List.of(100L)),
                        chapterNode(20L, 10L, "3.2 拥塞控制", List.of(101L), List.of()),
                        chapterNode(30L, 20L, "3.2.1 慢启动", List.of(), List.of())),
                List.of(resource(201L, 20L, "拥塞控制讲义.pdf"),
                        resource(202L, 30L, "慢启动示意图.png")),
                List.of(task(301L, 30L, "慢启动练习")),
                List.of(exam(401L, "计算机网络期中考试"))));

        AiTutorContextService.ResolvedContext context = service.resolve(null, 20L, null, auth);

        assertThat(context.courseId()).isEqualTo(2L);
        assertThat(context.payload().get("chapterPath"))
                .isEqualTo(List.of("第3章 传输层", "3.2 拥塞控制"));
        assertThat(context.promptText())
                .contains("当前章节：第3章 传输层 > 3.2 拥塞控制")
                .contains("本章资料：")
                .contains("…");
        assertThat(asList(context.payload().get("resources"))).hasSize(2);
        assertThat(asList(context.payload().get("tasks"))).hasSize(1);
    }

    @Test
    @DisplayName("知识点上下文：无章节映射时不臆造章节，空列表安全降级")
    void resolve_pointWithoutChapter_keepsPointOnly() {
        KnowledgePoint point = point(101L, "TCP 拥塞控制", 2L, null);
        point.setDescription("通过调整发送速率避免网络过载。");
        when(knowledgePointService.getById(101L)).thenReturn(point);
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of(point));
        when(knowledgePointService.getPrerequisites(101L)).thenReturn(null);
        when(knowledgePointService.getSubsequentPoints(101L)).thenReturn(List.of());
        CourseLearningMapVO map = learningMap(
                List.of(chapterNode(10L, 0L, "第3章 传输层", List.of(999L), List.of())),
                null,
                null,
                null);
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(map);

        AiTutorContextService.ResolvedContext context = service.resolve(2L, null, 101L, auth);

        assertThat(context.payload().get("chapterId")).isNull();
        assertThat(context.payload().get("knowledgePointId")).isEqualTo(101L);
        assertThat(context.promptText())
                .contains("当前知识点：TCP 拥塞控制（通过调整发送速率避免网络过载。）")
                .doesNotContain("当前章节：")
                .doesNotContain("先修知识点：");
        assertThat(asList(context.payload().get("resources"))).isEmpty();
        assertThat(asList(context.payload().get("exams"))).isEmpty();
    }

    @Test
    @DisplayName("知识点不存在或跨课程：400，且不读取学习地图")
    void resolve_rejectsMissingOrForeignPoint() {
        when(knowledgePointService.getById(98L)).thenReturn(null);
        assertThatThrownBy(() -> service.resolve(2L, null, 98L, auth))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("知识点不存在");

        when(knowledgePointService.getById(99L)).thenReturn(point(99L, "其他课知识点", 3L, null));
        assertThatThrownBy(() -> service.resolve(2L, null, 99L, auth))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("知识点不属于该课程");
        verify(learningMapService, never()).build(any(), any());
    }

    @Test
    @DisplayName("无法从章节/知识点确定课程时拒绝解析")
    void resolve_rejectsWhenCourseCannotBeDetermined() {
        when(chapterService.getById(10L)).thenReturn(chapter(10L, null, 0L, "无课程章节"));

        assertThatThrownBy(() -> service.resolve(null, 10L, null, auth))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无法确定学习上下文所属课程");
    }

    @Test
    @DisplayName("学习地图缺少章节列表时仍按知识点返回上下文")
    void resolve_handlesMissingChapterList() {
        when(chapterService.getById(10L)).thenReturn(chapter(10L, 2L, 0L, "第3章 传输层"));
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of());
        CourseLearningMapVO map = new CourseLearningMapVO();
        map.setCourseId(2L);
        map.setChapters(null);
        map.setResources(List.of());
        map.setTasks(List.of());
        map.setExams(List.of());
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(map);

        AiTutorContextService.ResolvedContext context = service.resolve(2L, 10L, null, auth);

        assertThat(context.payload().get("chapterId")).isNull();
        assertThat(context.payload().get("chapterPath")).isEqualTo(List.of());
        assertThat(context.promptText()).doesNotContain("当前章节：");
    }

    @Test
    @DisplayName("列表上限与空白名称：超出上限截断，空名称不进入提示词")
    void resolve_limitsAndBlankValues() {
        KnowledgePoint focus = point(101L, "TCP 拥塞控制", 2L, null);
        focus.setDescription("   ");
        when(chapterService.getById(10L)).thenReturn(chapter(10L, 2L, 0L, "第3章 传输层"));
        when(knowledgePointService.getById(101L)).thenReturn(focus);

        List<KnowledgePoint> coursePoints = new ArrayList<>();
        coursePoints.add(focus);
        coursePoints.add(null);
        coursePoints.add(point(null, "无ID知识点", 2L, null));
        List<Long> mappedIds = new ArrayList<>();
        mappedIds.add(101L);
        for (int index = 0; index < 9; index++) {
            long id = 200L + index;
            coursePoints.add(point(id, index == 0 ? " " : "知识点" + index, 2L, null));
            mappedIds.add(id);
        }
        when(knowledgePointService.listByCourse(2L)).thenReturn(coursePoints);
        when(knowledgePointService.getPrerequisites(101L)).thenReturn(List.of(
                point(301L, "先修一", 2L, null), point(302L, " ", 2L, null),
                point(303L, "先修三", 2L, null), point(304L, "先修四", 2L, null)));
        when(knowledgePointService.getSubsequentPoints(101L)).thenReturn(List.of(
                point(401L, "后继一", 2L, null), point(402L, null, 2L, null),
                point(403L, "后继三", 2L, null), point(404L, "后继四", 2L, null)));

        List<ResourceVOs.ResourceVO> resources = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            resources.add(resource(500L + index, 10L, index == 0 ? " " : "资料" + index + ".pdf"));
        }
        resources.add(resource(599L, null, "未归属资料.pdf"));
        List<TaskVO> tasks = new ArrayList<>();
        for (int index = 0; index < 7; index++) {
            tasks.add(task(600L + index, 10L, index == 0 ? null : "作业" + index));
        }
        tasks.add(task(699L, null, "未归属作业"));
        List<CourseLearningMapVO.ExamBrief> exams = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            exams.add(exam(700L + index, index == 0 ? " " : "考试" + index));
        }
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(10L, 0L, "第3章 传输层", mappedIds, List.of())),
                resources, tasks, exams));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, 10L, 101L, auth);

        assertThat(asList(context.payload().get("knowledgePoints"))).hasSize(8);
        assertThat(asList(context.payload().get("resources"))).hasSize(8);
        assertThat(asList(context.payload().get("tasks"))).hasSize(5);
        assertThat(asList(context.payload().get("exams"))).hasSize(3);
        assertThat(asList(context.payload().get("prerequisites"))).hasSize(3);
        assertThat(asList(context.payload().get("successors"))).hasSize(3);
        assertThat(context.promptText()).doesNotContain("当前知识点：TCP 拥塞控制（）");
    }

    @Test
    @DisplayName("课程ID已给出时，章节/知识点的空课程字段按请求课程校验")
    void resolve_acceptsEntitiesWithNullCourseIdWhenCourseProvided() {
        when(chapterService.getById(10L)).thenReturn(chapter(10L, null, 0L, "第3章 传输层"));
        when(knowledgePointService.getById(101L)).thenReturn(point(101L, "TCP 拥塞控制", null, null));
        when(knowledgePointService.listByCourse(2L))
                .thenReturn(List.of(point(101L, "TCP 拥塞控制", null, null)));
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(10L, 0L, "第3章 传输层", List.of(101L), List.of())),
                List.of(), List.of(), List.of()));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, 10L, 101L, auth);

        assertThat(context.courseId()).isEqualTo(2L);
        assertThat(context.payload().get("chapterId")).isEqualTo(10L);
        assertThat(context.payload().get("knowledgePointId")).isEqualTo(101L);
    }

    @Test
    @DisplayName("章节父子关系成环时不递归死循环")
    void resolve_chapterCycleDoesNotHang() {
        when(chapterService.getById(10L)).thenReturn(chapter(10L, 2L, 11L, "第3章 传输层"));
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of());
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(10L, 11L, "第3章 传输层", List.of(), List.of()),
                        chapterNode(11L, 10L, "3.1 传输层概述", List.of(), List.of())),
                List.of(), List.of(), List.of()));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, 10L, null, auth);

        assertThat(context.payload().get("chapterPath"))
                .isEqualTo(List.of("3.1 传输层概述", "第3章 传输层"));
    }

    @Test
    @DisplayName("空白章节标题与未知父章节：路径如实留空")
    void resolve_blankChapterTitleAndUnknownParent() {
        when(chapterService.getById(20L)).thenReturn(chapter(20L, 2L, 99L, "   "));
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of());
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(20L, 99L, "   ", List.of(), List.of())),
                List.of(), List.of(), List.of()));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, 20L, null, auth);

        assertThat(context.payload().get("chapterPath")).isEqualTo(List.of());
        assertThat(context.promptText()).doesNotContain("当前章节：");
    }

    @Test
    @DisplayName("章节未挂载知识点、地图列表为空时仍返回可用上下文")
    void resolve_nullChapterPointListsAndEmptyMapLists() {
        when(chapterService.getById(10L)).thenReturn(chapter(10L, 2L, 0L, "第3章 传输层"));
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of());
        CourseLearningMapVO.ChapterLearning chapter = chapterNode(10L, 0L, "第3章 传输层",
                null, null);
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapter), null, null, null));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, 10L, null, auth);

        assertThat(asList(context.payload().get("resources"))).isEmpty();
        assertThat(asList(context.payload().get("tasks"))).isEmpty();
        assertThat(asList(context.payload().get("exams"))).isEmpty();
        assertThat(context.promptText()).doesNotContain("本章资料");
    }

    @Test
    @DisplayName("知识点上下文：稀疏章节层级、空映射与未知父节点都能安全降级")
    void resolve_pointWithSparseHierarchy() {
        KnowledgePoint focus = point(101L, "TCP 拥塞控制", 2L, 100L);
        when(knowledgePointService.getById(101L)).thenReturn(focus);
        when(knowledgePointService.listByCourse(2L)).thenReturn(List.of(
                focus,
                chapterPoint(100L, "传输层", 2L, null),
                point(102L, "父节点为零", 2L, 0L),
                point(103L, "父节点缺失", 2L, 99L),
                point(104L, "无父节点", 2L, null),
                point(105L, "类型为空", 2L, 100L)));
        when(knowledgePointService.getPrerequisites(101L)).thenReturn(null);
        when(knowledgePointService.getSubsequentPoints(101L)).thenReturn(null);

        CourseLearningMapVO.ChapterLearning root = chapterNode(10L, null, null, null, null);
        CourseLearningMapVO.ChapterLearning sibling = chapterNode(11L, 0L, "3.1 传输层概述",
                List.of(101L), null);
        CourseLearningMapVO.ChapterLearning focusChapter = chapterNode(12L, 10L, "3.1.1 拥塞控制",
                null, List.of(100L));
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(root, sibling, focusChapter),
                List.of(resource(801L, 999L, "其他章节资料.pdf")),
                List.of(task(901L, 999L, "其他章节作业")),
                null));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, null, 101L, auth);

        assertThat(context.payload().get("chapterId")).isEqualTo(12L);
        assertThat(context.payload().get("chapterPath")).isEqualTo(List.of("3.1.1 拥塞控制"));
        assertThat(asList(context.payload().get("knowledgePoints"))).hasSize(2);
        assertThat(asList(context.payload().get("resources"))).isEmpty();
        assertThat(asList(context.payload().get("tasks"))).isEmpty();
    }

    @Test
    @DisplayName("过深或成环的知识点祖先链不递归死循环")
    void resolve_deepAndCyclicPointAncestors() {
        List<KnowledgePoint> points = new ArrayList<>();
        points.add(chapterPoint(100L, "传输层", 2L, null));
        points.add(point(101L, "TCP 拥塞控制", 2L, 100L));
        long parent = 100L;
        for (long id = 99L; id >= 80L; id--) {
            points.add(point(id, "层级" + id, 2L, parent));
            parent = id;
        }
        points.add(point(106L, "环A", 2L, 107L));
        points.add(point(107L, "环B", 2L, 106L));

        when(knowledgePointService.getById(101L)).thenReturn(points.get(1));
        when(knowledgePointService.listByCourse(2L)).thenReturn(points);
        when(knowledgePointService.getPrerequisites(101L)).thenReturn(List.of());
        when(knowledgePointService.getSubsequentPoints(101L)).thenReturn(List.of());
        when(learningMapService.build(eq(2L), eq(auth))).thenReturn(learningMap(
                List.of(chapterNode(10L, 0L, "第3章 传输层", List.of(), List.of(100L))),
                List.of(), List.of(), List.of()));

        AiTutorContextService.ResolvedContext context = service.resolve(2L, null, 101L, auth);

        assertThat(context.payload().get("chapterId")).isEqualTo(10L);
        assertThat(asList(context.payload().get("knowledgePoints"))).isNotEmpty();
    }

    private static CourseChapter chapter(Long id, Long courseId, Long parentId, String title) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(courseId);
        chapter.setParentId(parentId);
        chapter.setTitle(title);
        return chapter;
    }

    private static KnowledgePoint point(Long id, String name, Long courseId, Long parentId) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setName(name);
        point.setCourseId(courseId);
        point.setParentId(parentId);
        point.setPointType("KNOWLEDGE");
        return point;
    }

    private static KnowledgePoint chapterPoint(Long id, String name, Long courseId, Long parentId) {
        KnowledgePoint point = point(id, name, courseId, parentId);
        point.setPointType("CHAPTER");
        return point;
    }

    private static CourseLearningMapVO.ChapterLearning chapterNode(Long id, Long parentId, String title,
                                                                  List<Long> pointIds,
                                                                  List<Long> chapterIds) {
        CourseLearningMapVO.ChapterLearning chapter = new CourseLearningMapVO.ChapterLearning();
        chapter.setId(id);
        chapter.setParentId(parentId);
        chapter.setTitle(title);
        chapter.setKnowledgePointIds(pointIds);
        chapter.setKnowledgeChapterIds(chapterIds);
        return chapter;
    }

    private static ResourceVOs.ResourceVO resource(Long id, Long chapterId, String fileName) {
        ResourceVOs.ResourceVO resource = new ResourceVOs.ResourceVO();
        resource.setId(id);
        resource.setChapterId(chapterId);
        resource.setFileName(fileName);
        return resource;
    }

    private static TaskVO task(Long id, Long chapterId, String title) {
        TaskVO task = new TaskVO();
        task.setId(id);
        task.setChapterId(chapterId);
        task.setTitle(title);
        return task;
    }

    private static CourseLearningMapVO.ExamBrief exam(Long id, String title) {
        CourseLearningMapVO.ExamBrief exam = new CourseLearningMapVO.ExamBrief();
        exam.setId(id);
        exam.setTitle(title);
        return exam;
    }

    private static CourseLearningMapVO learningMap(List<CourseLearningMapVO.ChapterLearning> chapters,
                                                   List<ResourceVOs.ResourceVO> resources,
                                                   List<TaskVO> tasks,
                                                   List<CourseLearningMapVO.ExamBrief> exams) {
        CourseLearningMapVO map = new CourseLearningMapVO();
        map.setCourseId(2L);
        map.setChapters(chapters);
        map.setResources(resources);
        map.setTasks(tasks);
        map.setExams(exams);
        return map;
    }

    private static List<?> asList(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }
}
