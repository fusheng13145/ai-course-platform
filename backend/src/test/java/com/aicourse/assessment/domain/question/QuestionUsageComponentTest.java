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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 题目引用反查（L1-07）：三类来源派生、命中判定与权限。
 */
@ExtendWith(MockitoExtension.class)
class QuestionUsageComponentTest {

    @Mock
    private QuestionService questionService;
    @Mock
    private ExamQuestionMapper examQuestionMapper;
    @Mock
    private ExamPaperMapper examPaperMapper;
    @Mock
    private TaskMapper taskMapper;
    @Mock
    private ChapterItemMapper chapterItemMapper;
    @Mock
    private CourseService courseService;
    @Mock
    private CourseAccessControl courseAccessControl;

    private QuestionUsageComponent component;

    @BeforeEach
    void setUp() {
        component = new QuestionUsageComponent(questionService, examQuestionMapper, examPaperMapper,
                taskMapper, chapterItemMapper, courseService, courseAccessControl);
    }

    @Test
    @DisplayName("collect - 作业/章节测验/试卷三类命中，计数与课程名补齐")
    void collect_threeSources() {
        Question question = new Question();
        question.setId(1L);
        question.setCourseId(4178L);
        when(questionService.getById(1L)).thenReturn(question);

        Task hit = new Task();
        hit.setId(21L);
        hit.setTitle("第一次作业");
        hit.setCourseId(4178L);
        hit.setStatus("PUBLISHED");
        hit.setQuestionIds("[1,99]");
        Task miss = new Task();
        miss.setId(22L);
        miss.setTitle("第二次作业");
        miss.setCourseId(4178L);
        miss.setQuestionIds("[98]");
        when(taskMapper.selectList(any())).thenReturn(List.of(hit, miss));

        ChapterItem quiz = new ChapterItem();
        quiz.setId(7204301L);
        quiz.setTitle("第1章测验");
        quiz.setCourseId(4178L);
        quiz.setItemType(ChapterItem.TYPE_QUIZ);
        quiz.setQuestionIds("[1]");
        when(chapterItemMapper.selectList(any())).thenReturn(List.of(quiz));

        ExamQuestion examQuestion = new ExamQuestion();
        examQuestion.setId(51L);
        examQuestion.setExamPaperId(31L);
        examQuestion.setQuestionId(1L);
        when(examQuestionMapper.selectList(any())).thenReturn(List.of(examQuestion));
        ExamPaper paper = new ExamPaper();
        paper.setId(31L);
        paper.setTitle("期中试卷");
        paper.setCourseId(4178L);
        paper.setStatus("PUBLISHED");
        when(examPaperMapper.selectBatchIds(anySet())).thenReturn(List.of(paper));

        Course course = new Course();
        course.setId(4178L);
        course.setName("计算机网络");
        when(courseService.listByIds(anySet())).thenReturn(List.of(course));

        QuestionUsagesVO usages = component.collect(1L);

        assertEquals(3, usages.total());
        assertEquals(1, usages.taskCount());
        assertEquals(1, usages.chapterQuizCount());
        assertEquals(1, usages.examPaperCount());
        assertEquals(QuestionUsagesVO.SOURCE_TASK, usages.items().get(0).sourceType());
        assertEquals(QuestionUsagesVO.SOURCE_CHAPTER_QUIZ, usages.items().get(1).sourceType());
        assertEquals(QuestionUsagesVO.SOURCE_EXAM_PAPER, usages.items().get(2).sourceType());
        assertEquals("计算机网络", usages.items().get(0).courseName());
        assertEquals("已发布", usages.items().get(0).detail());
        assertEquals("章节测验", usages.items().get(1).detail());
    }

    @Test
    @DisplayName("containsId - 精确命中，12 不会误判为 1")
    void containsId_exactMatch() {
        assertTrue(QuestionUsageComponent.containsId("[12, 3]", 3L));
        assertTrue(QuestionUsageComponent.containsId("[12, 3]", 12L));
        assertTrue(QuestionUsageComponent.containsId("7", 7L));
        assertFalse(QuestionUsageComponent.containsId("[12, 3]", 1L));
        assertFalse(QuestionUsageComponent.containsId("[]", 1L));
        assertFalse(QuestionUsageComponent.containsId("[abc,\"x\"]", 1L));
        assertFalse(QuestionUsageComponent.containsId(null, 1L));
        assertFalse(QuestionUsageComponent.containsId("   ", 1L));
    }

    @Test
    @DisplayName("usages - 题目不存在 404")
    void usages_missingQuestion_404() {
        when(questionService.getById(999L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.usages(999L, null));

        assertEquals(ApiCode.NOT_FOUND, ex.getCode());
        verify(courseAccessControl, never()).assertCanManageCourse(any(), any());
        verify(taskMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("usages - 无课程管理权时透传 403，不查引用")
    void usages_forbidden() {
        Question question = new Question();
        question.setId(1L);
        question.setCourseId(4178L);
        when(questionService.getById(1L)).thenReturn(question);
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "无权查看该课程"))
                .when(courseAccessControl).assertCanManageCourse(any(), any());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.usages(1L, (Authentication) null));

        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
        verify(taskMapper, never()).selectList(any());
    }
}
