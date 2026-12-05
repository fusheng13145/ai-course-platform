package com.aicourse.application.ai;

import com.aicourse.application.knowledge.CourseLearningMapService;
import com.aicourse.entity.CourseChapter;
import com.aicourse.entity.KnowledgePoint;
import com.aicourse.exception.BusinessException;
import com.aicourse.service.CourseChapterService;
import com.aicourse.service.KnowledgePointService;
import com.aicourse.vo.CourseLearningMapVO;
import com.aicourse.vo.ResourceVOs;
import com.aicourse.vo.TaskVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;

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
