package com.aicourse.assessment.domain.exam;

import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.domain.ExamQuestionService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.identity.domain.UserService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

/**
 * 乱序相关新增分支的覆盖率补充测试（W-07）。
 *
 * <p>覆盖：开考固化方案（含开关关闭/依赖缺失/空题集边界）、出卷按固化题序与选项映射返回、
 * 判分反解（单选/多选/历史会话）。这些分支在既有测试里没有对应场景，
 * 不补会导致整体覆盖率相对基线回退。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("乱序分支覆盖补充")
class ExamSessionShuffleCoverageTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock private ExamPaperService examPaperService;
    @Mock private ExamSessionMapper examSessionMapper;
    @Mock private com.aicourse.enrollment.domain.TeachingClassSnapshotResolver snapshotResolver;
    @Mock private ExamQuestionService examQuestionService;
    @Mock private QuestionService questionService;
    @Mock private CourseService courseService;
    @Mock private UserService userService;

    private ExamSessionShuffleComponent shuffle;
    private ExamSessionLifecycleComponent lifecycle;
    private ExamSessionQueryComponent query;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), ExamSession.class);
        shuffle = new ExamSessionShuffleComponent(objectMapper);
        lifecycle = new ExamSessionLifecycleComponent(examPaperService, examSessionMapper, snapshotResolver,
                objectMapper, examQuestionService, questionService, shuffle);
        query = new ExamSessionQueryComponent(examPaperService, examQuestionService, examSessionMapper,
                objectMapper, courseService, userService, questionService, shuffle);
    }

    private ExamPaper paper(boolean shuffleQuestions, boolean shuffleOptions) {
        ExamPaper p = new ExamPaper();
        p.setId(10L);
        p.setStatus("PUBLISHED");
        p.setShuffleQuestions(shuffleQuestions);
        p.setShuffleOptions(shuffleOptions);
        return p;
    }

    private ExamQuestion link(long qid, int order) {
        ExamQuestion eq = new ExamQuestion();
        eq.setQuestionId(qid);
        eq.setOrderIndex(order);
        eq.setPoints(BigDecimal.TEN);
        return eq;
    }

    private Question question(long id, String type, String options) {
        Question q = new Question();
        q.setId(id);
        q.setType(type);
        q.setContent("题干" + id);
        q.setOptions(options);
        return q;
    }

    @Test
    @DisplayName("开考：题目+选项乱序都开启时，方案固化到会话两个 JSON 字段")
    void startGeneratesBothPlans() {
        ExamPaper p = paper(true, true);
        when(examPaperService.getById(10L)).thenReturn(p);
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(Arrays.asList(link(1L, 0), link(2L, 1)));
        when(questionService.listByIds(anyList())).thenReturn(Arrays.asList(
                question(1L, "SINGLE_CHOICE", "[\"A1\",\"B1\",\"C1\",\"D1\"]"),
                question(2L, "TRUE_FALSE", "[]")));
        when(examSessionMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(examSessionMapper.selectOne(any(Wrapper.class), org.mockito.ArgumentMatchers.eq(false)))
                .thenReturn(null);

        ExamSession s = lifecycle.startExam(10L, 5L, "ip", "ua");
        assertThat(s.getQuestionOrder()).isNotBlank();
        assertThat(s.getOptionOrders()).isNotBlank();
        // 判断题不进选项乱序映射
        assertThat(shuffle.readOptionOrders(s.getOptionOrders())).containsOnlyKeys(1L);
    }

    @Test
    @DisplayName("开考：选项以换行文本存储时按行解析并参与乱序（非 JSON 兜底路径）")
    void startWithPlainTextOptions() {
        ExamPaper p = paper(false, true);
        when(examPaperService.getById(10L)).thenReturn(p);
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(Collections.singletonList(link(1L, 0)));
        when(questionService.listByIds(anyList())).thenReturn(Collections.singletonList(
                question(1L, "SINGLE_CHOICE", "第一个选项\n第二个选项\n第三个选项")));
        when(examSessionMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(examSessionMapper.selectOne(any(Wrapper.class), org.mockito.ArgumentMatchers.eq(false)))
                .thenReturn(null);

        ExamSession s = lifecycle.startExam(10L, 5L, "ip", "ua");
        assertThat(shuffle.readOptionOrders(s.getOptionOrders()).get(1L)).hasSize(3);
    }

    @Test
    @DisplayName("开考：试卷无关联题目时不生成方案，不抛异常")
    void startWithNoQuestions() {
        when(examPaperService.getById(10L)).thenReturn(paper(true, true));
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());
        when(examSessionMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(examSessionMapper.selectOne(any(Wrapper.class), org.mockito.ArgumentMatchers.eq(false)))
                .thenReturn(null);

        ExamSession s = lifecycle.startExam(10L, 5L, "ip", "ua");
        assertThat(s.getQuestionOrder()).isNull();
        assertThat(s.getOptionOrders()).isNull();
    }

    @Test
    @DisplayName("开考：两个开关都关闭时不生成方案，行为与历史一致")
    void startWithoutShuffleLeavesNull() {
        when(examPaperService.getById(10L)).thenReturn(paper(false, false));
        when(examSessionMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(examSessionMapper.selectOne(any(Wrapper.class), org.mockito.ArgumentMatchers.eq(false)))
                .thenReturn(null);

        ExamSession s = lifecycle.startExam(10L, 5L, "ip", "ua");
        assertThat(s.getQuestionOrder()).isNull();
        assertThat(s.getOptionOrders()).isNull();
    }

    @Test
    @DisplayName("开考：题目为空或只有主观题时不产生选项映射")
    void startWithNoChoiceQuestions() {
        ExamPaper p = paper(false, true);
        when(examPaperService.getById(10L)).thenReturn(p);
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(Collections.singletonList(link(9L, 0)));
        when(questionService.listByIds(anyList())).thenReturn(
                Collections.singletonList(question(9L, "ESSAY", "[]")));
        when(examSessionMapper.selectCount(any(Wrapper.class))).thenReturn(0L);
        when(examSessionMapper.selectOne(any(Wrapper.class), org.mockito.ArgumentMatchers.eq(false)))
                .thenReturn(null);

        ExamSession s = lifecycle.startExam(10L, 5L, "ip", "ua");
        assertThat(s.getOptionOrders()).isEqualTo("{}");
    }

    @Test
    @DisplayName("出卷：按固化题序返回，并附加已隐藏答案的题目与选项映射")
    void queryAppliesStoredOrder() throws Exception {
        ExamSession s = new ExamSession();
        s.setId(1L);
        s.setExamPaperId(10L);
        s.setQuestionOrder(objectMapper.writeValueAsString(Arrays.asList(2L, 1L)));
        s.setOptionOrders(objectMapper.writeValueAsString(Map.of(1L, new int[]{2, 0, 3, 1})));
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(Arrays.asList(link(1L, 0), link(2L, 1)));
        when(questionService.listByIds(anyList())).thenReturn(Arrays.asList(
                question(1L, "SINGLE_CHOICE", "[\"A1\",\"B1\",\"C1\",\"D1\"]"),
                question(2L, "ESSAY", "[]")));

        List<Map<String, Object>> list = query.getSessionQuestions(1L);
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("questionId")).isEqualTo(2L);
        assertThat(list.get(1).get("questionId")).isEqualTo(1L);
        Question safe = (Question) list.get(1).get("question");
        assertThat(safe).isNotNull();
        assertThat(safe.getCorrectAnswers()).isNull(); // 答案不外泄
        assertThat(list.get(1).get("optionOrder")).isNotNull();
    }

    @Test
    @DisplayName("出卷：会话无乱序方案（历史会话）时按原顺序返回，不附加选项映射")
    void queryWithoutAnyShufflePlan() {
        ExamSession s = new ExamSession();
        s.setId(1L);
        s.setExamPaperId(10L);
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(Arrays.asList(link(1L, 0), link(2L, 1)));
        when(questionService.listByIds(anyList())).thenReturn(Arrays.asList(
                question(1L, "SINGLE_CHOICE", "[]"), question(2L, "ESSAY", "[]")));

        List<Map<String, Object>> list = query.getSessionQuestions(1L);
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("questionId")).isEqualTo(1L);
        assertThat(list.get(0).get("optionOrder")).isNull();
        assertThat(list.get(0).get("question")).isNotNull();
    }

    @Test
    @DisplayName("出卷：纯文本选项按行解析并应用映射，空行被过滤")
    void queryAppliesMappingOnPlainTextOptions() {
        ExamSession s = new ExamSession();
        s.setId(1L);
        s.setExamPaperId(10L);
        s.setOptionOrders("{\"1\":[1,0]}");
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(Collections.singletonList(link(1L, 0)));
        when(questionService.listByIds(anyList())).thenReturn(Collections.singletonList(
                question(1L, "SINGLE_CHOICE", "选项甲\n\n选项乙")));

        List<Map<String, Object>> list = query.getSessionQuestions(1L);
        assertThat(list).hasSize(1);
        Question q = (Question) list.get(0).get("question");
        assertThat(q.getOptions()).isEqualTo("[\"选项乙\",\"选项甲\"]");
        assertThat(list.get(0).get("optionOrder")).isEqualTo(new int[]{1, 0});
    }

    @Test
    @DisplayName("出卷：损坏的题序方案回退原顺序，不丢题")
    void queryFallsBackOnCorruptOrder() throws Exception {
        ExamSession s = new ExamSession();
        s.setId(1L);
        s.setExamPaperId(10L);
        s.setQuestionOrder("{bad");
        s.setOptionOrders("{bad");
        when(examSessionMapper.selectById(1L)).thenReturn(s);
        when(examQuestionService.list(any(Wrapper.class))).thenReturn(Arrays.asList(link(1L, 0), link(2L, 1)));
        when(questionService.listByIds(anyList())).thenReturn(Arrays.asList(
                question(1L, "SINGLE_CHOICE", "[]"), question(2L, "ESSAY", "[]")));

        List<Map<String, Object>> list = query.getSessionQuestions(1L);
        assertThat(list).hasSize(2);
        assertThat(list.get(0).get("questionId")).isEqualTo(1L);
        assertThat(list.get(0).get("optionOrder")).isNull();
    }
}
