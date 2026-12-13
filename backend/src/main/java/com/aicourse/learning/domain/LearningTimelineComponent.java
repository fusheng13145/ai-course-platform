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
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 学习轨迹归并组件（L1-10）。
 *
 * <p>唯一事实来源各自已经是「写一次」的账本：任务点进度、资源访问日志、
 * 视频观看会话、作业提交、章节测验作答、考试会话。本组件只在查询时按
 * 学生 + 课程 + 自然日归并，不另建事件表，避免同一行为被双写或补写失败丢事件。</p>
 */
@Component
public class LearningTimelineComponent {

    static final String RESOURCE_VIEW = "RESOURCE_VIEW";
    static final String RESOURCE_DOWNLOAD = "RESOURCE_DOWNLOAD";
    static final String VIDEO_WATCH = "VIDEO_WATCH";
    static final String TASK_SUBMIT = "TASK_SUBMIT";
    static final String QUIZ_SUBMIT = "QUIZ_SUBMIT";
    static final String EXAM_START = "EXAM_START";
    static final String EXAM_SUBMIT = "EXAM_SUBMIT";
    static final String ITEM_COMPLETE = "ITEM_COMPLETE";

    private final ChapterItemProgressMapper progressMapper;
    private final ChapterItemMapper chapterItemMapper;
    private final CourseChapterMapper chapterMapper;
    private final ResourceAccessLogMapper accessLogMapper;
    private final ResourceMapper resourceMapper;
    private final VideoWatchSessionMapper videoSessionMapper;
    private final SubmissionMapper submissionMapper;
    private final TaskMapper taskMapper;
    private final ChapterQuizAttemptMapper quizAttemptMapper;
    private final ExamSessionMapper examSessionMapper;
    private final ExamPaperMapper examPaperMapper;

    public LearningTimelineComponent(ChapterItemProgressMapper progressMapper,
                                     ChapterItemMapper chapterItemMapper,
                                     CourseChapterMapper chapterMapper,
                                     ResourceAccessLogMapper accessLogMapper,
                                     ResourceMapper resourceMapper,
                                     VideoWatchSessionMapper videoSessionMapper,
                                     SubmissionMapper submissionMapper,
                                     TaskMapper taskMapper,
                                     ChapterQuizAttemptMapper quizAttemptMapper,
                                     ExamSessionMapper examSessionMapper,
                                     ExamPaperMapper examPaperMapper) {
        this.progressMapper = progressMapper;
        this.chapterItemMapper = chapterItemMapper;
        this.chapterMapper = chapterMapper;
        this.accessLogMapper = accessLogMapper;
        this.resourceMapper = resourceMapper;
        this.videoSessionMapper = videoSessionMapper;
        this.submissionMapper = submissionMapper;
        this.taskMapper = taskMapper;
        this.quizAttemptMapper = quizAttemptMapper;
        this.examSessionMapper = examSessionMapper;
        this.examPaperMapper = examPaperMapper;
    }

