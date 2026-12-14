package com.aicourse.assessment.domain.question;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.Question;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.assessment.infrastructure.ExamPaperMapper;
import com.aicourse.assessment.infrastructure.ExamQuestionMapper;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.model.QuestionUsagesVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 题目引用反查（L1-07）。
 *
 * <p>引用**不建表**：从三类真实编排派生，永远与库里一致，不会出现第四份需要同步的清单。</p>
 * <ul>
 *   <li>试卷：{@code exam_questions.question_id}</li>
 *   <li>作业：{@code tasks.question_ids}（JSON 数组）</li>
 *   <li>章节测验：{@code chapter_items.question_ids}（JSON 数组，itemType = QUIZ）</li>
 * </ul>
 */
@Component
public class QuestionUsageComponent {

    private static final Logger log = LoggerFactory.getLogger(QuestionUsageComponent.class);

    private final QuestionService questionService;
    private final ExamQuestionMapper examQuestionMapper;
    private final ExamPaperMapper examPaperMapper;
    private final TaskMapper taskMapper;
    private final ChapterItemMapper chapterItemMapper;
    private final CourseService courseService;
    private final CourseAccessControl courseAccessControl;

    public QuestionUsageComponent(QuestionService questionService,
                                  ExamQuestionMapper examQuestionMapper,
                                  ExamPaperMapper examPaperMapper,
                                  TaskMapper taskMapper,
                                  ChapterItemMapper chapterItemMapper,
                                  CourseService courseService,
                                  CourseAccessControl courseAccessControl) {
        this.questionService = questionService;
        this.examQuestionMapper = examQuestionMapper;
        this.examPaperMapper = examPaperMapper;
        this.taskMapper = taskMapper;
        this.chapterItemMapper = chapterItemMapper;
        this.courseService = courseService;
        this.courseAccessControl = courseAccessControl;
    }

    /** 一题的全部引用；调用方负责已做读权限校验。 */
    public QuestionUsagesVO collect(Long questionId) {
        Question question = questionService.getById(questionId);
        Long courseId = question == null ? null : question.getCourseId();
        List<QuestionUsagesVO.Item> items = new ArrayList<>();

        List<Task> tasks = taskMapper.selectList(new LambdaQueryWrapper<Task>()
                .eq(courseId != null, Task::getCourseId, courseId)
                .isNotNull(Task::getQuestionIds));
        for (Task task : tasks) {
            if (containsId(task.getQuestionIds(), questionId)) {
                items.add(new QuestionUsagesVO.Item(QuestionUsagesVO.SOURCE_TASK, task.getId(),
                        task.getTitle(), task.getCourseId(), null, statusText(task.getStatus())));
            }
        }

        List<ChapterItem> quizzes = chapterItemMapper.selectList(new LambdaQueryWrapper<ChapterItem>()
                .eq(ChapterItem::getItemType, ChapterItem.TYPE_QUIZ)
                .eq(courseId != null, ChapterItem::getCourseId, courseId)
                .isNotNull(ChapterItem::getQuestionIds));
        for (ChapterItem quiz : quizzes) {
            if (containsId(quiz.getQuestionIds(), questionId)) {
                items.add(new QuestionUsagesVO.Item(QuestionUsagesVO.SOURCE_CHAPTER_QUIZ, quiz.getId(),
                        quiz.getTitle(), quiz.getCourseId(), null, "章节测验"));
            }
        }

        List<ExamQuestion> examQuestions = examQuestionMapper.selectList(new LambdaQueryWrapper<ExamQuestion>()
                .eq(ExamQuestion::getQuestionId, questionId));
        Set<Long> paperIds = new LinkedHashSet<>();
        for (ExamQuestion row : examQuestions) {
            paperIds.add(row.getExamPaperId());
        }
        if (!paperIds.isEmpty()) {
            Map<Long, ExamPaper> papers = new HashMap<>();
            for (ExamPaper paper : examPaperMapper.selectBatchIds(paperIds)) {
                papers.put(paper.getId(), paper);
            }
            for (Long paperId : paperIds) {
                ExamPaper paper = papers.get(paperId);
                if (paper == null) {
                    continue;
                }
                items.add(new QuestionUsagesVO.Item(QuestionUsagesVO.SOURCE_EXAM_PAPER, paper.getId(),
                        paper.getTitle(), paper.getCourseId(), null, statusText(paper.getStatus())));
            }
        }

        fillCourseNames(items);
        long taskCount = items.stream().filter(i -> QuestionUsagesVO.SOURCE_TASK.equals(i.sourceType())).count();
        long quizCount = items.stream().filter(i -> QuestionUsagesVO.SOURCE_CHAPTER_QUIZ.equals(i.sourceType())).count();
        long paperCount = items.stream().filter(i -> QuestionUsagesVO.SOURCE_EXAM_PAPER.equals(i.sourceType())).count();
        return new QuestionUsagesVO(items.size(), taskCount, quizCount, paperCount, items);
    }

    /** 读接口：题目存在 + 课程读权限。 */
    public QuestionUsagesVO usages(Long questionId, Authentication auth) {
        Question question = questionService.getById(questionId);
        if (question == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "题目不存在");
        }
        courseAccessControl.assertCanManageCourse(question.getCourseId(), auth);
        return collect(questionId);
    }

    private void fillCourseNames(List<QuestionUsagesVO.Item> items) {
        Set<Long> courseIds = new HashSet<>();
        for (QuestionUsagesVO.Item item : items) {
            if (item.courseId() != null) {
                courseIds.add(item.courseId());
            }
        }
        if (courseIds.isEmpty()) {
            return;
        }
        Map<Long, String> names = new HashMap<>();
        for (Course course : courseService.listByIds(courseIds)) {
            names.put(course.getId(), course.getName());
        }
        items.replaceAll(item -> new QuestionUsagesVO.Item(item.sourceType(), item.sourceId(),
                item.sourceTitle(), item.courseId(), names.get(item.courseId()), item.detail()));
    }

    /** 解析 JSON 数组 / 逗号串，命中返回 true；解析失败按未引用处理（不阻断题库读取）。 */
    static boolean containsId(String raw, Long questionId) {
        if (raw == null || raw.isBlank() || questionId == null) {
            return false;
        }
        String body = raw.trim();
        if (body.startsWith("[")) {
            body = body.substring(1);
        }
        if (body.endsWith("]")) {
            body = body.substring(0, body.length() - 1);
        }
        for (String token : body.split(",")) {
            String value = token.trim().replace("\"", "");
            if (value.isEmpty()) {
                continue;
            }
            try {
                if (Long.parseLong(value) == questionId) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
                log.warn("题目 {} 的引用数组存在非数字项，已跳过：{}", questionId, value);
            }
        }
        return false;
    }

    private static String statusText(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        return switch (status) {
            case "DRAFT" -> "草稿";
            case "PUBLISHED" -> "已发布";
            case "CLOSED" -> "已结束";
            case "ACTIVE" -> "进行中";
            default -> status;
        };
    }
}
