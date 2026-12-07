package com.aicourse.application.knowledge;

import com.aicourse.entity.ChapterKnowledgePoint;
import com.aicourse.entity.CourseChapter;
import com.aicourse.entity.CourseEnrollment;
import com.aicourse.entity.KnowledgePoint;
import com.aicourse.entity.User;
import com.aicourse.exception.BusinessException;
import com.aicourse.security.CourseAccessControl;
import com.aicourse.service.ChapterKnowledgePointService;
import com.aicourse.service.CourseChapterService;
import com.aicourse.service.CourseEnrollmentService;
import com.aicourse.service.KnowledgePointService;
import com.aicourse.service.UserService;
import com.aicourse.service.component.chapter.ChapterOutlineComponent;
import com.aicourse.service.component.learning.KnowledgeMasteryComponent;
import com.aicourse.vo.KnowledgeGraphStudyOverviewVO;
import com.aicourse.vo.MasteryVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * 图谱学情总览的权限与聚合口径。
 *
 * <p>锁三件事：学生不能拿别人的 studentId；单学生完成率直接复用学生大纲的
 * taskPointDone/taskPointTotal；班级视角按知识点平均掌握度、按人汇总，且不把
 * 未评估点算成 0 分。</p>
 */
@ExtendWith(MockitoExtension.class)
class KnowledgeGraphStudyOverviewServiceTest {

    private static final Long COURSE_ID = 4178L;
    private static final Long CHAPTER_ID = 900L;
    private static final Long POINT_ID = 7000001L;

    @Mock private KnowledgePointService knowledgePointService;
    @Mock private KnowledgeMasteryComponent masteryComponent;
    @Mock private ChapterOutlineComponent chapterOutlineComponent;
    @Mock private CourseChapterService chapterService;
    @Mock private ChapterKnowledgePointService chapterKnowledgePointService;
    @Mock private CourseEnrollmentService enrollmentService;
    @Mock private UserService userService;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private Authentication auth;

