package com.aicourse.application.knowledge;

import com.aicourse.knowledge.model.ChapterKnowledgePoint;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointRelation;
import com.aicourse.assessment.model.Question;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.KnowledgeAccessSupport;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.knowledge.domain.KnowledgePointRelationService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.knowledge.api.vo.KnowledgeStudyContextVO;
import com.aicourse.learning.model.MasteryVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ARP 单知识点学习闭环的聚合口径。
 *
 * <p>重点锁住最容易在重构中分叉的五件事：显式章节映射与父链兜底、子章资料范围、
 * 知识点名称精确匹配、先修边方向，以及教师视图不得携带学生个人掌握度。</p>
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeStudyContextServiceTest {

    private static final Long COURSE_ID = 4178L;
    private static final Long ARP_ID = 7100045L;
    private static final Long PREREQUISITE_ID = 7100042L;
    private static final Long SUCCESSOR_ID = 7100050L;
    private static final Long CHAPTER_ID = 7003004L;
    private static final Long CHILD_CHAPTER_ID = 70030041L;

    @Mock private KnowledgePointService knowledgePointService;
    @Mock private KnowledgePointRelationService relationService;
    @Mock private CourseChapterService chapterService;
    @Mock private ChapterKnowledgePointService chapterKnowledgePointService;
    @Mock private ResourceService resourceService;
    @Mock private QuestionService questionService;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private KnowledgeAccessSupport knowledgeAccessSupport;
    @Mock private KnowledgePointApplicationService knowledgePointApplicationService;
    @Mock private Authentication auth;

    @InjectMocks private KnowledgeStudyContextService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> entity : List.of(CourseChapter.class, ChapterKnowledgePoint.class,
                KnowledgePoint.class, KnowledgePointRelation.class, Question.class, Resource.class)) {
            TableInfoHelper.initTableInfo(assistant, entity);
        }
    }

    @BeforeEach
    void setUp() {
        lenient().when(courseAccessControl.isStudent(any())).thenReturn(false);
    }

    @Test
    @DisplayName("LOCK 模式先修未掌握时，学生学习上下文在入口被拒绝")
    void rejectsStudentWhenPrerequisiteLocked() {
        KnowledgePoint arp = point(ARP_ID, "4.2.4 地址解析协议ARP", "CONCEPT", 7100003L);
        when(knowledgeAccessSupport.requirePoint(ARP_ID)).thenReturn(arp);
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(88L);
        doThrow(new com.aicourse.shared.web.exception.BusinessException(
                com.aicourse.shared.web.ApiCode.FORBIDDEN, "请先掌握先修知识点：IP地址"))
                .when(knowledgePointApplicationService)
                .assertPrerequisitesSatisfied(eq(ARP_ID), eq(88L), eq(auth));

        assertThrows(com.aicourse.shared.web.exception.BusinessException.class, () -> service.build(ARP_ID, auth));
    }

    @Test
    @DisplayName("显式映射聚合章节资料；题目精确匹配 ARP；先修方向为 source → target")
    @SuppressWarnings("unchecked")
    void buildsExplicitStudyContextForStudent() {
        KnowledgePoint prerequisite = point(PREREQUISITE_ID, "4.2.3 IP地址与MAC地址", "CONCEPT", 7100003L);
        KnowledgePoint arp = point(ARP_ID, "4.2.4 地址解析协议ARP", "CONCEPT", 7100003L);
        arp.setDescription("教材证据行 8748、8853");
        KnowledgePoint successor = point(SUCCESSOR_ID, "4.2.5 ARP缓存", "CONCEPT", 7100003L);
        KnowledgePoint parentChapter = point(7100003L, "第4章 网络层", "CHAPTER", null);

        CourseChapter chapter = chapter(CHAPTER_ID, "第4章 网络层", null, 4);
        CourseChapter child = chapter(CHILD_CHAPTER_ID, "网络层协议", CHAPTER_ID, 1);
        when(knowledgeAccessSupport.requirePoint(ARP_ID)).thenReturn(arp);
        when(chapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(chapter, child));
        when(knowledgePointService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(prerequisite, arp, successor, parentChapter));
        when(chapterKnowledgePointService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(mapping(CHAPTER_ID, ARP_ID)));

        Resource bound = resource(1L, CHILD_CHAPTER_ID, "ARP实验.pdf", Resource.MODERATION_NORMAL);
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(bound));

        Question exact = question(47180001L, "[\"4.2.4 地址解析协议ARP\"]");
        Question whitespaceCase = question(47180002L, "[\" 4.2.4 地址解析协议ARP \"]");
        Question other = question(47180003L, "[\"ARP扩展\"]");
        Question disabled = question(47180004L, "[\"4.2.4 地址解析协议ARP\"]");
        disabled.setIsActive(false);
        when(questionService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(exact, whitespaceCase, other, disabled));

        KnowledgePointRelation incoming = relation(PREREQUISITE_ID, ARP_ID);
        KnowledgePointRelation outgoing = relation(ARP_ID, SUCCESSOR_ID);
        when(relationService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(incoming, outgoing));

        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(88L);
        MasteryVO expectedMastery = mastery(67);
        when(knowledgePointService.calculateMasteryDetail(ARP_ID, 88L)).thenReturn(expectedMastery);

        KnowledgeStudyContextVO context = service.build(ARP_ID, auth);

        verify(courseAccessControl).assertCanReadCourse(COURSE_ID, auth);
        verify(knowledgePointService).calculateMasteryDetail(ARP_ID, 88L);
        assertEquals(COURSE_ID, context.getCourseId());
        assertEquals(CHAPTER_ID, context.getChapterId());
        assertEquals("第4章 网络层", context.getChapterTitle());
        assertEquals(List.of("第4章 网络层"), context.getChapterPath());
        assertEquals("教材证据行 8748、8853", context.getTextbookEvidence());
        assertEquals(1, context.getResources().size());
        assertEquals("ARP实验.pdf", context.getResources().get(0).getFileName());
        assertEquals(2, context.getPracticeQuestionCount());
        assertEquals(67, context.getMastery().getScore().intValue());
        assertEquals(List.of(PREREQUISITE_ID),
                context.getPrerequisites().stream().map(item -> item.getId()).toList());
        assertEquals(List.of(SUCCESSOR_ID),
                context.getSuccessors().stream().map(item -> item.getId()).toList());
        assertEquals(List.of("read_textbook", "view_resources", "practice", "ask_ai"),
                context.getActions().stream().map(KnowledgeStudyContextVO.StudyActionVO::getKey).toList());
        assertTrue(context.getActions().stream().allMatch(KnowledgeStudyContextVO.StudyActionVO::isEnabled));

        ArgumentCaptor<LambdaQueryWrapper<Resource>> resourceQuery =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(resourceService).list(resourceQuery.capture());
        assertTrue(resourceQuery.getValue().getSqlSegment().contains("moderation_status"));
        assertTrue(wrapperValues(resourceQuery.getValue()).containsValue(Resource.MODERATION_HIDDEN));

        ArgumentCaptor<LambdaQueryWrapper<KnowledgePointRelation>> relationQuery =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(relationService).list(relationQuery.capture());
        assertTrue(relationQuery.getValue().getSqlSegment().contains("is_quarantined"));
        assertTrue(relationQuery.getValue().getSqlSegment().contains("relation_type"));
        assertTrue(wrapperValues(relationQuery.getValue()).containsValue("PREREQUISITE"));
        assertTrue(wrapperValues(relationQuery.getValue()).containsValue(false));
    }

    @Test
    @DisplayName("无显式映射时沿父链按 CHAPTER 标题兜底，教师视图不返回个人掌握度")
    void fallsBackToChapterTitleAndHidesTeacherPersonalMastery() {
        KnowledgePoint parentChapter = point(7100003L, "第4章  网络层", "CHAPTER", null);
        KnowledgePoint arp = point(ARP_ID, "4.2.4 地址解析协议ARP", "CONCEPT", parentChapter.getId());
        CourseChapter chapter = chapter(CHAPTER_ID, "第4章 网络层", null, 4);

        when(knowledgeAccessSupport.requirePoint(ARP_ID)).thenReturn(arp);
        when(chapterService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(chapter));
        when(knowledgePointService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(parentChapter, arp));
        when(chapterKnowledgePointService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(resourceService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(questionService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(relationService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());

        KnowledgeStudyContextVO context = service.build(ARP_ID, auth);

        assertEquals(CHAPTER_ID, context.getChapterId());
        assertEquals(List.of("第4章 网络层"), context.getChapterPath());
        assertFalse(context.getMastery().isAnswered());
        assertNull(context.getMastery().getScore());
        assertEquals("个人掌握度仅向已选课学生展示", context.getMastery().getNote());
        assertFalse(context.getActions().stream()
                .filter(action -> List.of("view_resources", "practice").contains(action.getKey()))
                .anyMatch(KnowledgeStudyContextVO.StudyActionVO::isEnabled));
    }

    private static Map<String, Object> wrapperValues(LambdaQueryWrapper<?> wrapper) {
        return wrapper.getParamNameValuePairs();
    }

    private static CourseChapter chapter(Long id, String title, Long parentId, int order) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(COURSE_ID);
        chapter.setTitle(title);
        chapter.setParentId(parentId);
        chapter.setOrderIndex(order);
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
        point.setCourseId(COURSE_ID);
        point.setName(name);
        point.setPointType(type);
        point.setParentId(parentId);
        point.setOrderIndex((int) (id % 100));
        return point;
    }

    private static KnowledgePointRelation relation(Long sourceId, Long targetId) {
        KnowledgePointRelation relation = new KnowledgePointRelation();
        relation.setSourceId(sourceId);
        relation.setTargetId(targetId);
        relation.setRelationType("PREREQUISITE");
        relation.setIsQuarantined(false);
        return relation;
    }

    private static Question question(Long id, String knowledgePoints) {
        Question question = new Question();
        question.setId(id);
        question.setCourseId(COURSE_ID);
        question.setKnowledgePoints(knowledgePoints);
        question.setIsActive(true);
        return question;
    }

    private static Resource resource(Long id, Long chapterId, String fileName, String moderationStatus) {
        Resource resource = new Resource();
        resource.setId(id);
        resource.setCourseId(COURSE_ID);
        resource.setChapterId(chapterId);
        resource.setFileName(fileName);
        resource.setModerationStatus(moderationStatus);
        return resource;
    }

    private static MasteryVO mastery(int score) {
        MasteryVO mastery = new MasteryVO();
        mastery.setScore(BigDecimal.valueOf(score));
        mastery.setAnswered(true);
        return mastery;
    }
}
