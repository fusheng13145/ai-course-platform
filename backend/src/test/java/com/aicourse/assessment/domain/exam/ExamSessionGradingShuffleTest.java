package com.aicourse.assessment.domain.exam;

import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.domain.ExamQuestionService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.assessment.domain.exam.ExamSessionShuffleComponent;
import com.aicourse.assessment.model.AutoGradeResultVO;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 判分反解的覆盖率与正确性补充测试（W-07）。
 *
 * <p>核心判据：学生按展示位作答后，反解回原题字母再判分，得分必须与未乱序时一致；
 * 历史会话（无 optionOrders）与非字母答案（判断题）不受影响。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("乱序判分反解")
class ExamSessionGradingShuffleTest {

    @Mock private ExamQuestionService examQuestionService;
    @Mock private QuestionService questionService;
    @Mock private WrongQuestionService wrongQuestionService;
    @Mock private ExamPaperService examPaperService;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Mock private ExamSessionMapper examSessionMapper;

    private ExamSessionGradingService grading;
    private ExamPaper paper;

    @BeforeEach
    void setUp() {
        grading = new ExamSessionGradingService(examQuestionService, questionService,
                wrongQuestionService, examPaperService, objectMapper, examSessionMapper,
                new ExamSessionShuffleComponent(objectMapper));
        paper = new ExamPaper();
        paper.setId(1L);
        paper.setTotalScore(new BigDecimal("100"));
        when(examPaperService.getById(1L)).thenReturn(paper);
    }

    private ExamQuestion link(long qid, BigDecimal points) {
        ExamQuestion eq = new ExamQuestion();
        eq.setQuestionId(qid);
        eq.setExamPaperId(1L);
        eq.setPoints(points);
        eq.setOrderIndex(1);
        return eq;
    }

    private Question q(long id, String type, String correct) {
        Question question = new Question();
        question.setId(id);
        question.setType(type);
        question.setCorrectAnswers(correct);
        return question;
    }

    /** 映射 {101: [2,0,3,1]}：展示位 A→原题C, B→A, C→D, D→B。原题正确 B，学生须点展示位 D。 */
    private ExamSession sessionWith(String answers, String optionOrders) {
        ExamSession s = new ExamSession();
        s.setId(1L);
        s.setExamPaperId(1L);
        s.setStudentId(100L);
        s.setStatus("SUBMITTED");
        s.setAnswers(answers);
        s.setOptionOrders(optionOrders);
        s.setStartTime(java.time.LocalDateTime.now().minusMinutes(10));
        return s;
    }

    private void expectParse(Map<String, Object> answers) throws Exception {
        when(examSessionMapper.updateById(any(ExamSession.class))).thenReturn(1);
    }

    @Test
    @DisplayName("单选：展示位 D 反解为原题 B，判为正确得分")
    void singleChoiceRestoresAndScores() throws Exception {
        ExamSession s = sessionWith("{\"101\":\"D\"}", "{\"101\":[2,0,3,1]}");
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        expectParse(Map.of("101", "D"));
        when(examQuestionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(Collections.singletonList(link(101L, new BigDecimal("5"))));
        when(questionService.listByIds(any(java.util.Collection.class))).thenReturn(Collections.singletonList(q(101L, "SINGLE_CHOICE", "B")));

        AutoGradeResultVO result = grading.autoGrade(1L);

        assertThat(result.getCorrectCount()).isEqualTo(1);
        assertThat(result.getTotalScore()).isEqualByComparingTo(new BigDecimal("5"));
    }

    @Test
    @DisplayName("多选：逗号串每个展示位字母逐个反解后集合比较")
    void multipleChoiceRestoresSet() throws Exception {
        // 原题正确 {A,C}；映射 [2,0,3,1] → 原题A在展示位B，原题C在展示位A
        ExamSession s = sessionWith("{\"101\":\"A,B\"}", "{\"101\":[2,0,3,1]}");
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        expectParse(Map.of("101", "A,B"));
        when(examQuestionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(Collections.singletonList(link(101L, new BigDecimal("5"))));
        when(questionService.listByIds(any(java.util.Collection.class))).thenReturn(
                Collections.singletonList(q(101L, "MULTIPLE_CHOICE", "[\"A\",\"C\"]")));

        AutoGradeResultVO result = grading.autoGrade(1L);
        assertThat(result.getCorrectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("多选 List 形态：逐个字母反解后按集合比较")
    void multipleChoiceListForm() throws Exception {
        ExamSession s = sessionWith("{\"101\":[\"A\",\"B\"]}", "{\"101\":[2,0,3,1]}");
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        expectParse(Map.of("101", Arrays.asList("A", "B")));
        when(examQuestionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(Collections.singletonList(link(101L, new BigDecimal("5"))));
        when(questionService.listByIds(any(java.util.Collection.class))).thenReturn(
                Collections.singletonList(q(101L, "MULTIPLE_CHOICE", "[\"A\",\"C\"]")));

        AutoGradeResultVO result = grading.autoGrade(1L);
        assertThat(result.getCorrectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("判断题 true 不被当作字母反解（保持原值可比）")
    void judgeAnswerUntouched() throws Exception {
        ExamSession s = sessionWith("{\"101\":\"true\"}", "{\"101\":[2,0,3,1]}");
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        expectParse(Map.of("101", "true"));
        when(examQuestionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(Collections.singletonList(link(101L, new BigDecimal("5"))));
        when(questionService.listByIds(any(java.util.Collection.class))).thenReturn(
                Collections.singletonList(q(101L, "TRUE_FALSE", "true")));

        AutoGradeResultVO result = grading.autoGrade(1L);
        assertThat(result.getCorrectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("历史会话无 optionOrders：答案按原样判分，行为与旧版一致")
    void noOptionOrdersKeepsLegacyBehavior() throws Exception {
        ExamSession s = sessionWith("{\"101\":\"B\"}", null);
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        expectParse(Map.of("101", "B"));
        when(examQuestionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(Collections.singletonList(link(101L, new BigDecimal("5"))));
        when(questionService.listByIds(any(java.util.Collection.class))).thenReturn(Collections.singletonList(q(101L, "SINGLE_CHOICE", "B")));

        AutoGradeResultVO result = grading.autoGrade(1L);
        assertThat(result.getCorrectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("答案含非数字键时跳过反解，不影响正常题目判分")
    void nonNumericAnswerKeyIsIgnored() throws Exception {
        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("notes", "some text");
        answers.put("101", "D");
        ExamSession s = sessionWith("{\"notes\":\"some text\",\"101\":\"D\"}", "{\"101\":[2,0,3,1]}");
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        expectParse(answers);
        when(examQuestionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(Collections.singletonList(link(101L, new BigDecimal("5"))));
        when(questionService.listByIds(any(java.util.Collection.class))).thenReturn(
                Collections.singletonList(q(101L, "SINGLE_CHOICE", "B")));

        AutoGradeResultVO result = grading.autoGrade(1L);
        assertThat(result.getCorrectCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("映射缺失的题目：答案不被改写，仍按原值判分")
    void missingMappingKeepsAnswer() throws Exception {
        ExamSession s = sessionWith("{\"101\":\"B\"}", "{\"999\":[2,0,3,1]}");
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        expectParse(Map.of("101", "B"));
        when(examQuestionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(Collections.singletonList(link(101L, new BigDecimal("5"))));
        when(questionService.listByIds(any(java.util.Collection.class))).thenReturn(Collections.singletonList(q(101L, "SINGLE_CHOICE", "B")));

        AutoGradeResultVO result = grading.autoGrade(1L);
        assertThat(result.getCorrectCount()).isEqualTo(1);
    }
}
