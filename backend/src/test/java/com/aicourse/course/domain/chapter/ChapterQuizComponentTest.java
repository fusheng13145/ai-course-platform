package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.command.ChapterQuizSubmitDTO;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.learning.model.ChapterQuizAttempt;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.learning.infrastructure.ChapterQuizAttemptMapper;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 章节测验（V46）：取题不带答案、判分口径与练习同源、错题收录、次数限制、作答只归本人。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChapterQuizComponentTest {

    private static final Long STUDENT = 1L;
    private static final Long COURSE = 10L;
    private static final Long ITEM = 5L;

    @Mock private ChapterItemManageComponent manage;
    @Mock private ChapterItemProgressComponent progressComponent;
    @Mock private ChapterQuizAttemptMapper attemptMapper;
    @Mock private QuestionService questionService;
    @Mock private WrongQuestionService wrongQuestionService;
    @Mock private ResourceService resourceService;
    @Mock private TaskService taskService;
    @Mock private com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc;

    private ChapterQuizComponent component;
    private ChapterItem quiz;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), ChapterQuizAttempt.class);
        component = new ChapterQuizComponent(
                manage, progressComponent,
                new ChapterItemViewComponent(resourceService, taskService, questionService),
                attemptMapper, questionService, wrongQuestionService,
                // 判分口径已收敛到共享组件（作业题目化复用同一套），此处注入真实实现
                new com.aicourse.assessment.domain.question.QuestionGradingComponent(),
                gradeAutoRecalc);

        quiz = new ChapterItem();
        quiz.setId(ITEM);
        quiz.setChapterId(1L);
        quiz.setCourseId(COURSE);
        quiz.setItemType(ChapterItem.TYPE_QUIZ);
        quiz.setTitle("第一章测验");
        quiz.setQuestionIds("[101,102,103,104]");
        quiz.setQuestionScores("{\"101\":10,\"102\":5,\"103\":3,\"104\":2}");
        quiz.setMaxAttempts(0);
        quiz.setIsTaskPoint(true);
        quiz.setIsPublished(true);
        when(progressComponent.requireStudentItem(STUDENT, COURSE, ITEM)).thenReturn(quiz);
    }

    private Question question(Long id, String type, String correctAnswers) {
        Question question = new Question();
        question.setId(id);
        question.setType(type);
        question.setContent("第" + id + "题");
        question.setOptions("[\"选项A\",\"选项B\",\"选项C\",\"选项D\"]");
        question.setCorrectAnswers(correctAnswers);
        question.setScore(BigDecimal.TEN);
        question.setIsActive(true);
        question.setExplanation("解析" + id);
        return question;
    }

    private void loadAllQuestions() {
        when(questionService.listByIds(anyList())).thenReturn(List.of(
                question(101L, "SINGLE_CHOICE", "\"B\""),
                question(102L, "MULTIPLE_CHOICE", "[\"C\",\"A\"]"),
                question(103L, "TRUE_FALSE", "true"),
                question(104L, "SINGLE_CHOICE", "\"D\"")));
    }

    private ChapterQuizAttempt attempt(int attemptNo, String totalScore) {
        ChapterQuizAttempt attempt = new ChapterQuizAttempt();
        attempt.setId(900L + attemptNo);
        attempt.setAttemptNo(attemptNo);
        attempt.setTotalScore(totalScore == null ? null : new BigDecimal(totalScore));
        attempt.setFullScore(new BigDecimal("20"));
        attempt.setCorrectCount(attemptNo);
        attempt.setQuestionCount(4);
        attempt.setSubmittedAt(LocalDateTime.now());
        return attempt;
    }

    private ChapterQuizSubmitDTO submit(Map<Long, String> answers) {
        ChapterQuizSubmitDTO dto = new ChapterQuizSubmitDTO();
        dto.setAnswers(answers);
        dto.setTimeSpent(95);
        return dto;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> result, String key) {
        return (List<Map<String, Object>>) result.get(key);
    }

    @Test
    @DisplayName("取题-只给题面与分值，不带正确答案与解析；作答概况随附")
    void getForStudentHidesAnswers() {
        loadAllQuestions();
        when(attemptMapper.selectList(any())).thenReturn(List.of(attempt(1, "15"), attempt(2, "18")));

        Map<String, Object> result = component.getForStudent(STUDENT, COURSE, ITEM);

        assertEquals(new BigDecimal("20"), result.get("fullScore"), "显式分值 10+5+3+2");
        List<Map<String, Object>> questions = rows(result, "questions");
        assertEquals(4, questions.size());
        assertEquals(List.of("选项A", "选项B", "选项C", "选项D"), questions.get(0).get("options"));
        assertEquals("SINGLE", questions.get(0).get("quizType"));
        assertEquals("MULTIPLE", questions.get(1).get("quizType"));
        assertEquals("TRUE_FALSE", questions.get(2).get("quizType"));
        for (Map<String, Object> question : questions) {
            assertFalse(question.containsKey("correctAnswer"), "取题不得带正确答案");
            assertFalse(question.containsKey("explanation"), "取题不得带解析");
        }
        assertEquals(2, result.get("attemptCount"));
        assertEquals(new BigDecimal("18"), result.get("bestScore"));
        assertEquals(true, result.get("canRetake"), "不限次数");
        assertEquals(4, ((Map<String, Object>) result.get("item")).get("questionCount"));
    }

    @Test
    @DisplayName("取题-已停用的题目保留占位且不计分，序号与分值口径不漂移")
    void inactiveQuestionKeepsPlaceholder() {
        when(questionService.listByIds(anyList())).thenReturn(List.of(
                question(101L, "SINGLE_CHOICE", "\"B\""),
                question(102L, "MULTIPLE_CHOICE", "[\"C\",\"A\"]"),
                question(103L, "TRUE_FALSE", "true")));

        Map<String, Object> result = component.getForStudent(STUDENT, COURSE, ITEM);

        List<Map<String, Object>> questions = rows(result, "questions");
        assertEquals(4, questions.size());
        assertEquals(false, questions.get(3).get("available"));
        assertEquals(BigDecimal.ZERO, questions.get(3).get("score"));
        assertEquals(new BigDecimal("18"), result.get("fullScore"));
    }

    @Test
    @DisplayName("提交-逐题判分（多选乱序大小写不敏感、判断题认中文），错题入错题本，任务点置完成")
    void submitGradesAndRecords() {
        loadAllQuestions();
        List<ChapterQuizAttempt> store = new ArrayList<>();
        doAnswer(invocation -> {
            store.add(invocation.getArgument(0));
            return 1;
        }).when(attemptMapper).insert(any(ChapterQuizAttempt.class));
        when(attemptMapper.selectList(any())).thenAnswer(invocation -> new ArrayList<>(store));

        Map<Long, String> answers = new LinkedHashMap<>();
        answers.put(101L, "B");
        answers.put(102L, "c,a");
        answers.put(103L, "对");
        Map<String, Object> result = component.submit(STUDENT, COURSE, ITEM, submit(answers));

        ArgumentCaptor<ChapterQuizAttempt> captor = ArgumentCaptor.forClass(ChapterQuizAttempt.class);
        verify(attemptMapper).insert(captor.capture());
        ChapterQuizAttempt saved = captor.getValue();
        assertEquals(1, saved.getAttemptNo());
        assertEquals(new BigDecimal("18"), saved.getTotalScore(), "10 + 5 + 3，第 104 题未答不得分");
        assertEquals(new BigDecimal("20"), saved.getFullScore());
        assertEquals(3, saved.getCorrectCount());
        assertEquals(4, saved.getQuestionCount());
        assertEquals(95, saved.getTimeSpent());
        assertTrue(saved.getAnswers().contains("\"101\":\"B\""), "作答应按题目落库以便回看");

        List<Map<String, Object>> detail = rows((Map<String, Object>) result.get("attempt"), "result");
        Map<Long, Map<String, Object>> byQuestion = new LinkedHashMap<>();
        detail.forEach(row -> byQuestion.put(((Number) row.get("questionId")).longValue(), row));
        assertEquals("B", byQuestion.get(101L).get("correctAnswer"), "提交后才给出正确答案（取题隐藏的同名字段在此可见）");
        assertEquals("解析101", byQuestion.get(101L).get("explanation"));
        assertEquals(true, byQuestion.get(101L).get("correct"));
        assertEquals(true, byQuestion.get(102L).get("correct"), "c,a 与 C,A 等价");
        assertEquals(true, byQuestion.get(103L).get("correct"), "「对」与 true 等价");
        assertEquals(false, byQuestion.get(104L).get("correct"));
        assertEquals("D", byQuestion.get(104L).get("correctAnswer"));

        verify(wrongQuestionService, times(1)).recordWrongAnswerInNewTx(STUDENT, 104L, COURSE, "", "QUIZ");
        // 题库统计：每次作答每题各记一次（含未作答的第 104 题，按答错计）
        verify(questionService).recordAnswerStats(101L, true);
        verify(questionService).recordAnswerStats(102L, true);
        verify(questionService).recordAnswerStats(103L, true);
        verify(questionService).recordAnswerStats(104L, false);
        verify(progressComponent).markQuizSubmitted(STUDENT, quiz);
        // 测验提交后自动重算成绩（QUIZ 维度），不再要求教师手动点重新汇总
        verify(gradeAutoRecalc).recalcAfterCommit(STUDENT, COURSE);
        assertEquals(1, result.get("attemptCount"));
        assertEquals(true, result.get("canRetake"));
    }

    @Test
    @DisplayName("提交-达到最多次数后拒绝，不再落库也不再标记完成")
    void submitRejectsWhenAttemptLimitReached() {
        quiz.setMaxAttempts(2);
        when(attemptMapper.selectList(any())).thenReturn(List.of(attempt(1, "15"), attempt(2, "18")));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.submit(STUDENT, COURSE, ITEM, submit(Map.of(101L, "B"))));

        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        verify(attemptMapper, never()).insert(any(ChapterQuizAttempt.class));
        verify(progressComponent, never()).markQuizSubmitted(any(), any());
    }

    @Test
    @DisplayName("限时-超过限时加容差后提交被拒收，不落作答记录")
    void submitRejectsWhenTimeLimitExceeded() {
        loadAllQuestions();
        quiz.setTimeLimit(10); // 10 分钟 = 600 秒，容差 60 秒
        ChapterQuizSubmitDTO dto = new ChapterQuizSubmitDTO();
        dto.setAnswers(Map.of(101L, "B"));
        dto.setTimeSpent(700);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.submit(STUDENT, COURSE, ITEM, dto));

        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertTrue(ex.getMessage().contains("超时"));
        verify(attemptMapper, never()).insert(any(ChapterQuizAttempt.class));
    }

    @Test
    @DisplayName("限时-容差内的自动交卷正常记录")
    void submitAcceptsWithinGrace() {
        loadAllQuestions();
        quiz.setTimeLimit(10);
        ChapterQuizSubmitDTO dto = new ChapterQuizSubmitDTO();
        dto.setAnswers(Map.of(101L, "B"));
        dto.setTimeSpent(630); // 超 30 秒，仍在 60 秒容差内

        Map<String, Object> result = component.submit(STUDENT, COURSE, ITEM, dto);

        assertNotNull(result.get("attempt"));
        verify(attemptMapper).insert(any(ChapterQuizAttempt.class));
    }

    @Test
    @DisplayName("限时-0 表示不限时，长时作答照收")
    void submitIgnoresTimeLimitWhenZero() {
        loadAllQuestions();
        quiz.setTimeLimit(0);
        ChapterQuizSubmitDTO dto = new ChapterQuizSubmitDTO();
        dto.setAnswers(Map.of(101L, "B"));
        dto.setTimeSpent(7200);

        Map<String, Object> result = component.submit(STUDENT, COURSE, ITEM, dto);

        assertNotNull(result.get("attempt"));
        verify(attemptMapper).insert(any(ChapterQuizAttempt.class));
    }

    @Test
    @DisplayName("提交-最后一次机会用完后不再允许重做")
    void lastAttemptClosesRetake() {
        loadAllQuestions();
        quiz.setMaxAttempts(1);
        List<ChapterQuizAttempt> store = new ArrayList<>();
        doAnswer(invocation -> {
            store.add(invocation.getArgument(0));
            return 1;
        }).when(attemptMapper).insert(any(ChapterQuizAttempt.class));
        when(attemptMapper.selectList(any())).thenAnswer(invocation -> new ArrayList<>(store));

        Map<String, Object> result = component.submit(STUDENT, COURSE, ITEM, submit(Map.of(101L, "B")));

        assertEquals(false, result.get("canRetake"));
        assertEquals(1, result.get("attemptCount"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("提交-错题收录失败不影响判分落库")
    void wrongAnswerRecordingFailureDoesNotBreakSubmit() {
        loadAllQuestions();
        when(wrongQuestionService.recordWrongAnswerInNewTx(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("down"));

        Map<String, Object> result = component.submit(STUDENT, COURSE, ITEM, submit(Map.of(101L, "B")));

        Map<String, Object> attempt = (Map<String, Object>) result.get("attempt");
        assertEquals(new BigDecimal("10"), attempt.get("totalScore"));
        verify(attemptMapper).insert(any(ChapterQuizAttempt.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("回看-只能看自己的作答，他人的按不存在处理")
    void getAttemptOnlyForOwner() {
        ChapterQuizAttempt mine = attempt(1, "15");
        mine.setStudentId(STUDENT);
        mine.setItemId(ITEM);
        mine.setAnswers("{\"101\":\"B\"}");
        mine.setResult("[{\"questionId\":101,\"correct\":true,\"score\":10}]");
        ChapterQuizAttempt others = attempt(1, "20");
        others.setStudentId(2L);
        others.setItemId(ITEM);
        when(attemptMapper.selectById(901L)).thenReturn(mine, others);

        Map<String, Object> detail = component.getAttempt(STUDENT, COURSE, ITEM, 901L);
        assertEquals(new BigDecimal("15"), detail.get("totalScore"));
        assertEquals("B", ((Map<Long, String>) detail.get("answers")).get(101L));        assertEquals(true, rows(detail, "result").get(0).get("correct"));

        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.getAttempt(STUDENT, COURSE, ITEM, 901L)).getCode());
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.getAttempt(STUDENT, COURSE, ITEM, 902L)).getCode());
    }

    @Test
    @DisplayName("前置-非章节测验的任务点 400；次数未设满分与最佳成绩为空")
    void guards() {
        ChapterItem page = new ChapterItem();
        page.setId(ITEM);
        page.setItemType(ChapterItem.TYPE_PAGE);
        when(progressComponent.requireStudentItem(STUDENT, COURSE, ITEM)).thenReturn(page);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.getForStudent(STUDENT, COURSE, ITEM));
        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());

        when(progressComponent.requireStudentItem(STUDENT, COURSE, ITEM)).thenReturn(quiz);
        quiz.setQuestionIds(null);
        Map<String, Object> empty = component.getForStudent(STUDENT, COURSE, ITEM);
        assertEquals(0, rows(empty, "questions").size());
        assertEquals(BigDecimal.ZERO, empty.get("fullScore"));
        assertNull(empty.get("bestScore"));
        verify(questionService, never()).listByIds(anyList());
    }

    // ------------------------------------------------------------------ 边界与兜底

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("提交-题目已不在题库 / 已停用时整题 0 分；缺分值按 0；未作答的错题同样入错题本")
    void submit_toleratesMissingQuestions() {
        Question unscored = question(105L, "SINGLE_CHOICE", "\"B\"");
        unscored.setScore(null);
        Question retired = question(106L, "SINGLE_CHOICE", "\"B\"");
        retired.setIsActive(false);
        when(questionService.listByIds(anyList())).thenReturn(List.of(unscored, retired));
        quiz.setQuestionIds("[104,105,106]");
        quiz.setQuestionScores(null);
        ChapterQuizSubmitDTO dto = new ChapterQuizSubmitDTO();
        dto.setTimeSpent(-5);

        Map<String, Object> result = component.submit(STUDENT, COURSE, ITEM, dto);

        Map<String, Object> attempt = (Map<String, Object>) result.get("attempt");
        assertEquals(BigDecimal.ZERO, attempt.get("totalScore"));
        assertEquals(BigDecimal.ZERO, attempt.get("fullScore"));
        assertEquals(3, attempt.get("questionCount"));
        assertEquals(0, attempt.get("timeSpent"), "负用时按 0");
        verify(wrongQuestionService, times(1)).recordWrongAnswerInNewTx(STUDENT, 105L, COURSE, "", "QUIZ");
        verify(wrongQuestionService, never()).recordWrongAnswerInNewTx(any(), eq(104L), any(), any(), any());
        verify(wrongQuestionService, never()).recordWrongAnswerInNewTx(any(), eq(106L), any(), any(), any());
        assertEquals(3, rows(attempt, "result").size(), "已不在题库的题目仍保留判分占位");
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("判分-判断题认中英文与符号写法；空白作答与空答案都不算对")
    void gradingVariants() {
        when(questionService.listByIds(anyList())).thenReturn(List.of(
                question(103L, "TRUE_FALSE", "true"),
                question(108L, "TRUE_FALSE", "false"),
                question(109L, "TRUE_FALSE", "\"1\""),
                question(107L, "SINGLE_CHOICE", "\"\""),
                question(102L, "MULTIPLE_CHOICE", "[\"C\",\"A\"]")));
        quiz.setQuestionIds("[103,108,109,107,102]");
        quiz.setQuestionScores("{\"103\":1,\"108\":1,\"109\":1,\"107\":1,\"102\":1}");
        Map<Long, String> answers = new LinkedHashMap<>();
        answers.put(103L, "T");
        answers.put(108L, "N");
        answers.put(109L, "是");
        answers.put(107L, "   ");
        answers.put(102L, "b");

        Map<String, Object> result = component.submit(STUDENT, COURSE, ITEM, submit(answers));

        Map<Long, Map<String, Object>> byQuestion = new LinkedHashMap<>();
        rows((Map<String, Object>) result.get("attempt"), "result")
                .forEach(row -> byQuestion.put(((Number) row.get("questionId")).longValue(), row));
        assertEquals(true, byQuestion.get(103L).get("correct"), "T = true");
        assertEquals(true, byQuestion.get(108L).get("correct"), "N = false");
        assertEquals(true, byQuestion.get(109L).get("correct"), "是 = 1 = true");
        assertEquals(false, byQuestion.get(107L).get("correct"), "空白作答不算对");
        assertEquals("", byQuestion.get(107L).get("correctAnswer"));
        assertEquals(false, byQuestion.get(102L).get("correct"));
        assertEquals(new BigDecimal("3"), ((Map<String, Object>) result.get("attempt")).get("totalScore"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("提交-作答序号撞唯一键时按库里最新次数重算；重算后已达上限或连续冲突则报错")
    void submit_retriesOnDuplicateAttemptNo() {
        loadAllQuestions();
        ChapterQuizAttempt first = attempt(1, "15");
        when(attemptMapper.selectList(any())).thenReturn(List.of(first));
        doThrow(new DuplicateKeyException("uk_attempt")).doAnswer(invocation -> 1)
                .when(attemptMapper).insert(any(ChapterQuizAttempt.class));

        Map<String, Object> result = component.submit(STUDENT, COURSE, ITEM, submit(Map.of(101L, "B")));

        ArgumentCaptor<ChapterQuizAttempt> captor = ArgumentCaptor.forClass(ChapterQuizAttempt.class);
        verify(attemptMapper, times(2)).insert(captor.capture());
        assertEquals(2, captor.getValue().getAttemptNo(), "撞键后按最新次数重算序号");
        assertEquals(1, result.get("attemptCount"));

        quiz.setMaxAttempts(2);
        when(attemptMapper.selectList(any())).thenReturn(List.of(first), List.of(first, attempt(2, "18")));
        doThrow(new DuplicateKeyException("uk_attempt")).when(attemptMapper).insert(any(ChapterQuizAttempt.class));
        BusinessException closed = assertThrows(BusinessException.class,
                () -> component.submit(STUDENT, COURSE, ITEM, submit(Map.of(101L, "B"))));
        assertEquals("已达本章测验的最多次数", closed.getMessage());

        quiz.setMaxAttempts(0);
        when(attemptMapper.selectList(any())).thenReturn(List.of(first));
        BusinessException clashed = assertThrows(BusinessException.class,
                () -> component.submit(STUDENT, COURSE, ITEM, submit(Map.of(101L, "B"))));
        assertEquals("提交冲突，请稍后重试", clashed.getMessage());
        verify(attemptMapper, times(6)).insert(any(ChapterQuizAttempt.class));
    }

    @Test
    @DisplayName("回看-缺作答 ID / 不属于本任务点 404；载荷缺失或损坏按空处理")
    void getAttempt_toleratesBrokenPayload() {
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.getAttempt(STUDENT, COURSE, ITEM, null)).getCode());

        ChapterQuizAttempt otherItem = attempt(1, "12");
        otherItem.setStudentId(STUDENT);
        otherItem.setItemId(6L);
        when(attemptMapper.selectById(901L)).thenReturn(otherItem);
        assertEquals(ApiCode.NOT_FOUND, assertThrows(BusinessException.class,
                () -> component.getAttempt(STUDENT, COURSE, ITEM, 901L)).getCode());

        ChapterQuizAttempt blank = attempt(2, null);
        blank.setStudentId(STUDENT);
        blank.setItemId(ITEM);
        blank.setSubmittedAt(null);
        blank.setAnswers("  ");
        blank.setResult("{not json");
        when(attemptMapper.selectById(902L)).thenReturn(blank);
        Map<String, Object> detail = component.getAttempt(STUDENT, COURSE, ITEM, 902L);
        assertEquals(true, ((Map<?, ?>) detail.get("answers")).isEmpty());
        assertEquals(true, rows(detail, "result").isEmpty());
        assertNull(detail.get("totalScore"));
        assertNull(detail.get("submittedAt"));
    }

    @Test
    @DisplayName("取题-题目缺分值且未显式配分时按 0 分；没有选项时给空列表")
    void getForStudent_missingScoreAndOptions() {
        Question bare = question(101L, "SINGLE_CHOICE", "\"B\"");
        bare.setScore(null);
        bare.setOptions(null);
        when(questionService.listByIds(anyList())).thenReturn(List.of(bare));
        quiz.setQuestionIds("[101]");
        quiz.setQuestionScores(null);

        Map<String, Object> result = component.getForStudent(STUDENT, COURSE, ITEM);

        assertEquals(BigDecimal.ZERO, result.get("fullScore"));
        List<Map<String, Object>> questions = rows(result, "questions");
        assertEquals(true, questions.get(0).get("options") instanceof List);
        assertEquals(0, ((List<?>) questions.get(0).get("options")).size());
        assertEquals(0, ((Map<String, Object>) result.get("item")).get("maxAttempts"), "未设次数即不限次");
    }
}
