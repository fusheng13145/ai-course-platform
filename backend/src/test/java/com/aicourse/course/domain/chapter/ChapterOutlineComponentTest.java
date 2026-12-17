package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.learning.model.ChapterQuizAttempt;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.Question;
import com.aicourse.storage.model.Resource;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.course.infrastructure.ChapterUnlockStateMapper;
import com.aicourse.learning.infrastructure.ChapterQuizAttemptMapper;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.course.domain.chapter.ChapterItemViewComponent.Resolved;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 章节学习大纲（V46）：章节树、任务点可见性、教师完成人数、学生完成态、上一节 / 下一节。
 * 视图协作者用真实实现（资料 / 作业 / 题目取数打桩），顺带钉住任务点出参的形状。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChapterOutlineComponentTest {

    private static final Long COURSE = 10L;
    private static final Long STUDENT = 1L;

    @Mock private CourseChapterService chapterService;
    @Mock private ChapterItemReconcileComponent reconcileComponent;
    @Mock private ChapterItemProgressMapper progressMapper;
    @Mock private ChapterQuizAttemptMapper attemptMapper;
    @Mock private SubmissionService submissionService;
    @Mock private CourseEnrollmentService enrollmentService;
    @Mock private CourseService courseService;
    @Mock private ChapterUnlockStateMapper unlockStateMapper;
    @Mock private ResourceService resourceService;
    @Mock private TaskService taskService;
    @Mock private QuestionService questionService;

    private ChapterOutlineComponent component;
    private ChapterItemViewComponent view;
    private final Map<Long, List<ChapterItem>> byChapter = new HashMap<>();
    private final List<CourseChapter> chapters = new ArrayList<>();

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> type : List.of(ChapterItem.class, ChapterItemProgress.class, ChapterQuizAttempt.class,
                CourseChapter.class, CourseEnrollment.class, Submission.class)) {
            TableInfoHelper.initTableInfo(assistant, type);
        }
        view = new ChapterItemViewComponent(resourceService, taskService, questionService);
        component = new ChapterOutlineComponent(chapterService, reconcileComponent, view, progressMapper,
                attemptMapper, submissionService, enrollmentService, courseService, unlockStateMapper);

        chapters.add(chapter(1L, null, 1, true, "<p>旧正文</p>"));
        chapters.add(chapter(2L, null, 2, false, "   "));
        chapters.add(chapter(3L, 1L, null, true, null));
        chapters.add(chapter(4L, 999L, 3, true, "x"));
        chapters.add(chapter(null, 1L, null, true, null));
        when(chapterService.list(any(Wrapper.class))).thenReturn(chapters);
        chapters.forEach(chapter -> when(chapterService.getById(chapter.getId())).thenReturn(chapter));

        byChapter.put(1L, new ArrayList<>(List.of(
                item(1L, 1L, ChapterItem.TYPE_PAGE, true),
                item(2L, 1L, ChapterItem.TYPE_VIDEO, true),
                item(3L, 1L, ChapterItem.TYPE_DOCUMENT, false),
                item(4L, 1L, ChapterItem.TYPE_QUIZ, true),
                item(5L, 1L, ChapterItem.TYPE_ASSIGNMENT, true))));
        byChapter.put(2L, new ArrayList<>(List.of(
                item(7L, 2L, ChapterItem.TYPE_PAGE, false),
                item(8L, 2L, "WEIRD", false))));
        byChapter.put(3L, new ArrayList<>(List.of(item(6L, 3L, ChapterItem.TYPE_ASSIGNMENT, true))));
        byChapter.put(4L, new ArrayList<>(List.of(
                item(9L, 4L, ChapterItem.TYPE_VIDEO, false),
                item(10L, 4L, ChapterItem.TYPE_ASSIGNMENT, false),
                item(11L, 4L, ChapterItem.TYPE_QUIZ, true),
                item(12L, 4L, ChapterItem.TYPE_ASSIGNMENT, true),
                item(null, 4L, ChapterItem.TYPE_PAGE, false),
                item(14L, 4L, ChapterItem.TYPE_DOCUMENT, false))));
        when(reconcileComponent.itemsByChapter(COURSE)).thenReturn(byChapter);

        ChapterItem page = byChapter.get(1L).get(0);
        page.setContent("<p>概述</p>");
        ChapterItem video = byChapter.get(1L).get(1);
        video.setResourceId(55L);
        video.setRequiredValue(80);
        ChapterItem missingDocument = byChapter.get(1L).get(2);
        missingDocument.setResourceId(56L);
        missingDocument.setRequiredValue(0);
        ChapterItem quiz = byChapter.get(1L).get(3);
        quiz.setQuestionIds("[101,102]");
        quiz.setQuestionScores("{\"101\":5}");
        quiz.setMaxAttempts(2);
        byChapter.get(1L).get(4).setTaskId(21L);
        byChapter.get(2L).get(0).setContent("草稿");
        byChapter.get(2L).get(0).setIsPublished(false);
        byChapter.get(2L).get(1).setTitle(null);
        byChapter.get(3L).get(0).setTaskId(22L);
        byChapter.get(4L).get(0).setResourceId(57L);
        byChapter.get(4L).get(0).setIsPublished(false);
        ChapterItem brokenQuiz = byChapter.get(4L).get(2);
        brokenQuiz.setQuestionIds("not-json");
        brokenQuiz.setQuestionScores("bad");
        byChapter.get(4L).get(3).setTaskId(23L);
        byChapter.get(4L).get(5).setResourceId(58L);

        when(resourceService.listByIds(anyList())).thenReturn(List.of(
                resource(55L, "Lecture.mp4", "video/mp4"),
                resource(57L, "a.pdf", "application/pdf"),
                resource(null, "坏行.pdf", "application/pdf")));
        when(taskService.listByIds(anyList())).thenReturn(List.of(
                task(21L, "PUBLISHED", null, new BigDecimal("100")),
                task(22L, "DRAFT", false, new BigDecimal("50")),
                task(23L, null, true, null)));
        Question question = new Question();
        question.setId(101L);
        question.setScore(new BigDecimal("10"));
        when(questionService.listByIds(anyList())).thenReturn(List.of(question));
        when(enrollmentService.count(any(Wrapper.class))).thenReturn(4L);
    }

    private CourseChapter chapter(Long id, Long parentId, Integer order, boolean published, String content) {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(id);
        chapter.setCourseId(COURSE);
        chapter.setParentId(parentId);
        chapter.setOrderIndex(order);
        chapter.setIsPublished(published);
        chapter.setContent(content);
        chapter.setTitle(id == null ? "坏章节" : "第" + id + "章");
        return chapter;
    }

    @Test
    @DisplayName("图谱学情：按章任务点完成率只数已发布任务点，并忽略非任务点进度")
    void taskPointCompletionCountsOnlyPublishedTaskPoints() {
        ChapterItem published = item(101L, 1L, ChapterItem.TYPE_PAGE, true);
        ChapterItem unpublished = item(102L, 1L, ChapterItem.TYPE_VIDEO, true);
        unpublished.setIsPublished(false);
        ChapterItem plainItem = item(103L, 1L, ChapterItem.TYPE_PAGE, false);
        when(reconcileComponent.itemsByChapter(COURSE))
                .thenReturn(Map.of(1L, List.of(published, unpublished, plainItem)));
        when(progressMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                progress(101L), progress(102L), progress(103L)));

        Map<Long, ChapterOutlineComponent.ChapterTaskPointProgress> result =
                component.taskPointCompletion(STUDENT, COURSE);

        assertEquals(new ChapterOutlineComponent.ChapterTaskPointProgress(1, 1), result.get(1L));
    }

    @Test
    @DisplayName("班级任务点完成率：空入参/全 null 学生/正常批量/副本章节回退")
    void taskPointCompletionForStudents_coversBatchAndFallback() {
        assertTrue(component.taskPointCompletionForStudents(null, List.of(STUDENT)).isEmpty());
        assertTrue(component.taskPointCompletionForStudents(COURSE, null).isEmpty());
        assertTrue(component.taskPointCompletionForStudents(COURSE, List.of()).isEmpty());
        assertTrue(component.taskPointCompletionForStudents(COURSE, Arrays.asList(null, null)).isEmpty());

        // 正常批量：两个学生，一个完成、一个未完成；进度行含空学生/空任务点需被忽略
        ChapterItemProgress other = progress(1L);
        other.setStudentId(2L);
        ChapterItemProgress nullStudent = progress(2L);
        nullStudent.setStudentId(null);
        ChapterItemProgress nullItem = progress(null);
        when(progressMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                progress(1L), progress(2L), progress(4L), progress(5L),
                progress(6L), progress(11L), progress(12L), other, nullStudent, nullItem));
        Map<Long, Map<Long, ChapterOutlineComponent.ChapterTaskPointProgress>> normal =
                component.taskPointCompletionForStudents(COURSE, Arrays.asList(STUDENT, 2L, STUDENT, null));
        assertEquals(2, normal.size());
        assertEquals(new ChapterOutlineComponent.ChapterTaskPointProgress(4, 4),
                normal.get(STUDENT).get(1L));
        // 第 3 章唯一任务点挂的作业是 DRAFT，对学生不可见，不进入班级完成率
        assertFalse(normal.get(STUDENT).containsKey(3L));
        assertEquals(new ChapterOutlineComponent.ChapterTaskPointProgress(2, 2),
                normal.get(STUDENT).get(4L));
        assertEquals(new ChapterOutlineComponent.ChapterTaskPointProgress(1, 4),
                normal.get(2L).get(1L));

        // 已发布章节没有可见任务点 -> 回退到全部章节的已发布任务点
        ChapterItem fallbackItem = item(201L, 2L, ChapterItem.TYPE_PAGE, true);
        Map<Long, List<ChapterItem>> fallbackMap = new HashMap<>();
        fallbackMap.put(2L, List.of(fallbackItem));
        when(reconcileComponent.itemsByChapter(COURSE)).thenReturn(fallbackMap);
        when(progressMapper.selectList(any(Wrapper.class))).thenReturn(List.of(progress(201L)));
        Map<Long, Map<Long, ChapterOutlineComponent.ChapterTaskPointProgress>> fallback =
                component.taskPointCompletionForStudents(COURSE, List.of(STUDENT));
        assertEquals(new ChapterOutlineComponent.ChapterTaskPointProgress(1, 1),
                fallback.get(STUDENT).get(2L));
    }

    private ChapterItemProgress progress(Long itemId) {
        ChapterItemProgress progress = new ChapterItemProgress();
        progress.setItemId(itemId);
        progress.setStudentId(STUDENT);
        progress.setCourseId(COURSE);
        progress.setCompleted(true);
        return progress;
    }

    private ChapterItem item(Long id, Long chapterId, String type, boolean taskPoint) {
        ChapterItem item = new ChapterItem();
        item.setId(id);
        item.setChapterId(chapterId);
        item.setCourseId(COURSE);
        item.setItemType(type);
        item.setTitle(type);
        item.setIsTaskPoint(taskPoint);
        item.setIsPublished(true);
        item.setOrderIndex(0);
        return item;
    }

    private Resource resource(Long id, String fileName, String fileType) {
        Resource resource = new Resource();
        resource.setId(id);
        resource.setCourseId(COURSE);
        resource.setFileName(fileName);
        resource.setFileType(fileType);
        return resource;
    }

    private Task task(Long id, String status, Boolean published, BigDecimal maxScore) {
        Task task = new Task();
        task.setId(id);
        task.setCourseId(COURSE);
        task.setTitle("作业" + id);
        task.setStatus(status);
        task.setIsPublished(published);
        task.setMaxScore(maxScore);
        if (maxScore != null) {
            task.setDueDate(LocalDateTime.of(2026, 12, 31, 23, 59));
        }
        return task;
    }

    private ChapterItemProgress progress(Long itemId, boolean completed) {
        ChapterItemProgress progress = new ChapterItemProgress();
        progress.setStudentId(STUDENT);
        progress.setItemId(itemId);
        progress.setCompleted(completed);
        if (completed) {
            progress.setCompletedAt(LocalDateTime.of(2026, 12, 1, 9, 0));
        } else {
            progress.setWatchedSeconds(40);
            progress.setLastPosition(40);
            progress.setTotalDuration(100);
        }
        return progress;
    }

    private Submission submission(Long taskId, Integer attempt, String status, String score) {
        Submission submission = new Submission();
        submission.setStudentId(STUDENT);
        submission.setTaskId(taskId);
        submission.setAttemptNumber(attempt);
        submission.setStatus(status);
        submission.setScore(score == null ? null : new BigDecimal(score));
        return submission;
    }

    private ChapterQuizAttempt attempt(Long itemId, int attemptNo, String totalScore) {
        ChapterQuizAttempt attempt = new ChapterQuizAttempt();
        attempt.setStudentId(STUDENT);
        attempt.setItemId(itemId);
        attempt.setAttemptNo(attemptNo);
        attempt.setTotalScore(totalScore == null ? null : new BigDecimal(totalScore));
        return attempt;
    }

    private void stubStudentRecords() {
        // 完成态只来自 chapter_item_progress（V47 起唯一真相源）：
        // 任务点 1（图文）已完成、任务点 5（作业 21，提交后回写）已完成；
        // 任务点 12（作业 23）虽有提交记录但没有进度行 —— 提交记录不参与完成判定。
        when(progressMapper.selectList(any())).thenReturn(List.of(
                progress(1L, true), progress(2L, false), progress(5L, true)));
        when(submissionService.list(any(Wrapper.class))).thenReturn(List.of(
                submission(21L, 1, "SUBMITTED", "80"),
                submission(21L, 2, "GRADED", "90"),
                submission(23L, null, "SUBMITTED", "60"),
                submission(23L, null, "GRADED", "70")));
        when(attemptMapper.selectList(any())).thenReturn(List.of(
                attempt(4L, 1, "15"), attempt(4L, 2, null), attempt(4L, 3, "12")));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> items(Map<String, Object> node) {
        return (List<Map<String, Object>>) node.get("items");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> children(Map<String, Object> node) {
        return (List<Map<String, Object>>) node.get("children");
    }

    private static Map<String, Object> find(List<Map<String, Object>> rows, String key, Object value) {
        return rows.stream().filter(row -> Objects.equals(value, row.get(key))).findFirst().orElseThrow();
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("教师大纲-全量章节与任务点（含未发布），附完成人数与完成率，父子章节成树")
    void teacherOutline() {
        when(progressMapper.selectMaps(any())).thenReturn(List.of(
                Map.of("itemId", 1L, "cnt", 3L), Map.of("itemId", 2, "cnt", 1)));

        Map<String, Object> result = component.teacherOutline(COURSE);

        assertEquals(4L, result.get("studentCount"));
        assertEquals(7, result.get("taskPointTotal"), "未发布章节的任务点也计入教师口径");
        List<Map<String, Object>> roots = (List<Map<String, Object>>) result.get("chapters");
        assertEquals(List.of(1L, 2L, 4L), roots.stream().map(node -> node.get("id")).toList(),
                "按排序号成树，父章节缺失的章节提升为根");
        Map<String, Object> first = roots.get(0);
        assertEquals(Arrays.asList(3L, null), children(first).stream().map(node -> node.get("id")).toList(),
                "子章节挂在父章节下，缺 id 的章节也不从树上消失");
        assertEquals(true, first.get("hasLegacyContent"));
        assertEquals(false, roots.get(1).get("hasLegacyContent"), "空白正文不算旧正文");
        assertEquals(false, roots.get(1).get("isPublished"));

        List<Map<String, Object>> firstItems = items(first);
        assertEquals(5, firstItems.size());
        assertEquals(4L, first.get("taskPointTotal"), "不计任务点的文档不在其列");
        Map<String, Object> page = find(firstItems, "id", 1L);
        assertEquals(60, page.get("requiredValue"), "图文缺省 60 秒");
        assertEquals(3L, page.get("completedCount"));
        assertEquals(75.0, page.get("completionRate"));
        assertFalse(page.containsKey("content"), "大纲不带正文");
        Map<String, Object> video = find(firstItems, "id", 2L);
        assertEquals("Lecture.mp4", video.get("fileName"));
        assertEquals(false, video.get("resourceMissing"));
        assertEquals(80, video.get("requiredValue"));
        assertEquals(25.0, video.get("completionRate"));
        Map<String, Object> document = find(firstItems, "id", 3L);
        assertEquals(true, document.get("resourceMissing"), "资料已被删除");
        assertNull(document.get("fileName"));
        assertEquals(1, document.get("requiredValue"), "低于下限夹到 1 秒");
        Map<String, Object> quiz = find(firstItems, "id", 4L);
        assertEquals(2, quiz.get("questionCount"));
        assertEquals(new BigDecimal("5"), quiz.get("fullScore"), "缺分值的题目已不在题库，按 0 计");
        assertEquals(2, quiz.get("maxAttempts"));
        Map<String, Object> assignment = find(firstItems, "id", 5L);
        assertEquals("作业21", assignment.get("taskTitle"));
        assertEquals(true, assignment.get("taskPublished"));
        assertEquals("2026-12-31T23:59", assignment.get("dueDate"));
        assertEquals(new BigDecimal("100"), assignment.get("maxScore"));
        assertEquals(0L, assignment.get("completedCount"), "完成人数只认 chapter_item_progress（V47）");
        assertEquals(0.0, assignment.get("completionRate"));

        List<Map<String, Object>> weird = items(roots.get(1));
        assertEquals(false, find(weird, "id", 7L).get("isPublished"));
        assertFalse(find(weird, "id", 7L).containsKey("content"), "大纲不带正文");
        Map<String, Object> unknown = find(weird, "id", 8L);
        assertEquals("WEIRD", unknown.get("itemType"));
        assertNull(unknown.get("title"));
        assertFalse(unknown.containsKey("resourceId"), "未知类型不编造载荷");
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("学生大纲-只看已发布章节里的可见任务点，完成度只数计入任务点的项")
    void studentOutline() {
        stubStudentRecords();

        Map<String, Object> result = component.studentOutline(STUDENT, COURSE);

        assertEquals(6, result.get("taskPointTotal"), "草稿作业、未发布任务点、资料缺失的任务点都不计");
        assertEquals(2, result.get("taskPointDone"), "完成态只认 chapter_item_progress：图文 + 已回写的作业");
        assertEquals(33L, result.get("completionPercent"));
        List<Map<String, Object>> roots = (List<Map<String, Object>>) result.get("chapters");
        assertEquals(List.of(1L, 4L), roots.stream().map(node -> node.get("id")).toList(), "未发布章节不出现");

        Map<String, Object> first = roots.get(0);
        assertEquals(4, first.get("taskPointTotal"));
        assertEquals(2, first.get("taskPointDone"));
        assertEquals(false, first.get("allDone"));
        List<Map<String, Object>> firstItems = items(first);
        assertEquals(List.of(1L, 2L, 4L, 5L), firstItems.stream().map(row -> row.get("id")).toList());
        assertEquals(true, find(firstItems, "id", 1L).get("completed"));
        assertEquals("2026-12-01T09:00", find(firstItems, "id", 1L).get("completedAt"));
        Map<String, Object> video = find(firstItems, "id", 2L);
        assertEquals(false, video.get("completed"));
        assertEquals(40, video.get("watchedSeconds"));
        assertEquals(100, video.get("totalDuration"));
        assertEquals(0, video.get("dwellSeconds"), "视频没有停留时长读数时给 0 而不是 null");
        Map<String, Object> quiz = find(firstItems, "id", 4L);
        assertEquals(3, quiz.get("attemptCount"));
        assertEquals(new BigDecimal("15"), quiz.get("bestScore"), "无成绩的那次作答不参与最佳成绩");
        assertEquals(new BigDecimal("12"), quiz.get("lastScore"));
        assertEquals(false, quiz.get("canRetake"), "已用完 2 次机会");
        Map<String, Object> assignment = find(firstItems, "id", 5L);
        assertEquals(true, assignment.get("submitted"));
        assertEquals("GRADED", assignment.get("submissionStatus"), "取作答序号最大的那次提交");
        assertEquals(new BigDecimal("90"), assignment.get("submissionScore"));
        assertEquals(true, assignment.get("completed"), "完成态来自 chapter_item_progress 的回写");

        List<Map<String, Object>> last = items(roots.get(1));
        assertEquals(Arrays.asList(11L, 12L, null), last.stream().map(row -> row.get("id")).toList(),
                "未发布任务点、没挂作业的任务点、资料缺失的任务点都不出现");
        Map<String, Object> brokenQuiz = find(last, "id", 11L);
        assertEquals(0, brokenQuiz.get("attemptCount"));
        assertNull(brokenQuiz.get("bestScore"));
        assertEquals(true, brokenQuiz.get("canRetake"), "不限次数");
        assertEquals(0, brokenQuiz.get("questionCount"), "题目载荷损坏按空处理");
        Map<String, Object> legacyDone = find(last, "id", 12L);
        assertEquals(false, legacyDone.get("completed"), "V47：提交记录不再参与完成判定，只有 chapter_item_progress 说了算");
        assertEquals("GRADED", legacyDone.get("submissionStatus"), "提交状态仍照常展示");

        Map<String, Object> child = children(first).get(0);
        assertEquals(0, child.get("taskPointTotal"), "作业未发布的任务点不计");
        assertEquals(false, child.get("allDone"), "没有任务点的章节不算全部完成");
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("顺序解锁-开启后后续章节锁定并可拦截，关闭时全部可进")
    void sequentialUnlock() {
        stubStudentRecords();
        assertEquals(ApiCode.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> component.assertChapterUnlocked(STUDENT, null, 1L)).getCode());
        assertEquals(ApiCode.BAD_REQUEST, assertThrows(BusinessException.class,
                () -> component.assertChapterUnlocked(STUDENT, COURSE, null)).getCode());
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.assertChapterUnlocked(STUDENT, COURSE, 1L)).getCode());
        Course course = new Course();
        course.setSequentialUnlock(true);
        when(courseService.getById(COURSE)).thenReturn(course);
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.assertChapterUnlocked(STUDENT, COURSE, 99L)).getCode());
        CourseChapter foreign = chapter(6L, null, 6, true, null);
        foreign.setCourseId(99L);
        when(chapterService.getById(6L)).thenReturn(foreign);
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.assertChapterUnlocked(STUDENT, COURSE, 6L)).getCode());

        Map<String, Object> outline = component.studentOutline(STUDENT, COURSE);
        List<Map<String, Object>> roots = (List<Map<String, Object>>) outline.get("chapters");
        assertEquals(true, outline.get("sequentialUnlock"));
        assertEquals(false, roots.get(0).get("locked"), "第一章默认解锁");
        assertEquals(true, roots.get(1).get("locked"), "第一章未完成任务点，第二章锁定");
        assertEquals("完成上一章节后解锁", roots.get(1).get("lockReason"));

        component.assertChapterUnlocked(STUDENT, COURSE, 1L);
        assertEquals(ApiCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> component.assertChapterUnlocked(STUDENT, COURSE, 4L)).getCode());

        // 免锁章节：即使前一章未完成也可直接进入
        chapters.get(3).setUnlockExempt(true);
        List<Map<String, Object>> exemptRoots = (List<Map<String, Object>>)
                component.studentOutline(STUDENT, COURSE).get("chapters");
        assertEquals(false, exemptRoots.get(1).get("locked"), "免锁章节不要求先完成上一章");
        chapters.get(3).setUnlockExempt(false);

        // 父章节锁定时，其子章节一并锁定（免锁也只在本级生效）
        CourseChapter nested = chapter(5L, 4L, 1, true, null);
        nested.setUnlockExempt(true);
        chapters.add(nested);
        when(chapterService.getById(5L)).thenReturn(nested);
        List<Map<String, Object>> lockedTree = (List<Map<String, Object>>)
                component.studentOutline(STUDENT, COURSE).get("chapters");
        assertEquals(true, children(lockedTree.get(1)).get(0).get("locked"), "父章节锁定则子章节锁定");

        course.setSequentialUnlock(false);
        Map<String, Object> open = component.studentOutline(STUDENT, COURSE);
        List<Map<String, Object>> openRoots = (List<Map<String, Object>>) open.get("chapters");
        assertEquals(false, openRoots.get(1).get("locked"), "关闭顺序解锁后全部可进");
        component.assertChapterUnlocked(STUDENT, COURSE, 4L);
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("L2-01 显式解锁模式：MASTERY 阈值/豁免真实拦截章节入口，规则查询与大纲同源")
    void explicitMasteryAndExemptionGateChapterEntry() {
        stubStudentRecords();
        Course course = new Course();
        course.setSequentialUnlock(false);
        when(courseService.getById(COURSE)).thenReturn(course);
        chapters.get(2).setUnlockMode("MASTERY");
        chapters.get(2).setUnlockThreshold(new BigDecimal("70"));
        when(unlockStateMapper.selectExemptChapterIds(COURSE, STUDENT)).thenReturn(List.of());
        when(unlockStateMapper.selectMasteryAverage(COURSE, STUDENT)).thenReturn(0.5);

        // 掌握度 50% < 70%：显式 MASTERY 章节锁定，即使课程级顺序解锁关闭
        assertEquals(ApiCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> component.assertChapterUnlocked(STUDENT, COURSE, 3L)).getCode());
        Map<String, Object> locked = component.chapterAccess(STUDENT, COURSE);
        assertEquals(50.0, locked.get("masteryAverage"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) locked.get("chapters");
        Map<String, Object> row3 = rows.stream().filter(r -> Long.valueOf(3L).equals(((Number) r.get("id")).longValue()))
                .findFirst().orElseThrow();
        assertEquals("MASTERY", row3.get("mode"));
        assertEquals(false, row3.get("unlocked"));
        assertEquals(new BigDecimal("70"), row3.get("unlock_threshold"));

        // 达到阈值即可进入
        when(unlockStateMapper.selectMasteryAverage(COURSE, STUDENT)).thenReturn(0.7);
        component.assertChapterUnlocked(STUDENT, COURSE, 3L);

        // 未达阈值但有按学生豁免则放行
        when(unlockStateMapper.selectMasteryAverage(COURSE, STUDENT)).thenReturn(0.2);
        assertEquals(ApiCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> component.assertChapterUnlocked(STUDENT, COURSE, 3L)).getCode());
        when(unlockStateMapper.selectExemptChapterIds(COURSE, STUDENT)).thenReturn(List.of(3L));
        component.assertChapterUnlocked(STUDENT, COURSE, 3L);
        assertEquals(true, ((List<Map<String, Object>>) component.chapterAccess(STUDENT, COURSE).get("chapters"))
                .stream().filter(r -> Long.valueOf(3L).equals(((Number) r.get("id")).longValue()))
                .findFirst().orElseThrow().get("exempt"));

        // 显式 OPEN 章节不受课程级顺序解锁约束；后续 SEQUENTIAL 受前章完成度约束
        chapters.get(0).setUnlockMode("SEQUENTIAL");
        chapters.get(2).setUnlockMode("OPEN");
        when(unlockStateMapper.selectExemptChapterIds(COURSE, STUDENT)).thenReturn(List.of());
        component.assertChapterUnlocked(STUDENT, COURSE, 3L);
    }

    @Test
    @DisplayName("学生大纲-未登录访客可看开放课程的大纲，但没有完成态")
    void studentOutlineWithoutUser() {
        Map<String, Object> result = component.studentOutline(null, COURSE);

        assertEquals(0, result.get("taskPointDone"));
        assertEquals(0L, result.get("completionPercent"));
        verify(progressMapper, never()).selectList(any());
        verify(submissionService, never()).list(any(Wrapper.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("章节学习页-学生取可见任务点与本人进度，并给出上一节 / 下一节")
    void chapterItems_student() {
        stubStudentRecords();

        Map<String, Object> first = component.chapterItems(1L, true, STUDENT);
        assertNull(first.get("prevChapterId"));
        assertEquals(4L, first.get("nextChapterId"), "前序序列只含已发布章节");
        assertNull(first.get("studentCount"), "学生视图不带班级人数");
        assertEquals("第1章", ((Map<String, Object>) first.get("chapter")).get("title"));
        List<Map<String, Object>> firstItems = items(first);
        assertEquals("<p>概述</p>", find(firstItems, "id", 1L).get("content"), "学习页带正文");
        assertFalse(find(firstItems, "id", 5L).containsKey("completedCount"), "学生视图不带班级完成人数");

        Map<String, Object> fourth = component.chapterItems(4L, true, STUDENT);
        assertEquals(1L, fourth.get("prevChapterId"));
        assertEquals(3L, fourth.get("nextChapterId"));
        assertEquals("", find(items(fourth), "id", null).get("content"), "正文为空给空串而不是 null");

        Map<String, Object> third = component.chapterItems(3L, true, STUDENT);
        assertEquals(4L, third.get("prevChapterId"));
        assertNull(third.get("nextChapterId"), "最后一节没有下一节");
        assertTrue(items(third).isEmpty(), "作业未发布的任务点学生看不到");
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("章节学习页-教师取全量任务点（含未发布）并附完成人数")
    void chapterItems_teacher() {
        when(progressMapper.selectMaps(any())).thenReturn(List.of(Map.of("itemId", 7L, "cnt", 2L)));

        Map<String, Object> draft = component.chapterItems(2L, false, null);

        assertEquals(4L, draft.get("studentCount"));
        assertEquals(1L, draft.get("prevChapterId"));
        assertEquals(4L, draft.get("nextChapterId"), "教师序列含未发布章节");
        List<Map<String, Object>> rows = items(draft);
        assertEquals(List.of(7L, 8L), rows.stream().map(row -> row.get("id")).toList(), "未发布任务点教师可见");
        assertEquals("草稿", find(rows, "id", 7L).get("content"));
        assertEquals(2L, find(rows, "id", 7L).get("completedCount"));
        assertEquals(50.0, find(rows, "id", 7L).get("completionRate"));

        assertNull(component.chapterItems(99L, false, null), "章节不存在返回 null");
        Map<String, Object> broken = component.chapterItems(null, false, null);
        assertNull(broken.get("prevChapterId"), "缺 id 的章节不在序列里");
        assertNull(broken.get("nextChapterId"));
    }

    @Test
    @DisplayName("可读性-课程不存在 404；未选课且课程未开放 403；已选课或课程开放可读")
    void assertStudentReadable() {
        when(courseService.getById(COURSE)).thenReturn(null);
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.assertStudentReadable(STUDENT, COURSE)).getCode());
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.assertStudentReadable(STUDENT, null)).getCode());

        Course course = new Course();
        course.setStatus("CLOSED");
        when(courseService.getById(COURSE)).thenReturn(course);
        when(enrollmentService.hasApprovedEnrollment(STUDENT, COURSE)).thenReturn(false);
        assertEquals(ApiCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> component.assertStudentReadable(STUDENT, COURSE)).getCode());

        course.setStatus("ACTIVE");
        assertEquals(ApiCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> component.assertStudentReadable(STUDENT, COURSE)).getCode(), "进行中但已停用不可读");

        when(enrollmentService.hasApprovedEnrollment(STUDENT, COURSE)).thenReturn(true);
        component.assertStudentReadable(STUDENT, COURSE);

        when(enrollmentService.hasApprovedEnrollment(STUDENT, COURSE)).thenReturn(false);
        course.setIsActive(true);
        component.assertStudentReadable(STUDENT, COURSE);
    }

    @Test
    @DisplayName("空输入-没有任务点时不查库，统计与完成态返回空")
    void emptyInputs() {
        Resolved resolved = view.resolve(List.of(), false);
        assertTrue(component.studentStates(STUDENT, COURSE, List.of(), resolved).isEmpty());
        assertTrue(component.studentStates(null, COURSE, List.of(new ChapterItem()), resolved).isEmpty());
        assertTrue(component.completedCountByItem(List.of()).isEmpty());
        assertTrue(component.completedCountByItem(List.of(new ChapterItem())).isEmpty(), "缺 id 的任务点不参与统计");

        component.studentStates(STUDENT, COURSE, List.of(new ChapterItem()), resolved);
        verify(progressMapper, never()).selectList(any());
        verify(attemptMapper, never()).selectList(any());
        verify(progressMapper, never()).selectMaps(any());
        verify(submissionService, never()).listMaps(any(Wrapper.class));
    }

    @Test
    @DisplayName("章节序列-缺 id 的章节不进序列；按排序号升序，缺排序号的排最后")
    void chapterSequence() {
        assertEquals(List.of(1L, 2L, 4L, 3L), component.chapterSequence(COURSE, false));
        assertEquals(List.of(1L, 4L, 3L), component.chapterSequence(COURSE, true));
    }

    @Test
    @DisplayName("视图协作者-可见性、引用解析与满分计算的边界")
    void viewComponentEdges() {
        List<ChapterItem> all = byChapter.values().stream().flatMap(List::stream).toList();
        Resolved resolved = view.resolve(all, true);
        assertFalse(view.visibleToStudents(null, resolved));
        assertNull(resolved.resource(null));
        assertNull(resolved.task(null));
        assertNull(resolved.question(null));
        assertNull(resolved.resource(999L));
        assertNull(resolved.task(999L));
        assertNull(resolved.question(102L), "不在题库的题目为 null");
        assertFalse(view.visibleToStudents(byChapter.get(4L).get(0), resolved), "未发布任务点不可见");
        assertFalse(view.visibleToStudents(byChapter.get(4L).get(1), resolved), "没有挂作业的任务点不可见");
        assertTrue(view.visibleToStudents(byChapter.get(4L).get(3), resolved), "作业以 isPublished 判定已发布");
        assertEquals(BigDecimal.ZERO, view.fullScoreOf(List.of(103L), Map.of(), resolved));
        assertEquals(new BigDecimal("5"), view.fullScoreOf(List.of(101L), Map.of(101L, new BigDecimal("5")), resolved));
        Map<String, Object> quizDetail = view.toMap(byChapter.get(1L).get(3), resolved, true);
        assertEquals(List.of(101L, 102L), quizDetail.get("questionIds"), "详情载荷带题目清单供教师编排回显");
        assertFalse(quizDetail.containsKey("content"));
        assertFalse(view.toMap(byChapter.get(1L).get(3), resolved, false).containsKey("questionIds"),
                "大纲载荷不带题目清单");

        Resolved empty = view.resolve(List.of(), true);
        assertNull(empty.resource(55L));
        assertTrue(view.questionIdsOf(null).isEmpty());
        assertTrue(view.questionScoresOf(null).isEmpty());
        assertNull(ChapterItemViewComponent.emptyResolved().resource(1L));

        when(taskService.listByIds(anyList())).thenReturn(null);
        assertNull(view.resolve(byChapter.get(1L), false).task(21L), "作业读数整体缺失时不抛异常");
        assertEquals(0, view.toMap(new ChapterItem(), resolved, false).get("orderIndex"), "缺排序号按 0");
    }
}
