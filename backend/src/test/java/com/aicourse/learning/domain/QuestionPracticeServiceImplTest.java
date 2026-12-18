package com.aicourse.learning.domain;

import com.aicourse.course.model.Course;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.learning.model.QuestionPracticeResultVO;
import com.aicourse.learning.model.QuestionPracticeVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 学生题库练习服务单测（P0-A1）。
 * 重点：开关默认关闭、学生必须已选课、题目列表不泄露答案、提交后才返回答案。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class QuestionPracticeServiceImplTest {

    @Mock private QuestionService questionService;
    @Mock private CourseService courseService;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private KnowledgePointService knowledgePointService;
    @Mock private LearningRecordService learningRecordService;
    @Mock private Authentication auth;

    private QuestionPracticeServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new QuestionPracticeServiceImpl(questionService, courseService, courseAccessControl,
                knowledgePointService, learningRecordService);
        when(auth.getPrincipal()).thenReturn(2L);
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        Course course = new Course();
        course.setId(1L);
        course.setQuestionPracticeEnabled(false);
        when(courseService.getById(1L)).thenReturn(course);
    }

    private Question question() {
        Question q = new Question();
        q.setId(1L);
        q.setCourseId(1L);
        q.setType("SINGLE_CHOICE");
        q.setContent("题干");
        q.setOptions("[\"A\",\"B\"]");
        q.setCorrectAnswers("\"A\"");
        q.setExplanation("解析");
        q.setScore(new BigDecimal("5"));
        q.setDifficulty("EASY");
        q.setIsActive(true);
        return q;
    }

    @Test
    @DisplayName("教师未开放时学生刷题被 403 拒绝")
    void studentFlagOff_forbidden() {
        when(courseAccessControl.isStudent(auth)).thenReturn(true);
        assertThrows(BusinessException.class, () -> service.assertPracticeAllowed(1L, auth));
    }

    @Test
    @DisplayName("教师开放后学生可进入，题目列表不含答案与解析")
    void studentFlagOn_listHasNoAnswer() {
        Course course = new Course();
        course.setId(1L);
        course.setQuestionPracticeEnabled(true);
        when(courseService.getById(1L)).thenReturn(course);
        Page<Question> page = new Page<>(1, 10, 1);
        page.setRecords(List.of(question()));
        when(questionService.page(any(), any())).thenReturn(page);

        Page<QuestionPracticeVO> result = service.listPracticeQuestions(1L, null, null, 1, 10, auth);
        assertEquals(1, result.getTotal());
        assertEquals(1, result.getRecords().size());
        // 投影只有题目字段，没有 answer / explanation；选项仍可用于作答
        assertEquals(List.of("A", "B"), result.getRecords().get(0).getOptions());
    }

    @Test
    @DisplayName("提交正确答案后返回 correct=true 与解析")
    void checkAnswer_correct() {
        Course course = new Course();
        course.setId(1L);
        course.setQuestionPracticeEnabled(true);
        when(courseService.getById(1L)).thenReturn(course);
        when(questionService.getById(1L)).thenReturn(question());

        QuestionPracticeResultVO result = service.checkAnswer(1L, "A", auth);
        assertTrue(result.isCorrect());
        assertEquals("A", result.getCorrectAnswer());
        assertEquals("解析", result.getExplanation());
    }

    @Test
    @DisplayName("提交错误答案后返回 correct=false，仍返回正确答案")
    void checkAnswer_wrong() {
        Course course = new Course();
        course.setId(1L);
        course.setQuestionPracticeEnabled(true);
        when(courseService.getById(1L)).thenReturn(course);
        when(questionService.getById(1L)).thenReturn(question());

        QuestionPracticeResultVO result = service.checkAnswer(1L, "B", auth);
        assertFalse(result.isCorrect());
        assertEquals("A", result.getCorrectAnswer());
    }

    @Test
    @DisplayName("知识点筛选按归一化名称精确匹配，同名子串不误入")
    void listByKnowledgePoint_exactMatchOnly() {
        enablePractice();
        KnowledgePoint point = point(7100045L, 1L, "4.2.4 地址解析协议ARP");
        when(knowledgePointService.getById(7100045L)).thenReturn(point);

        Question exact = question();
        exact.setKnowledgePoints("[\"4.2.4 地址解析协议ARP\"]");
        Question substring = question();
        substring.setId(2L);
        substring.setKnowledgePoints("[\"4.2.4 地址解析协议ARP扩展\"]");
        Question otherCourse = question();
        otherCourse.setId(3L);
        otherCourse.setCourseId(2L);
        otherCourse.setKnowledgePoints("[\"4.2.4 地址解析协议ARP\"]");
        when(questionService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(exact, substring, otherCourse));

        Page<QuestionPracticeVO> result = service.listPracticeQuestions(
                1L, 7100045L, null, null, 1, 10, auth);

        assertEquals(1, result.getTotal());
        assertEquals(1L, result.getRecords().get(0).getId());
    }

    @Test
    @DisplayName("指定跨课程知识点时拒绝练习，不退化为课程全量题")
    void listByKnowledgePoint_crossCourseRejected() {
        enablePractice();
        when(knowledgePointService.getById(7100045L)).thenReturn(point(7100045L, 2L, "ARP"));

        assertThrows(BusinessException.class, () -> service.listPracticeQuestions(
                1L, 7100045L, null, null, 1, 10, auth));
        verify(questionService, never()).list(any(LambdaQueryWrapper.class));
    }

    @Test
    @DisplayName("题目未关联指定知识点时拒绝提交，不写学习记录")
    void checkAnswer_rejectsQuestionOutsidePoint() {
        enablePractice();
        Question question = question();
        question.setKnowledgePoints("[\"IP地址\"]");
        when(questionService.getById(1L)).thenReturn(question);
        when(knowledgePointService.getById(7100045L))
                .thenReturn(point(7100045L, 1L, "ARP"));

        assertThrows(BusinessException.class,
                () -> service.checkAnswer(1L, "A", 7100045L, auth));
        verify(learningRecordService, never()).save(any());
    }

    @Test
    @DisplayName("提交知识点练习时写 PRACTICE_ANSWER 记录并返回最新掌握度")
    void checkAnswer_persistsPracticeEvidenceAndMastery() {
        enablePractice();
        Question question = question();
        question.setKnowledgePoints("[\"ARP\",\"IP地址\"]");
        when(questionService.getById(1L)).thenReturn(question);
        when(knowledgePointService.getById(7100045L))
                .thenReturn(point(7100045L, 1L, "ARP"));
        MasteryVO mastery = new MasteryVO();
        mastery.setAnswered(true);
        mastery.setScore(new BigDecimal("100"));
        when(knowledgePointService.calculateMasteryDetail(7100045L, 2L)).thenReturn(mastery);

        QuestionPracticeResultVO result = service.checkAnswer(1L, "A", 7100045L, auth);

        assertTrue(result.isCorrect());
        assertEquals(7100045L, result.getKnowledgePointId());
        assertSame(mastery, result.getMastery());
        ArgumentCaptor<LearningRecord> captor = ArgumentCaptor.forClass(LearningRecord.class);
        verify(learningRecordService).save(captor.capture());
        LearningRecord record = captor.getValue();
        assertEquals(2L, record.getUserId());
        assertEquals(1L, record.getCourseId());
        assertEquals("PRACTICE_ANSWER", record.getActionType());
        assertTrue(record.getMetadata().contains("\"questionId\":1"));
        assertTrue(record.getMetadata().contains("\"knowledgePointId\":7100045"));
        assertTrue(record.getMetadata().contains("\"correct\":true"));
    }

    @Test
    @DisplayName("答错也写练习证据，供掌握度按最新结果更新")
    void checkAnswer_wrongAlsoPersistsPracticeEvidence() {
        enablePractice();
        Question question = question();
        question.setKnowledgePoints("[\"ARP\"]");
        when(questionService.getById(1L)).thenReturn(question);
        when(knowledgePointService.getById(7100045L))
                .thenReturn(point(7100045L, 1L, "ARP"));
        when(knowledgePointService.calculateMasteryDetail(7100045L, 2L))
                .thenReturn(MasteryVO.unknown(1, "该知识点暂无作答记录"));

        QuestionPracticeResultVO result = service.checkAnswer(1L, "B", 7100045L, auth);

        assertFalse(result.isCorrect());
        ArgumentCaptor<LearningRecord> captor = ArgumentCaptor.forClass(LearningRecord.class);
        verify(learningRecordService).save(captor.capture());
        assertTrue(captor.getValue().getMetadata().contains("\"correct\":false"));
    }

    @Test
    @DisplayName("再测返回前后掌握度与提升结论：40 -> 70 记录 IMPROVED 与 +30")
    void checkAnswer_returnsBeforeAfterMasteryDelta() {
        enablePractice();
        Question question = question();
        question.setKnowledgePoints("[\"ARP\"]");
        when(questionService.getById(1L)).thenReturn(question);
        when(knowledgePointService.getById(7100045L))
                .thenReturn(point(7100045L, 1L, "ARP"));
        MasteryVO before = new MasteryVO();
        before.setAnswered(true);
        before.setScore(new BigDecimal("40"));
        MasteryVO after = new MasteryVO();
        after.setAnswered(true);
        after.setScore(new BigDecimal("70"));
        when(knowledgePointService.calculateMasteryDetail(7100045L, 2L))
                .thenReturn(before, after);

        QuestionPracticeResultVO result = service.checkAnswer(1L, "A", 7100045L, auth);

        assertSame(before, result.getPreviousMastery());
        assertSame(after, result.getMastery());
        assertEquals(new BigDecimal("30"), result.getMasteryDelta());
        assertEquals("IMPROVED", result.getRetestOutcome());
    }

    @Test
    @DisplayName("再测前无掌握度分数时标记 BASELINE，不伪造提升")
    void checkAnswer_withoutPreviousScoreMarksBaseline() {
        enablePractice();
        Question question = question();
        question.setKnowledgePoints("[\"ARP\"]");
        when(questionService.getById(1L)).thenReturn(question);
        when(knowledgePointService.getById(7100045L))
                .thenReturn(point(7100045L, 1L, "ARP"));
        MasteryVO after = new MasteryVO();
        after.setAnswered(true);
        after.setScore(new BigDecimal("60"));
        when(knowledgePointService.calculateMasteryDetail(7100045L, 2L))
                .thenReturn(MasteryVO.unknown(1, "暂无"), after);

        QuestionPracticeResultVO result = service.checkAnswer(1L, "A", 7100045L, auth);

        assertEquals("BASELINE", result.getRetestOutcome());
        assertNull(result.getMasteryDelta());
    }

    private void enablePractice() {
        Course course = new Course();
        course.setId(1L);
        course.setQuestionPracticeEnabled(true);
        when(courseService.getById(1L)).thenReturn(course);
    }

    private static KnowledgePoint point(Long id, Long courseId, String name) {
        KnowledgePoint point = new KnowledgePoint();
        point.setId(id);
        point.setCourseId(courseId);
        point.setName(name);
        return point;
    }
}
