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
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * L1-08 待办聚合单测：四类来源的过滤口径、计数同源与排序。
 * <p>Mapper/Service 全部 mock，验证的是聚合规则而不是 SQL。</p>
 */
@ExtendWith(MockitoExtension.class)
class StudentTodoComponentTest {

    private static final Long UID = 11L;
    private static final Long COURSE = 4178L;

    @Mock
    private CourseEnrollmentService enrollmentService;
    @Mock
    private CourseService courseService;
    @Mock
    private TaskService taskService;
    @Mock
    private SubmissionService submissionService;
    @Mock
    private ExamPaperService examPaperService;
    @Mock
    private ExamSessionService examSessionService;
    @Mock
    private SignInService signInService;
    @Mock
    private CourseChapterService chapterService;
    @Mock
    private ChapterItemMapper chapterItemMapper;
    @Mock
    private ChapterItemProgressMapper progressMapper;

    private StudentTodoComponent component;

    @BeforeEach
    void setUp() {
        component = new StudentTodoComponent(enrollmentService, courseService, taskService,
                submissionService, examPaperService, examSessionService, signInService,
                chapterService, chapterItemMapper, progressMapper);
    }

    private void enrollInCourse() {
        CourseEnrollment en = new CourseEnrollment();
        en.setStudentId(UID);
        en.setCourseId(COURSE);
        en.setIsActive(true);
        when(enrollmentService.list(any(Wrapper.class))).thenReturn(List.of(en));
        Course c = new Course();
        c.setId(COURSE);
        c.setName("计算机网络");
        when(courseService.listByIds(any())).thenReturn(List.of(c));
    }

    private static Task task(Long id, String title, LocalDateTime due) {
        Task t = new Task();
        t.setId(id);
        t.setTitle(title);
        t.setCourseId(COURSE);
        t.setDueDate(due);
        return t;
    }

    private static Submission submission(Long taskId) {
        return submission(taskId, SubmissionStatus.GRADED);
    }

    private static Submission submission(Long taskId, String status) {
        Submission s = new Submission();
        s.setTaskId(taskId);
        s.setStatus(status);
        return s;
    }

    private static ChapterItem item(Long id, String title, String type) {
        ChapterItem ci = new ChapterItem();
        ci.setId(id);
        ci.setChapterId(7003001L);
        ci.setCourseId(COURSE);
        ci.setTitle(title);
        ci.setItemType(type);
        return ci;
    }

    private static ChapterItemProgress done(Long itemId) {
        ChapterItemProgress p = new ChapterItemProgress();
        p.setItemId(itemId);
        p.setCompleted(true);
        return p;
    }

