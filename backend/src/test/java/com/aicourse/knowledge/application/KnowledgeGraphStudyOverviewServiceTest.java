package com.aicourse.knowledge.application;

import com.aicourse.knowledge.model.ChapterKnowledgePoint;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.knowledge.domain.ChapterKnowledgePointService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.course.domain.chapter.ChapterOutlineComponent;
import com.aicourse.learning.domain.KnowledgeMasteryComponent;
import com.aicourse.knowledge.api.vo.KnowledgeGraphStudyOverviewVO;
import com.aicourse.learning.model.MasteryVO;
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
import static org.junit.jupiter.api.Assertions.assertNull;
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

    // ==================== 分支补充：空课、章节桥接、等级分档 ====================

    @Test
    @DisplayName("空课程 - 学生看自己，scope=student 且不返回任何点")
    void emptyCourse_student() {
        when(knowledgePointService.list(ArgumentMatchers.<Wrapper<KnowledgePoint>>any()))
                .thenReturn(List.of());
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        assertEquals("student", vo.getScope());
        assertEquals(7L, vo.getStudentId());
        assertEquals(0, vo.getPoints().size());
    }

    @Test
    @DisplayName("空课程 - 教师不指定学生时 scope=class，指定学生时 scope=student")
    void emptyCourse_teacherScopes() {
        when(knowledgePointService.list(ArgumentMatchers.<Wrapper<KnowledgePoint>>any()))
                .thenReturn(List.of());
        when(courseAccessControl.isStudent(auth)).thenReturn(false);
        when(auth.getPrincipal()).thenReturn(99L);
        assertEquals("class", service.build(COURSE_ID, null, auth).getScope());

        when(enrollmentService.hasApprovedEnrollment(8L, COURSE_ID)).thenReturn(true);
        KnowledgeGraphStudyOverviewVO perStudent = service.build(COURSE_ID, 8L, auth);
        assertEquals("student", perStudent.getScope());
        assertEquals(8L, perStudent.getStudentId());
    }

    @Test
    @DisplayName("教师看不在课的学生 403（未选课不返回空结果，避免误读成『没有学情』）")
    void teacherCannotReadNonEnrolledStudent() {
        when(courseAccessControl.isStudent(auth)).thenReturn(false);
        when(auth.getPrincipal()).thenReturn(99L);
        when(enrollmentService.hasApprovedEnrollment(8L, COURSE_ID)).thenReturn(false);

        assertThrows(BusinessException.class, () -> service.build(COURSE_ID, 8L, auth));
    }

    @Test
    @DisplayName("章节树 - total=0 的空壳章被跳过，子章按 order_index 也桥不到时不硬凑完成率")
    void chapterTree_skipsEmptyShellAndUnmappedChild() {
        stubCommon();
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);
        when(masteryComponent.evaluate(anyList(), eq(7L))).thenReturn(Map.of(
                POINT_ID, mastery(80, 2, 2)));
        java.util.Map<String, Object> nested = new java.util.LinkedHashMap<>();
        nested.put("id", CHAPTER_ID);
        nested.put("title", "第一章");
        nested.put("taskPointTotal", 0);
        nested.put("taskPointDone", 0);
        nested.put("children", List.of(Map.of(
                "id", 952L, "title", "未在平台建章的子节", "taskPointTotal", 3, "taskPointDone", 3)));
        when(chapterOutlineComponent.studentOutline(7L, COURSE_ID))
                .thenReturn(Map.of("chapters", List.of(nested)));
        // 姓名回退：fullName 为空白时用 username
        User blankName = user(7L, "   ", "2024001");
        blankName.setUsername("2024001");
        when(userService.getById(7L)).thenReturn(blankName);

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        KnowledgeGraphStudyOverviewVO.PointStudyVO point = vo.getPoints().get(0);
        assertEquals("2024001", vo.getStudentName());
        assertNull(point.getChapterId(), "空壳章不许冒充完成率来源");
        assertNull(point.getChapterCompletionRate());
    }

    @Test
    @DisplayName("章节树 - 无章节、无映射时点不带章节完成率（不是 0%）")
    void noChapters_meansNoChapterRate() {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(POINT_ID);
        point.setCourseId(COURSE_ID);
        point.setName("孤立知识点");
        point.setPointType("CONCEPT");
        when(knowledgePointService.list(ArgumentMatchers.<Wrapper<KnowledgePoint>>any()))
                .thenReturn(List.of(point));
        when(chapterService.list(ArgumentMatchers.<Wrapper<CourseChapter>>any())).thenReturn(List.of());
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);
        when(masteryComponent.evaluate(anyList(), eq(7L))).thenReturn(Map.of());
        when(chapterOutlineComponent.studentOutline(7L, COURSE_ID)).thenReturn(Map.of("chapters", List.of()));
        // 大纲无任务点时回退到章节任务点口径；这里显式给空表，避免 null 当空集合用
        when(chapterOutlineComponent.taskPointCompletion(7L, COURSE_ID)).thenReturn(Map.of());

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        KnowledgeGraphStudyOverviewVO.PointStudyVO row = vo.getPoints().get(0);
        assertEquals("未评估", row.getMasteryLevel());
        assertEquals("该知识点暂无学情数据", row.getNote());
        assertNull(row.getChapterId());
    }

    @Test
    @DisplayName("知识点沿父链找到 CHAPTER 节点后按归一化标题挂章（空格与大小写不影响）")
    void pointResolvesChapterThroughParentChain() {
        KnowledgePoint leaf = new KnowledgePoint();
        leaf.setId(10L);
        leaf.setCourseId(COURSE_ID);
        leaf.setName("三次握手");
        leaf.setPointType("CONCEPT");
        leaf.setParentId(11L);
        KnowledgePoint parent = new KnowledgePoint();
        parent.setId(11L);
        parent.setCourseId(COURSE_ID);
        parent.setName(" 第 一 章 ");
        parent.setPointType("CHAPTER");
        when(knowledgePointService.list(ArgumentMatchers.<Wrapper<KnowledgePoint>>any()))
                .thenReturn(List.of(leaf, parent));
        when(chapterService.list(ArgumentMatchers.<Wrapper<CourseChapter>>any()))
                .thenReturn(List.of(chapter(CHAPTER_ID, "第一章", 1)));
        when(chapterKnowledgePointService.list(
                ArgumentMatchers.<Wrapper<ChapterKnowledgePoint>>any())).thenReturn(List.of());
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);
        when(masteryComponent.evaluate(anyList(), eq(7L))).thenReturn(Map.of());
        when(chapterOutlineComponent.studentOutline(7L, COURSE_ID))
                .thenReturn(outline(CHAPTER_ID, "第一章", 4, 4));

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        KnowledgeGraphStudyOverviewVO.PointStudyVO leafRow = vo.getPoints().stream()
                .filter(r -> Long.valueOf(10L).equals(r.getPointId())).findFirst().orElseThrow();
        assertEquals(CHAPTER_ID, leafRow.getChapterId());
        assertEquals(new BigDecimal("100.00"), leafRow.getChapterCompletionRate());
    }

    @Test
    @DisplayName("章节完成率 - 父链成环时按访问集收口，不死循环")
    void chapterWithParentCycleDoesNotLoop() {
        CourseChapter first = chapter(CHAPTER_ID, "第一章", 1);
        first.setParentId(901L);
        CourseChapter second = chapter(901L, "环里的另一章", 2);
        second.setParentId(CHAPTER_ID);
        stubCommon(List.of(first, second));
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        when(auth.getPrincipal()).thenReturn(7L);
        when(masteryComponent.evaluate(anyList(), eq(7L))).thenReturn(Map.of(
                POINT_ID, mastery(80, 2, 2)));
        // 完成率记在祖先章 901 上，需回退到环内章的 orderIndex 才能桥接
        when(chapterOutlineComponent.studentOutline(7L, COURSE_ID))
                .thenReturn(outline(901L, "环里的另一章", 2, 1));
        when(userService.getById(7L)).thenReturn(user(7L, "张三", "2024001"));

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        // 桥接按根 order_index 取「任务点更多」的一条，不应抛栈溢出或挂住
        assertEquals(1, vo.getPoints().size());
    }

    @Test
    @DisplayName("班级聚合 - 掌握度按 85/70/60 分档，未作答点标未评估且不进分母")
    void classLevelBandsAndUnanswered() {
        when(knowledgePointService.list(ArgumentMatchers.<Wrapper<KnowledgePoint>>any()))
                .thenReturn(List.of(
                        point(1L, "优秀点"), point(2L, "良好点"), point(3L, "合格点"),
                        point(4L, "待巩固点"), point(5L, "未作答点")));
        when(chapterService.list(ArgumentMatchers.<Wrapper<CourseChapter>>any()))
                .thenReturn(List.of(chapter(CHAPTER_ID, "第一章", 1)));
        when(chapterKnowledgePointService.list(
                ArgumentMatchers.<Wrapper<ChapterKnowledgePoint>>any())).thenReturn(List.of());
        when(courseAccessControl.isStudent(auth)).thenReturn(false);
        when(auth.getPrincipal()).thenReturn(99L);
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(1L)));
        when(userService.listByIds(List.of(1L))).thenReturn(List.of(user(1L, "李四", "2024002")));
        MasteryVO notAnswered = mastery(0, 2, 0);
        notAnswered.setAnswered(false);
        when(masteryComponent.evaluateForStudents(anyList(), eq(List.of(1L)))).thenReturn(Map.of(
                1L, Map.of(
                        1L, mastery(90, 2, 2),
                        2L, mastery(75, 2, 2),
                        3L, mastery(60, 2, 2),
                        4L, mastery(50, 2, 1),
                        5L, notAnswered)));
        when(chapterOutlineComponent.taskPointCompletionForStudents(COURSE_ID, List.of(1L)))
                .thenReturn(Map.of());

        KnowledgeGraphStudyOverviewVO vo = service.build(COURSE_ID, null, auth);

        assertEquals(List.of("优秀", "良好", "合格", "待巩固", "未评估"),
                vo.getPoints().stream()
                        .map(KnowledgeGraphStudyOverviewVO.PointStudyVO::getMasteryLevel).toList());
        assertEquals(1, vo.getPoints().get(0).getAnsweredStudentCount(), "只有一名学生作答，计数按人不是按点");
        assertEquals("班级暂无作答记录", vo.getPoints().get(4).getNote());
        assertEquals(1, vo.getStudents().size());
        assertEquals(4, vo.getStudents().get(0).getAssessedPointCount());
        assertEquals(1, vo.getStudents().get(0).getWeakPointCount());
    }

    private static KnowledgePoint point(Long id, String name) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setCourseId(COURSE_ID);
        point.setName(name);
        point.setPointType("CONCEPT");
        point.setOrderIndex(id.intValue());
        return point;
    }
}
