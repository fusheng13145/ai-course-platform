package com.aicourse.knowledge.application;

import com.aicourse.knowledge.model.ChapterKnowledgePoint;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.storage.model.Resource;
import com.aicourse.course.model.Task;
import com.aicourse.shared.security.ActivityVisibilityGuard;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.learning.model.CourseLearningMapVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 课程学习地图聚合口径用例：章节计数、知识点→教材章节归属、标题兜底，
 * 以及学生与教师的任务/试卷可见性守卫必须被调用。
 */
@ExtendWith(MockitoExtension.class)
class CourseLearningMapServiceTest {

    @Mock private CourseChapterService chapterService;
    @Mock private ChapterKnowledgePointService chapterKnowledgePointService;
    @Mock private KnowledgePointService knowledgePointService;
    @Mock private ResourceService resourceService;
    @Mock private TaskService taskService;
    @Mock private ExamPaperService examPaperService;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private ActivityVisibilityGuard activityVisibilityGuard;
    @Mock private Authentication auth;

    @InjectMocks private CourseLearningMapService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> entity : List.of(CourseChapter.class, ChapterKnowledgePoint.class,
                KnowledgePoint.class, Resource.class, Task.class, ExamPaper.class)) {
            TableInfoHelper.initTableInfo(assistant, entity);
        }
    }

    @BeforeEach
    void setUp() {
        lenient().when(courseAccessControl.isStudent(any())).thenReturn(false);
    }

    @Test
    @DisplayName("章节计数与知识点归属：CONCEPT 向上归到 CHAPTER 节点")
    void buildsChapterCountsAndKnowledgeChapterIds() {
        CourseChapter chapter = chapter(10L, "第1章 引论", 1);
        when(chapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(chapter));
        when(chapterKnowledgePointService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(mapping(10L, 100L), mapping(10L, 101L)));

        KnowledgePoint concept = point(100L, "协议", "CONCEPT", 200L);
        KnowledgePoint otherConcept = point(101L, "分层", "CONCEPT", 200L);
        KnowledgePoint chapterNode = point(200L, "第1章 引论", "CHAPTER", null);
        when(knowledgePointService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(concept, otherConcept, chapterNode));

        Resource bound = new Resource();
        bound.setId(1L);
        bound.setCourseId(4178L);
        bound.setChapterId(10L);
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(bound));

        Task task = new Task();
        task.setId(2L);
        task.setCourseId(4178L);
        task.setChapterId(10L);
        when(taskService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(task));
        when(examPaperService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        CourseLearningMapVO map = service.build(4178L, auth);

        verify(courseAccessControl).assertCanReadCourse(4178L, auth);
        verify(activityVisibilityGuard).applyTaskScope(any(), any(), any());
        verify(activityVisibilityGuard).applyExamPaperScope(any(), any(), any());
        assertEquals(1, map.getChapters().size());
        CourseLearningMapVO.ChapterLearning view = map.getChapters().get(0);
        assertEquals(List.of(100L, 101L), view.getKnowledgePointIds());
        assertEquals(List.of(200L), view.getKnowledgeChapterIds());
        assertEquals(1, view.getResourceCount());
        assertEquals(1, view.getTaskCount());
        assertEquals(1, map.getResources().size());
        assertEquals(1, map.getTasks().size());
    }

    @Test
    @DisplayName("无显式知识点映射时按章节标题对齐教材章节节点")
    void fallsBackToTitleWhenNoExplicitMapping() {
        when(chapterService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(chapter(11L, "第2章 物理层", 2)));
        when(chapterKnowledgePointService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        KnowledgePoint chapterNode = point(300L, "第2章  物理层", "CHAPTER", null);
        when(knowledgePointService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(chapterNode));
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(taskService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(examPaperService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        CourseLearningMapVO map = service.build(4178L, auth);

        assertEquals(List.of(300L), map.getChapters().get(0).getKnowledgeChapterIds());
        assertTrue(map.getChapters().get(0).getKnowledgePointIds().isEmpty());
    }

    private static CourseChapter chapter(Long id, String title, int order) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(4178L);
        chapter.setTitle(title);
        chapter.setOrderIndex(order);
        chapter.setIsPublished(true);
        return chapter;
    }

    private static ChapterKnowledgePoint mapping(Long chapterId, Long pointId) {
        ChapterKnowledgePoint mapping = new ChapterKnowledgePoint();
        mapping.setChapterId(chapterId);
        mapping.setKnowledgePointId(pointId);
        return mapping;
    }

    private static KnowledgePoint point(Long id, String name, String type, Long parentId) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setCourseId(4178L);
        point.setName(name);
        point.setPointType(type);
        point.setParentId(parentId);
        return point;
    }
}