    /** 当天轨迹；date 为空按服务器当天。 */
    public LearningTimelineVO timeline(Long userId, Long courseId, LocalDate date) {
        LocalDate day = date != null ? date : LocalDate.now();
        LocalDateTime start = day.atStartOfDay();
        LocalDateTime end = day.plusDays(1).atStartOfDay();
        List<LearningTimelineVO.Event> events = new ArrayList<>();

        collectItemEvents(userId, courseId, start, end, events);
        collectResourceEvents(userId, courseId, start, end, events);
        collectVideoEvents(userId, courseId, start, end, events);
        collectSubmissionEvents(userId, courseId, start, end, events);
        collectQuizEvents(userId, courseId, start, end, events);
        collectExamEvents(userId, courseId, start, end, events);

        events.sort(Comparator.comparing(LearningTimelineVO.Event::occurredAt,
                Comparator.nullsLast(Comparator.reverseOrder())));

        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String type : List.of(ITEM_COMPLETE, VIDEO_WATCH, RESOURCE_VIEW, RESOURCE_DOWNLOAD,
                TASK_SUBMIT, QUIZ_SUBMIT, EXAM_START, EXAM_SUBMIT)) {
            counts.put(type, 0);
        }
        for (LearningTimelineVO.Event event : events) {
            counts.merge(event.eventType(), 1, Integer::sum);
        }
        return new LearningTimelineVO(courseId, day, events.size(), counts, events);
    }

    private void collectItemEvents(Long userId, Long courseId, LocalDateTime start, LocalDateTime end,
                                   List<LearningTimelineVO.Event> events) {
        List<ChapterItemProgress> rows = progressMapper.selectList(new LambdaQueryWrapper<ChapterItemProgress>()
                .eq(ChapterItemProgress::getStudentId, userId)
                .eq(ChapterItemProgress::getCourseId, courseId)
                .eq(ChapterItemProgress::getCompleted, true)
                .ge(ChapterItemProgress::getCompletedAt, start)
                .lt(ChapterItemProgress::getCompletedAt, end));
        Map<Long, ChapterItem> items = chapterItems(rows.stream()
                .map(ChapterItemProgress::getItemId).filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<Long, CourseChapter> chapters = chapters(items.values().stream()
                .map(ChapterItem::getChapterId).filter(Objects::nonNull).collect(Collectors.toSet()));
        for (ChapterItemProgress row : rows) {
            ChapterItem item = items.get(row.getItemId());
            if (item == null) {
                continue;
            }
            CourseChapter chapter = chapters.get(item.getChapterId());
            events.add(new LearningTimelineVO.Event(ITEM_COMPLETE, item.getTitle(),
                    chapter != null ? "章节 · " + chapter.getTitle() : "任务点完成",
                    "CHAPTER_ITEM", item.getId(), itemPath(courseId, item), null, row.getCompletedAt()));
        }
    }

    private void collectResourceEvents(Long userId, Long courseId, LocalDateTime start,
                                       LocalDateTime end, List<LearningTimelineVO.Event> events) {
        List<ResourceAccessLog> rows = accessLogMapper.selectList(new LambdaQueryWrapper<ResourceAccessLog>()
                .eq(ResourceAccessLog::getUserId, userId)
                .eq(ResourceAccessLog::getCourseId, courseId)
                .ge(ResourceAccessLog::getCreatedAt, start)
                .lt(ResourceAccessLog::getCreatedAt, end));
        Map<Long, Resource> resources = resources(rows.stream()
                .map(ResourceAccessLog::getResourceId).filter(Objects::nonNull).collect(Collectors.toSet()));
        for (ResourceAccessLog row : rows) {
            Resource resource = resources.get(row.getResourceId());
            boolean download = ResourceAccessLog.ACTION_DOWNLOAD.equalsIgnoreCase(row.getAction());
            events.add(new LearningTimelineVO.Event(
                    download ? RESOURCE_DOWNLOAD : RESOURCE_VIEW,
                    resource != null ? resource.getFileName() : "课程资料",
                    download ? "下载资料" : "浏览资料",
                    "RESOURCE", row.getResourceId(), null, null, row.getCreatedAt()));
        }
    }

    private void collectVideoEvents(Long userId, Long courseId, LocalDateTime start,
                                    LocalDateTime end, List<LearningTimelineVO.Event> events) {
        List<VideoWatchSession> rows = videoSessionMapper.selectList(new LambdaQueryWrapper<VideoWatchSession>()
                .eq(VideoWatchSession::getUserId, userId)
                .ge(VideoWatchSession::getEndedAt, start)
                .lt(VideoWatchSession::getEndedAt, end));
        Map<Long, Resource> resources = resources(rows.stream()
                .map(VideoWatchSession::getResourceId).filter(Objects::nonNull).collect(Collectors.toSet()));
        for (VideoWatchSession row : rows) {
            Resource resource = resources.get(row.getResourceId());
            if (resource == null || !Objects.equals(resource.getCourseId(), courseId)) {
                continue;
            }
            int seconds = row.getDuration() != null ? row.getDuration() : 0;
            events.add(new LearningTimelineVO.Event(VIDEO_WATCH,
                    resource.getFileName() != null ? resource.getFileName() : "课程视频",
                    "观看 " + durationText(seconds), "RESOURCE", row.getResourceId(), null,
                    seconds, row.getEndedAt()));
        }
    }

    private void collectSubmissionEvents(Long userId, Long courseId, LocalDateTime start,
                                         LocalDateTime end, List<LearningTimelineVO.Event> events) {
        List<Submission> rows = submissionMapper.selectList(new LambdaQueryWrapper<Submission>()
                .eq(Submission::getStudentId, userId)
                .ge(Submission::getSubmittedAt, start)
                .lt(Submission::getSubmittedAt, end));
        Map<Long, Task> tasks = tasks(rows.stream()
                .map(Submission::getTaskId).filter(Objects::nonNull).collect(Collectors.toSet()));
        for (Submission row : rows) {
            Task task = tasks.get(row.getTaskId());
            if (task == null || !Objects.equals(task.getCourseId(), courseId)) {
                continue;
            }
            String detail = row.getAttemptNumber() != null ? "第 " + row.getAttemptNumber() + " 次提交" : "提交作业";
            events.add(new LearningTimelineVO.Event(TASK_SUBMIT, task.getTitle(), detail,
                    "TASK", task.getId(), null, null, row.getSubmittedAt()));
        }
    }

    private void collectQuizEvents(Long userId, Long courseId, LocalDateTime start,
                                   LocalDateTime end, List<LearningTimelineVO.Event> events) {
        List<ChapterQuizAttempt> rows = quizAttemptMapper.selectList(new LambdaQueryWrapper<ChapterQuizAttempt>()
                .eq(ChapterQuizAttempt::getStudentId, userId)
                .eq(ChapterQuizAttempt::getCourseId, courseId)
                .ge(ChapterQuizAttempt::getSubmittedAt, start)
                .lt(ChapterQuizAttempt::getSubmittedAt, end));
        Map<Long, ChapterItem> items = chapterItems(rows.stream()
                .map(ChapterQuizAttempt::getItemId).filter(Objects::nonNull).collect(Collectors.toSet()));
        for (ChapterQuizAttempt row : rows) {
            ChapterItem item = items.get(row.getItemId());
            String title = item != null ? item.getTitle() : "章节测验";
            String detail = row.getTotalScore() != null && row.getFullScore() != null
                    ? "得分 " + row.getTotalScore().stripTrailingZeros().toPlainString() + " / "
                    + row.getFullScore().stripTrailingZeros().toPlainString()
                    : "提交测验";
            events.add(new LearningTimelineVO.Event(QUIZ_SUBMIT, title, detail, "CHAPTER_ITEM",
                    row.getItemId(), item != null ? itemPath(courseId, item) : null,
                    row.getTimeSpent(), row.getSubmittedAt()));
        }
    }

    private void collectExamEvents(Long userId, Long courseId, LocalDateTime start,
                                   LocalDateTime end, List<LearningTimelineVO.Event> events) {
        List<ExamSession> rows = examSessionMapper.selectList(new LambdaQueryWrapper<ExamSession>()
                .eq(ExamSession::getStudentId, userId)
                .and(w -> w.ge(ExamSession::getStartTime, start).lt(ExamSession::getStartTime, end)
                        .or()
                        .ge(ExamSession::getSubmitTime, start).lt(ExamSession::getSubmitTime, end)));
        Map<Long, ExamPaper> papers = papers(rows.stream()
                .map(ExamSession::getExamPaperId).filter(Objects::nonNull).collect(Collectors.toSet()));
        for (ExamSession row : rows) {
            ExamPaper paper = papers.get(row.getExamPaperId());
            if (paper == null || !Objects.equals(paper.getCourseId(), courseId)) {
                continue;
            }
            if (inRange(row.getStartTime(), start, end)) {
                events.add(new LearningTimelineVO.Event(EXAM_START, paper.getTitle(), "开始作答",
                        "EXAM_PAPER", paper.getId(), null, null, row.getStartTime()));
            }
            if (inRange(row.getSubmitTime(), start, end)) {
                String detail = row.getTotalScore() != null ? "交卷 · 得分 " + row.getTotalScore().stripTrailingZeros().toPlainString()
                        : "交卷";
                events.add(new LearningTimelineVO.Event(EXAM_SUBMIT, paper.getTitle(), detail,
                        "EXAM_PAPER", paper.getId(), null, row.getTimeSpent(), row.getSubmitTime()));
            }
        }
    }

    private Map<Long, ChapterItem> chapterItems(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return chapterItemMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(ChapterItem::getId, Function.identity(), (a, b) -> a));
    }

    private Map<Long, CourseChapter> chapters(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return chapterMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(CourseChapter::getId, Function.identity(), (a, b) -> a));
    }

    private Map<Long, Resource> resources(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return resourceMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Resource::getId, Function.identity(), (a, b) -> a));
    }

    private Map<Long, Task> tasks(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return taskMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(Task::getId, Function.identity(), (a, b) -> a));
    }

    private Map<Long, ExamPaper> papers(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return examPaperMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(ExamPaper::getId, Function.identity(), (a, b) -> a));
    }

    private boolean inRange(LocalDateTime time, LocalDateTime start, LocalDateTime end) {
        return time != null && !time.isBefore(start) && time.isBefore(end);
    }

    private String itemPath(Long courseId, ChapterItem item) {
        return "/learn/" + courseId + "/" + item.getChapterId() + "/" + item.getId();
    }

    static String durationText(int seconds) {
        if (seconds <= 0) {
            return "不足 1 秒";
        }
        Duration duration = Duration.ofSeconds(seconds);
        long minutes = duration.toMinutes();
        long rest = duration.minusMinutes(minutes).toSeconds();
        return minutes > 0 ? minutes + " 分 " + rest + " 秒" : rest + " 秒";
    }
}
