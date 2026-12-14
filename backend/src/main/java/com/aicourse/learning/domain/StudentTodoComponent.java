package com.aicourse.learning.domain;

import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.learning.model.SignIn;
import com.aicourse.learning.model.SignInRecord;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.domain.ExamSessionService;
import com.aicourse.learning.domain.SignInService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.learning.model.StudentTodosVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 学生待办聚合（L1-08）：四类来源实时派生，不落表、不缓存。
 *
 * <ul>
 *   <li>未交作业：已发布 ASSIGNMENT 且本人无有效提交；<b>已过截止仍计入</b>并以 {@code overdue} 标记
 *       ——原驾驶舱把逾期作业直接丢弃，与「待办条数=真实未完成」的验收口径冲突。</li>
 *   <li>未完成任务点：已发布、{@code isTaskPoint=true} 的章节项（PAGE / VIDEO / DOCUMENT / QUIZ），
 *       {@code chapter_item_progress.completed=true} 视为完成；ASSIGNMENT 型章节项不重复计入。</li>
 *   <li>待考：PUBLISHED/OPEN、未结束、本人无考试会话的试卷（未开始与进行中均计入）。</li>
 *   <li>待签到：ONGOING 且本人未签。</li>
 * </ul>
 *
 * <p>排序：签到 &gt; 考试 &gt; 作业 &gt; 任务点；同类按截止时间升序、无截止排后。
 * 计数与列表同源，避免 KPI 与列表不一致。</p>
 */
@Component
public class StudentTodoComponent {

    private static final Logger log = LoggerFactory.getLogger(StudentTodoComponent.class);

    private static final int ORDER_SIGN_IN = 0;
    private static final int ORDER_EXAM = 1;
    private static final int ORDER_ASSIGNMENT = 2;
    private static final int ORDER_CHAPTER_ITEM = 3;

    private final CourseEnrollmentService enrollmentService;
    private final CourseService courseService;
    private final TaskService taskService;
    private final SubmissionService submissionService;
    private final ExamPaperService examPaperService;
    private final ExamSessionService examSessionService;
    private final SignInService signInService;
    private final CourseChapterService chapterService;
    private final ChapterItemMapper chapterItemMapper;
    private final ChapterItemProgressMapper progressMapper;

    public StudentTodoComponent(CourseEnrollmentService enrollmentService,
                                CourseService courseService,
                                TaskService taskService,
                                SubmissionService submissionService,
                                ExamPaperService examPaperService,
                                ExamSessionService examSessionService,
                                SignInService signInService,
                                CourseChapterService chapterService,
                                ChapterItemMapper chapterItemMapper,
                                ChapterItemProgressMapper progressMapper) {
        this.enrollmentService = enrollmentService;
        this.courseService = courseService;
        this.taskService = taskService;
        this.submissionService = submissionService;
        this.examPaperService = examPaperService;
        this.examSessionService = examSessionService;
        this.signInService = signInService;
        this.chapterService = chapterService;
        this.chapterItemMapper = chapterItemMapper;
        this.progressMapper = progressMapper;
    }

