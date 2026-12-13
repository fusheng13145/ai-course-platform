package com.aicourse.learning.domain;

import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.learning.model.ChapterQuizAttempt;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.storage.model.Resource;
import com.aicourse.storage.model.ResourceAccessLog;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.learning.model.VideoWatchSession;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.learning.infrastructure.ChapterQuizAttemptMapper;
import com.aicourse.course.infrastructure.CourseChapterMapper;
import com.aicourse.assessment.infrastructure.ExamPaperMapper;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.storage.infrastructure.ResourceAccessLogMapper;
import com.aicourse.storage.infrastructure.ResourceMapper;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.learning.infrastructure.VideoWatchSessionMapper;
import com.aicourse.learning.model.LearningTimelineVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LearningTimelineComponentTest {

    @Mock private ChapterItemProgressMapper progressMapper;
    @Mock private ChapterItemMapper chapterItemMapper;
    @Mock private CourseChapterMapper chapterMapper;
    @Mock private ResourceAccessLogMapper accessLogMapper;
    @Mock private ResourceMapper resourceMapper;
    @Mock private VideoWatchSessionMapper videoSessionMapper;
    @Mock private SubmissionMapper submissionMapper;
    @Mock private TaskMapper taskMapper;
    @Mock private ChapterQuizAttemptMapper quizAttemptMapper;
    @Mock private ExamSessionMapper examSessionMapper;
    @Mock private ExamPaperMapper examPaperMapper;

    private LearningTimelineComponent component;
    private final LocalDate day = LocalDate.of(2026, 12, 11);

    @BeforeEach
    void setUp() {
        component = new LearningTimelineComponent(progressMapper, chapterItemMapper, chapterMapper,
                accessLogMapper, resourceMapper, videoSessionMapper, submissionMapper, taskMapper,
                quizAttemptMapper, examSessionMapper, examPaperMapper);
    }

    @Test
    @DisplayName("七类事实源归并为一天轨迹：时间倒序、标题可读、计数同源")
    void mergesAllSourcesInDescendingTime() {
        ChapterItemProgress progress = new ChapterItemProgress();
        progress.setItemId(11L);
        progress.setCompletedAt(LocalDateTime.of(2026, 12, 11, 9, 0));
        when(progressMapper.selectList(any())).thenReturn(List.of(progress));

        ChapterItem doneItem = item(11L, 5L, "TCP 三次握手");
        when(chapterItemMapper.selectBatchIds(any())).thenReturn(List.of(doneItem));
        CourseChapter chapter = new CourseChapter();
        chapter.setId(5L);
        chapter.setTitle("传输层");
        when(chapterMapper.selectBatchIds(any())).thenReturn(List.of(chapter));

        when(accessLogMapper.selectList(any())).thenReturn(List.of(
                log(21L, "VIEW", LocalDateTime.of(2026, 12, 11, 9, 30)),
                log(21L, "DOWNLOAD", LocalDateTime.of(2026, 12, 11, 9, 40))));
        when(resourceMapper.selectBatchIds(any())).thenReturn(List.of(
                resource(21L, 4178L, "课件.pdf"), resource(22L, 4178L, "传输层.mp4")));

        VideoWatchSession video = new VideoWatchSession();
        video.setResourceId(22L);
        video.setDuration(330);
        video.setEndedAt(LocalDateTime.of(2026, 12, 11, 10, 0));
        when(videoSessionMapper.selectList(any())).thenReturn(List.of(video));

        Submission submission = new Submission();
        submission.setTaskId(31L);
        submission.setAttemptNumber(2);
        submission.setSubmittedAt(LocalDateTime.of(2026, 12, 11, 11, 0));
        when(submissionMapper.selectList(any())).thenReturn(List.of(submission));
        Task task = new Task();
        task.setId(31L);
        task.setCourseId(4178L);
        task.setTitle("第三章作业");
        when(taskMapper.selectBatchIds(any())).thenReturn(List.of(task));

        ChapterQuizAttempt quiz = new ChapterQuizAttempt();
        quiz.setItemId(12L);
        quiz.setTotalScore(new BigDecimal("8"));
        quiz.setFullScore(new BigDecimal("10"));
        quiz.setTimeSpent(120);
        quiz.setSubmittedAt(LocalDateTime.of(2026, 12, 11, 12, 0));
        when(quizAttemptMapper.selectList(any())).thenReturn(List.of(quiz));

        ExamSession exam = new ExamSession();
        exam.setExamPaperId(41L);
        exam.setStartTime(LocalDateTime.of(2026, 12, 11, 13, 0));
        exam.setSubmitTime(LocalDateTime.of(2026, 12, 11, 14, 0));
        exam.setTotalScore(new BigDecimal("88"));
        when(examSessionMapper.selectList(any())).thenReturn(List.of(exam));
        ExamPaper paper = new ExamPaper();
        paper.setId(41L);
        paper.setCourseId(4178L);
        paper.setTitle("期末模拟测验");
        when(examPaperMapper.selectBatchIds(any())).thenReturn(List.of(paper));

        LearningTimelineVO result = component.timeline(4L, 4178L, day);

        assertThat(result.total()).isEqualTo(8);
        assertThat(result.counts())
                .containsEntry(LearningTimelineComponent.ITEM_COMPLETE, 1)
                .containsEntry(LearningTimelineComponent.RESOURCE_VIEW, 1)
                .containsEntry(LearningTimelineComponent.RESOURCE_DOWNLOAD, 1)
                .containsEntry(LearningTimelineComponent.VIDEO_WATCH, 1)
                .containsEntry(LearningTimelineComponent.TASK_SUBMIT, 1)
                .containsEntry(LearningTimelineComponent.QUIZ_SUBMIT, 1)
                .containsEntry(LearningTimelineComponent.EXAM_START, 1)
                .containsEntry(LearningTimelineComponent.EXAM_SUBMIT, 1);
        assertThat(result.events()).extracting(LearningTimelineVO.Event::eventType)
                .containsExactly(LearningTimelineComponent.EXAM_SUBMIT, LearningTimelineComponent.EXAM_START,
                        LearningTimelineComponent.QUIZ_SUBMIT, LearningTimelineComponent.TASK_SUBMIT,
                        LearningTimelineComponent.VIDEO_WATCH, LearningTimelineComponent.RESOURCE_DOWNLOAD,
                        LearningTimelineComponent.RESOURCE_VIEW, LearningTimelineComponent.ITEM_COMPLETE);
        LearningTimelineVO.Event videoEvent = result.events().stream()
                .filter(e -> LearningTimelineComponent.VIDEO_WATCH.equals(e.eventType())).findFirst().orElseThrow();
        assertThat(videoEvent.detail()).isEqualTo("观看 5 分 30 秒");
        assertThat(result.events().get(0).title()).isEqualTo("期末模拟测验");
        assertThat(result.events().get(0).detail()).contains("88");
        LearningTimelineVO.Event completed = result.events().get(result.events().size() - 1);
        assertThat(completed.targetPath()).isEqualTo("/learn/4178/5/11");
        assertThat(completed.detail()).contains("传输层");
    }

    @Test
    @DisplayName("跨课程资源/作业/考试被剔除，不留越课事件")
    void filtersCrossCourseRows() {
        VideoWatchSession video = new VideoWatchSession();
        video.setResourceId(22L);
        video.setDuration(60);
        video.setEndedAt(LocalDateTime.of(2026, 12, 11, 10, 0));
        when(videoSessionMapper.selectList(any())).thenReturn(List.of(video));
        when(resourceMapper.selectBatchIds(any())).thenReturn(List.of(resource(22L, 999L, "别的课.mp4")));

        Submission submission = new Submission();
        submission.setTaskId(31L);
        submission.setSubmittedAt(LocalDateTime.of(2026, 12, 11, 11, 0));
        when(submissionMapper.selectList(any())).thenReturn(List.of(submission));
        Task task = new Task();
        task.setId(31L);
        task.setCourseId(999L);
        task.setTitle("别的课作业");
        when(taskMapper.selectBatchIds(any())).thenReturn(List.of(task));

        ExamSession exam = new ExamSession();
        exam.setExamPaperId(41L);
        exam.setStartTime(LocalDateTime.of(2026, 12, 11, 13, 0));
        when(examSessionMapper.selectList(any())).thenReturn(List.of(exam));
        ExamPaper paper = new ExamPaper();
        paper.setId(41L);
        paper.setCourseId(999L);
        paper.setTitle("别的课考试");
        when(examPaperMapper.selectBatchIds(any())).thenReturn(List.of(paper));

        LearningTimelineVO result = component.timeline(4L, 4178L, day);

        assertThat(result.total()).isZero();
        assertThat(result.events()).isEmpty();
    }

    @Test
    @DisplayName("空日：每个类型计数为 0，事件为空")
    void emptyDayKeepsStableCountKeys() {
        LearningTimelineVO result = component.timeline(4L, 4178L, day);

        assertThat(result.total()).isZero();
        assertThat(result.counts()).hasSize(8).allSatisfy((type, count) ->
                assertThat(count).isZero());
        assertThat(result.date()).isEqualTo(day);
        assertThat(result.courseId()).isEqualTo(4178L);
    }

    private ChapterItem item(Long id, Long chapterId, String title) {
        ChapterItem item = new ChapterItem();
        item.setId(id);
        item.setChapterId(chapterId);
        item.setTitle(title);
        return item;
    }

    private ResourceAccessLog log(Long resourceId, String action, LocalDateTime at) {
        ResourceAccessLog row = new ResourceAccessLog();
        row.setResourceId(resourceId);
        row.setAction(action);
        row.setCreatedAt(at);
        return row;
    }

    private Resource resource(Long id, Long courseId, String name) {
        Resource resource = new Resource();
        resource.setId(id);
        resource.setCourseId(courseId);
        resource.setFileName(name);
        return resource;
    }
}