    @InjectMocks private KnowledgeGraphStudyOverviewService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> entity : List.of(CourseChapter.class, ChapterKnowledgePoint.class,
                CourseEnrollment.class, KnowledgePoint.class, User.class)) {
            TableInfoHelper.initTableInfo(assistant, entity);
        }
    }

    @Test
    @DisplayName("学生请求别人的学情直接 403")
    void studentCannotReadAnotherStudent() {
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);

        assertThrows(BusinessException.class,
                () -> service.build(COURSE_ID, 8L, auth));
    }

    @Test
    @DisplayName("单学生总览返回逐点掌握度、练习覆盖与章节完成率")
    void studentOverviewMergesMasteryAndChapterCompletion() {
        stubCommon();
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);
        when(masteryComponent.evaluate(anyList(), eq(7L))).thenReturn(Map.of(
                POINT_ID, mastery(80, 2, 2)));
        when(chapterOutlineComponent.studentOutline(7L, COURSE_ID)).thenReturn(
                outline(CHAPTER_ID, "第一章", 4, 2));
        User user = user(7L, "张三", "2024001");
        when(userService.getById(7L)).thenReturn(user);

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        assertEquals("student", vo.getScope());
        assertEquals("张三", vo.getStudentName());
        assertEquals(1, vo.getPoints().size());
        KnowledgeGraphStudyOverviewVO.PointStudyVO point = vo.getPoints().get(0);
        assertEquals(new BigDecimal("80"), point.getMasteryScore());
        assertEquals(new BigDecimal("100.00"), point.getPracticeCompletionRate());
        assertEquals(new BigDecimal("50.00"), point.getChapterCompletionRate());
        assertEquals(2, point.getChapterTaskDone());
        assertEquals(4, point.getChapterTaskTotal());
        assertEquals(1, vo.getSummary().getAssessedPointCount());
    }

    @Test
    @DisplayName("章节树重复时按根 order_index 桥接任务点完成率")
    void chapterCompletionBridgesDuplicateChapterTrees() {
        stubCommon(List.of(chapter(CHAPTER_ID, "第一章", 1),
                chapter(951L, "计算机网络概述", 1)));
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);
        when(masteryComponent.evaluate(anyList(), eq(7L))).thenReturn(Map.of(
                POINT_ID, mastery(80, 2, 2)));
        when(chapterOutlineComponent.studentOutline(7L, COURSE_ID)).thenReturn(
                outline(951L, "计算机网络概述", 4, 2));
        when(userService.getById(7L)).thenReturn(user(7L, "张三", "2024001"));

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        KnowledgeGraphStudyOverviewVO.PointStudyVO point = vo.getPoints().get(0);
        assertEquals(951L, point.getChapterId());
        assertEquals("计算机网络概述", point.getChapterTitle());
        assertEquals(new BigDecimal("50.00"), point.getChapterCompletionRate());
    }

    @Test
    @DisplayName("学生大纲没有任务点时按任务点进度回退章节完成率")
    void chapterCompletionFallsBackToTaskPointProgress() {
        stubCommon(List.of(chapter(CHAPTER_ID, "第一章", 1),
                chapter(951L, "计算机网络概述", 1)));
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);
        when(masteryComponent.evaluate(anyList(), eq(7L))).thenReturn(Map.of(
                POINT_ID, mastery(80, 2, 2)));
        when(chapterOutlineComponent.studentOutline(7L, COURSE_ID))
                .thenReturn(Map.of("chapters", List.of()));
        when(chapterOutlineComponent.taskPointCompletion(7L, COURSE_ID)).thenReturn(
                Map.of(951L, new ChapterOutlineComponent.ChapterTaskPointProgress(1, 2)));
        when(userService.getById(7L)).thenReturn(user(7L, "张三", "2024001"));

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        KnowledgeGraphStudyOverviewVO.PointStudyVO point = vo.getPoints().get(0);
        assertEquals(951L, point.getChapterId());
        assertEquals(1, point.getChapterTaskDone());
        assertEquals(2, point.getChapterTaskTotal());
        assertEquals(new BigDecimal("50.00"), point.getChapterCompletionRate());
    }

    @Test
    @DisplayName("班级总览按点平均掌握度、按人汇总，未评估不进入分母")
    void classOverviewAggregatesPointsAndStudents() {
        stubCommon();
        when(courseAccessControl.isStudent(auth)).thenReturn(false);
        when(auth.getPrincipal()).thenReturn(99L);
        when(enrollmentService.list(
                ArgumentMatchers.<Wrapper<CourseEnrollment>>any())).thenReturn(List.of(
                enrollment(1L), enrollment(2L)));
        when(userService.listByIds(List.of(1L, 2L))).thenReturn(List.of(
                user(1L, "李四", "2024002"), user(2L, "王五", "2024003")));
        when(masteryComponent.evaluateForStudents(anyList(), eq(List.of(1L, 2L))))
                .thenReturn(Map.of(
                        1L, Map.of(POINT_ID, mastery(90, 2, 2)),
                        2L, Map.of(POINT_ID, mastery(50, 2, 1))));
        when(chapterOutlineComponent.taskPointCompletionForStudents(eq(COURSE_ID), eq(List.of(1L, 2L))))
                .thenReturn(Map.of(
                        1L, Map.of(CHAPTER_ID, new ChapterOutlineComponent.ChapterTaskPointProgress(2, 4)),
                        2L, Map.of(CHAPTER_ID, new ChapterOutlineComponent.ChapterTaskPointProgress(4, 4))));

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        assertEquals("class", vo.getScope());
        assertEquals(2, vo.getStudents().size());
        assertEquals(2, vo.getSummary().getStudentCount());
        KnowledgeGraphStudyOverviewVO.PointStudyVO point = vo.getPoints().get(0);
        assertEquals(new BigDecimal("70.00"), point.getMasteryScore());
        assertEquals(2, point.getAnsweredStudentCount());
        assertEquals(1, point.getWeakStudentCount());
        assertEquals(new BigDecimal("75.00"), point.getChapterCompletionRate());
        // 按人排序：薄弱学生在前
        assertEquals(2L, vo.getStudents().get(0).getStudentId());
        assertEquals(1, vo.getStudents().get(0).getWeakPointCount());
        assertEquals(new BigDecimal("100.00"), vo.getStudents().get(0).getAverageChapterCompletion());
    }

    private void stubCommon() {
        stubCommon(List.of(chapter(CHAPTER_ID, "第一章", 1)));
    }

    private void stubCommon(List<CourseChapter> chapters) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(POINT_ID);
        point.setCourseId(COURSE_ID);
        point.setName("网络体系结构");
        point.setPointType("CONCEPT");
        when(knowledgePointService.list(
                ArgumentMatchers.<Wrapper<KnowledgePoint>>any())).thenReturn(List.of(point));

        when(chapterService.list(
                ArgumentMatchers.<Wrapper<CourseChapter>>any())).thenReturn(chapters);

        ChapterKnowledgePoint mapping = new ChapterKnowledgePoint();
        mapping.setChapterId(CHAPTER_ID);
        mapping.setKnowledgePointId(POINT_ID);
        when(chapterKnowledgePointService.list(
                ArgumentMatchers.<Wrapper<ChapterKnowledgePoint>>any())).thenReturn(List.of(mapping));
    }

    private static CourseChapter chapter(Long id, String title, int order) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(COURSE_ID);
        chapter.setTitle(title);
        chapter.setOrderIndex(order);
        return chapter;
    }

    private static MasteryVO mastery(int score, int total, int answered) {
        MasteryVO vo = new MasteryVO();
        vo.setScore(new BigDecimal(score));
        vo.setLevel(score >= 85 ? "优秀" : score >= 60 ? "合格" : "待巩固");
        vo.setAnswered(true);
        vo.setTotalQuestions(total);
        vo.setAnsweredQuestions(answered);
        vo.setNote("测试");
        return vo;
    }

    private static Map<String, Object> outline(Long chapterId, String title, int total, int done) {
        return Map.of("chapters", List.of(Map.of(
                "id", chapterId,
                "title", title,
                "taskPointTotal", total,
                "taskPointDone", done)));
    }

    private static CourseEnrollment enrollment(Long studentId) {
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setStudentId(studentId);
        return enrollment;
    }

    private static User user(Long id, String fullName, String studentNo) {
        User user = new User();
        user.setId(id);
        user.setFullName(fullName);
        user.setUsername(fullName);
        user.setStudentId(studentNo);
        return user;
    }
}