    /** 实时聚合当前学生的全部待办 */
    @Transactional(readOnly = true)
    public StudentTodosVO collect(Long userId) {
        StudentTodosVO vo = new StudentTodosVO();
        List<StudentTodosVO.Item> items = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        Set<Long> courseIds = new HashSet<>();
        Map<Long, String> courseNames = Collections.emptyMap();
        try {
            List<CourseEnrollment> enrollments = enrollmentService.list(
                    new LambdaQueryWrapper<CourseEnrollment>()
                            .eq(CourseEnrollment::getStudentId, userId)
                            .eq(CourseEnrollment::getIsActive, true));
            courseIds = enrollments.stream().map(CourseEnrollment::getCourseId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            if (!courseIds.isEmpty()) {
                courseNames = courseService.listByIds(courseIds).stream()
                        .collect(Collectors.toMap(Course::getId, Course::getName, (a, b) -> a));
            }
        } catch (Exception e) {
            log.warn("待办聚合取课程失败: userId={}, err={}", userId, e.getMessage());
        }

        if (!courseIds.isEmpty()) {
            collectAssignments(userId, courseIds, courseNames, now, items);
            collectChapterItems(userId, courseIds, courseNames, items);
            collectExams(userId, courseIds, courseNames, now, items);
            collectSignIns(userId, courseIds, courseNames, items);
        }

        items.sort(Comparator
                .comparingInt((StudentTodosVO.Item it) -> order(it.getType()))
                .thenComparing(StudentTodosVO.Item::isOverdue)
                .thenComparing(StudentTodoComponent::deadlineKey,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(StudentTodosVO.Item::getTitle,
                        Comparator.nullsLast(Comparator.naturalOrder())));

        vo.setItems(items);
        vo.setTotal(items.size());
        vo.setAssignmentCount(count(items, StudentTodosVO.TYPE_ASSIGNMENT));
        vo.setChapterItemCount(count(items, StudentTodosVO.TYPE_CHAPTER_ITEM));
        vo.setExamCount(count(items, StudentTodosVO.TYPE_EXAM));
        vo.setSignInCount(count(items, StudentTodosVO.TYPE_SIGN_IN));
        vo.setOverdueCount((int) items.stream().filter(StudentTodosVO.Item::isOverdue).count());
        return vo;
    }

    private void collectAssignments(Long userId, Set<Long> courseIds, Map<Long, String> courseNames,
                                    LocalDateTime now, List<StudentTodosVO.Item> items) {
        try {
            List<Task> tasks = taskService.list(new LambdaQueryWrapper<Task>()
                    .in(Task::getCourseId, courseIds)
                    .eq(Task::getTaskType, "ASSIGNMENT")
                    .eq(Task::getIsPublished, true));
            if (tasks.isEmpty()) {
                return;
            }
            Set<Long> submitted = submissionService.list(new LambdaQueryWrapper<Submission>()
                            .eq(Submission::getStudentId, userId)
                            .in(Submission::getStatus, SubmissionStatus.SUBMITTED,
                                    SubmissionStatus.RESUBMITTED, SubmissionStatus.GRADED))
                    .stream().map(Submission::getTaskId).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            for (Task t : tasks) {
                if (submitted.contains(t.getId())) {
                    continue;
                }
                StudentTodosVO.Item it = new StudentTodosVO.Item();
                it.setType(StudentTodosVO.TYPE_ASSIGNMENT);
                it.setRefId(t.getId());
                it.setTitle(t.getTitle());
                it.setCourseId(t.getCourseId());
                it.setCourseName(courseNames.get(t.getCourseId()));
                it.setDueAt(t.getDueDate());
                it.setOverdue(t.getDueDate() != null && t.getDueDate().isBefore(now));
                items.add(it);
            }
        } catch (Exception e) {
            log.warn("待办聚合取作业失败: userId={}, err={}", userId, e.getMessage());
        }
    }

    private void collectChapterItems(Long userId, Set<Long> courseIds, Map<Long, String> courseNames,
                                     List<StudentTodosVO.Item> items) {
        try {
            List<ChapterItem> chapterItems = chapterItemMapper.selectList(
                    new LambdaQueryWrapper<ChapterItem>()
                            .in(ChapterItem::getCourseId, courseIds)
                            .eq(ChapterItem::getIsPublished, true)
                            .eq(ChapterItem::getIsTaskPoint, true)
                            .ne(ChapterItem::getItemType, ChapterItem.TYPE_ASSIGNMENT));
            if (chapterItems.isEmpty()) {
                return;
            }
            Set<Long> doneItemIds = progressMapper.selectList(new LambdaQueryWrapper<ChapterItemProgress>()
                            .eq(ChapterItemProgress::getStudentId, userId)
                            .in(ChapterItemProgress::getCourseId, courseIds)
                            .eq(ChapterItemProgress::getCompleted, true))
                    .stream().map(ChapterItemProgress::getItemId).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Set<Long> chapterIds = chapterItems.stream().map(ChapterItem::getChapterId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, String> chapterTitles = chapterIds.isEmpty() ? Collections.emptyMap()
                    : chapterService.listByIds(chapterIds).stream()
                    .collect(Collectors.toMap(CourseChapter::getId, CourseChapter::getTitle, (a, b) -> a));
            for (ChapterItem ci : chapterItems) {
                if (ChapterItem.TYPE_ASSIGNMENT.equals(ci.getItemType()) || doneItemIds.contains(ci.getId())) {
                    continue;
                }
                StudentTodosVO.Item it = new StudentTodosVO.Item();
                it.setType(StudentTodosVO.TYPE_CHAPTER_ITEM);
                it.setRefId(ci.getId());
                it.setTitle(ci.getTitle());
                it.setCourseId(ci.getCourseId());
                it.setCourseName(courseNames.get(ci.getCourseId()));
                it.setChapterId(ci.getChapterId());
                it.setChapterTitle(chapterTitles.get(ci.getChapterId()));
                it.setItemType(ci.getItemType());
                items.add(it);
            }
        } catch (Exception e) {
            log.warn("待办聚合取章节任务点失败: userId={}, err={}", userId, e.getMessage());
        }
    }

    private void collectExams(Long userId, Set<Long> courseIds, Map<Long, String> courseNames,
                              LocalDateTime now, List<StudentTodosVO.Item> items) {
        try {
            List<ExamPaper> papers = examPaperService.list(new LambdaQueryWrapper<ExamPaper>()
                    .in(ExamPaper::getCourseId, courseIds)
                    .in(ExamPaper::getStatus, "PUBLISHED", "OPEN"));
            if (papers.isEmpty()) {
                return;
            }
            Set<Long> taken = examSessionService.list(new LambdaQueryWrapper<ExamSession>()
                            .eq(ExamSession::getStudentId, userId))
                    .stream().map(ExamSession::getExamPaperId).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            for (ExamPaper p : papers) {
                if (p.getEndTime() != null && p.getEndTime().isBefore(now)) {
                    continue;
                }
                if (taken.contains(p.getId())) {
                    continue;
                }
                StudentTodosVO.Item it = new StudentTodosVO.Item();
                it.setType(StudentTodosVO.TYPE_EXAM);
                it.setRefId(p.getId());
                it.setTitle(p.getTitle());
                it.setCourseId(p.getCourseId());
                it.setCourseName(courseNames.get(p.getCourseId()));
                it.setStartAt(p.getStartTime());
                it.setEndAt(p.getEndTime());
                items.add(it);
            }
        } catch (Exception e) {
            log.warn("待办聚合取考试失败: userId={}, err={}", userId, e.getMessage());
        }
    }

    private void collectSignIns(Long userId, Set<Long> courseIds, Map<Long, String> courseNames,
                                List<StudentTodosVO.Item> items) {
        try {
            List<SignIn> signs = signInService.list(new LambdaQueryWrapper<SignIn>()
                    .in(SignIn::getCourseId, courseIds)
                    .eq(SignIn::getStatus, "ONGOING"));
            if (signs.isEmpty()) {
                return;
            }
            Set<Long> signed = signInService.listMyRecords(userId).stream()
                    .map(SignInRecord::getSignInId).filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            for (SignIn s : signs) {
                if (signed.contains(s.getId())) {
                    continue;
                }
                StudentTodosVO.Item it = new StudentTodosVO.Item();
                it.setType(StudentTodosVO.TYPE_SIGN_IN);
                it.setRefId(s.getId());
                it.setTitle(s.getTitle());
                it.setCourseId(s.getCourseId());
                it.setCourseName(courseNames.get(s.getCourseId()));
                it.setClosedAt(s.getClosedAt());
                items.add(it);
            }
        } catch (Exception e) {
            log.warn("待办聚合取签到失败: userId={}, err={}", userId, e.getMessage());
        }
    }

    private static int count(List<StudentTodosVO.Item> items, String type) {
        return (int) items.stream().filter(it -> type.equals(it.getType())).count();
    }

    private static int order(String type) {
        if (StudentTodosVO.TYPE_SIGN_IN.equals(type)) {
            return ORDER_SIGN_IN;
        }
        if (StudentTodosVO.TYPE_EXAM.equals(type)) {
            return ORDER_EXAM;
        }
        if (StudentTodosVO.TYPE_ASSIGNMENT.equals(type)) {
            return ORDER_ASSIGNMENT;
        }
        return ORDER_CHAPTER_ITEM;
    }

    /** 排序用的截止时刻：签到看 closedAt，考试看 endAt，作业看 dueAt，任务点无截止 */
    private static LocalDateTime deadlineKey(StudentTodosVO.Item it) {
        if (StudentTodosVO.TYPE_SIGN_IN.equals(it.getType())) {
            return it.getClosedAt();
        }
        if (StudentTodosVO.TYPE_EXAM.equals(it.getType())) {
            return it.getEndAt();
        }
        return it.getDueAt();
    }
}