    @Test
    void noEnrollmentYieldsEmptyTodos() {
        when(enrollmentService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        StudentTodosVO vo = component.collect(UID);

        assertThat(vo.getTotal()).isZero();
        assertThat(vo.getItems()).isEmpty();
        assertThat(vo.getAssignmentCount()).isZero();
        assertThat(vo.getChapterItemCount()).isZero();
        assertThat(vo.getExamCount()).isZero();
        assertThat(vo.getSignInCount()).isZero();
    }

    @Test
    void assignmentsExcludeSubmittedButKeepOverdueAndReturned() {
        enrollInCourse();
        LocalDateTime now = LocalDateTime.now();
        when(taskService.list(any(Wrapper.class))).thenReturn(List.of(
                task(1L, "已交作业", now.plusDays(2)),
                task(2L, "逾期未交", now.minusDays(3)),
                task(3L, "在期内未交", now.plusDays(1)),
                task(4L, "退回重做", now.plusDays(3)),
                task(5L, "重新提交过", now.plusDays(4))));
        // 查询条件已排除 RETURNED，故 mock 只返回会被 SQL 命中的「已交」状态
        when(submissionService.list(any(Wrapper.class))).thenReturn(List.of(
                submission(1L), submission(5L, SubmissionStatus.RESUBMITTED)));
        when(examPaperService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(signInService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());

        StudentTodosVO vo = component.collect(UID);

        // RETURNED=退回重做 → 仍是待办；RESUBMITTED=已重新提交 → 不再计入
        assertThat(vo.getAssignmentCount()).isEqualTo(3);
        assertThat(vo.getOverdueCount()).isEqualTo(1);
        assertThat(vo.getItems()).extracting(StudentTodosVO.Item::getTitle)
                .containsExactlyInAnyOrder("在期内未交", "退回重做", "逾期未交");
        assertThat(vo.getItems()).extracting(StudentTodosVO.Item::isOverdue)
                .containsExactlyInAnyOrder(false, false, true);
    }

    @Test
    void chapterItemsExcludeCompletedAndAssignmentType() {
        enrollInCourse();
        when(taskService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(examPaperService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(signInService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(List.of(
                item(101L, "已完成视频", ChapterItem.TYPE_VIDEO),
                item(102L, "未完成页面", ChapterItem.TYPE_PAGE),
                item(103L, "作业型任务点", ChapterItem.TYPE_ASSIGNMENT)));
        when(progressMapper.selectList(any(Wrapper.class))).thenReturn(List.of(done(101L)));
        CourseChapter ch = new CourseChapter();
        ch.setId(7003001L);
        ch.setTitle("第1章 概述");
        when(chapterService.listByIds(any())).thenReturn(List.of(ch));

        StudentTodosVO vo = component.collect(UID);

        assertThat(vo.getChapterItemCount()).isEqualTo(1);
        StudentTodosVO.Item it = vo.getItems().get(0);
        assertThat(it.getTitle()).isEqualTo("未完成页面");
        assertThat(it.getChapterTitle()).isEqualTo("第1章 概述");
        assertThat(it.getCourseName()).isEqualTo("计算机网络");
        assertThat(it.getItemType()).isEqualTo(ChapterItem.TYPE_PAGE);
    }

    @Test
    void examsSkipEndedAndTaken() {
        enrollInCourse();
        LocalDateTime now = LocalDateTime.now();
        ExamPaper ended = new ExamPaper();
        ended.setId(201L);
        ended.setTitle("已结束");
        ended.setCourseId(COURSE);
        ended.setEndTime(now.minusHours(1));
        ExamPaper taken = new ExamPaper();
        taken.setId(202L);
        taken.setTitle("已考");
        taken.setCourseId(COURSE);
        taken.setEndTime(now.plusHours(2));
        ExamPaper upcoming = new ExamPaper();
        upcoming.setId(203L);
        upcoming.setTitle("待开始");
        upcoming.setCourseId(COURSE);
        upcoming.setStartTime(now.plusHours(1));
        upcoming.setEndTime(now.plusHours(3));
        ExamPaper ongoing = new ExamPaper();
        ongoing.setId(204L);
        ongoing.setTitle("进行中");
        ongoing.setCourseId(COURSE);
        ongoing.setStartTime(now.minusMinutes(10));
        ongoing.setEndTime(now.plusMinutes(50));
        when(examPaperService.list(any(Wrapper.class))).thenReturn(List.of(ended, taken, upcoming, ongoing));
        ExamSession session = new ExamSession();
        session.setExamPaperId(202L);
        when(examSessionService.list(any(Wrapper.class))).thenReturn(List.of(session));
        when(taskService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(signInService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());

        StudentTodosVO vo = component.collect(UID);

        assertThat(vo.getExamCount()).isEqualTo(2);
        assertThat(vo.getItems()).extracting(StudentTodosVO.Item::getTitle)
                .containsExactly("进行中", "待开始");
    }

    @Test
    void signInsSkipSignedAndSortFirst() {
        enrollInCourse();
        SignIn open = new SignIn();
        open.setId(301L);
        open.setTitle("第 5 次签到");
        open.setCourseId(COURSE);
        open.setClosedAt(LocalDateTime.now().plusMinutes(5));
        SignIn signed = new SignIn();
        signed.setId(302L);
        signed.setTitle("已签");
        signed.setCourseId(COURSE);
        when(signInService.list(any(Wrapper.class))).thenReturn(List.of(open, signed));
        SignInRecord rec = new SignInRecord();
        rec.setSignInId(302L);
        when(signInService.listMyRecords(UID)).thenReturn(List.of(rec));
        when(taskService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(examPaperService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());

        StudentTodosVO vo = component.collect(UID);

        assertThat(vo.getSignInCount()).isEqualTo(1);
        assertThat(vo.getItems().get(0).getTitle()).isEqualTo("第 5 次签到");
        assertThat(vo.getItems().get(0).getType()).isEqualTo(StudentTodosVO.TYPE_SIGN_IN);
    }

    @Test
    void countsAlwaysMatchItemList() {
        enrollInCourse();
        LocalDateTime now = LocalDateTime.now();
        when(taskService.list(any(Wrapper.class))).thenReturn(List.of(task(1L, "作业", now.plusDays(1))));
        when(submissionService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(chapterItemMapper.selectList(any(Wrapper.class))).thenReturn(List.of(item(101L, "页面", ChapterItem.TYPE_PAGE)));
        when(progressMapper.selectList(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(chapterService.listByIds(any())).thenReturn(Collections.emptyList());
        when(examPaperService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(signInService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        StudentTodosVO vo = component.collect(UID);

        assertThat(vo.getTotal()).isEqualTo(vo.getItems().size());
        assertThat(vo.getTotal())
                .isEqualTo(vo.getAssignmentCount() + vo.getChapterItemCount()
                        + vo.getExamCount() + vo.getSignInCount());
    }
}



