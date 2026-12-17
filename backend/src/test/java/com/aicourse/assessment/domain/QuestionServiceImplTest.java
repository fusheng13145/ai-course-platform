package com.aicourse.assessment.domain;

import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.knowledge.infrastructure.KnowledgePointMapper;
import com.aicourse.assessment.infrastructure.QuestionMapper;
import com.aicourse.ai.domain.AIService;
import com.aicourse.assessment.model.QuestionBankStatisticsVO;
import com.aicourse.assessment.model.QuestionStatsVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * QuestionServiceImpl 单元测试（B 主战场 P0，缺口 1017）。
 * 自身 extends ServiceImpl<QuestionMapper, Question>：手动构造 + 注入 baseMapper(mock)；
 * QuestionServiceImpl 构造器注入 @Lazy AIService（可 mock），但 objectMapper = new ObjectMapper()
 * （真实、不可注入）—— 因此 AI 生成/解析路径必须提供真实合法 JSON 字符串桩，不能 mock ObjectMapper。
 * 实体 lambda wrapper 涉及 Question → 注册 TableInfo；save/updateById/getById/page/list/listObjs/listByIds
 * 分别锚定到 baseMapper 的 insert/updateById/selectById/selectPage/selectList/selectObjs/selectBatchIds。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class QuestionServiceImplTest {

    @Mock private AIService aiService;
    @Mock private QuestionMapper questionMapper;
    @Mock private KnowledgePointMapper knowledgePointMapper;
    @Mock private com.aicourse.assessment.domain.QuestionKnowledgePointService questionKnowledgePointService;

    @InjectMocks
    private QuestionServiceImpl service;

    private Question sample;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Question.class);

        service = new QuestionServiceImpl(aiService, knowledgePointMapper, questionKnowledgePointService);
        ReflectionTestUtils.setField(service, "baseMapper", questionMapper);

        sample = q(100L, "SINGLE", new BigDecimal("5"), "函数");

        when(questionMapper.selectById(anyLong())).thenReturn(sample);
        when(questionMapper.selectList(any(Wrapper.class))).thenReturn(new ArrayList<>());
        when(questionMapper.selectBatchIds(anyCollection())).thenReturn(new ArrayList<>());
        when(questionMapper.selectObjs(any(Wrapper.class))).thenReturn(new ArrayList<>());
        when(questionMapper.insert(any(Question.class))).thenReturn(1);
        when(questionMapper.updateById(any(Question.class))).thenReturn(1);
    }

    private Question q(Long id, String type, BigDecimal score, String kp) {
        Question x = new Question();
        x.setId(id);
        x.setType(type);
        x.setContent("题干" + id);
        x.setOptions("[]");
        x.setCorrectAnswers("A");
        x.setDifficulty("MEDIUM");
        x.setScore(score);
        x.setKnowledgePoints(kp);
        x.setExplanation("解析");
        x.setUsageCount(0);
        x.setCorrectRate(BigDecimal.ZERO);
        x.setCourseId(10L);
        x.setIsActive(true);
        return x;
    }

    // ===================== createQuestion =====================

    @Test
    @DisplayName("createQuestion 默认值填充并落库")
    void create_okDefaults() {
        Question in = new Question();
        in.setContent("新问题");
        in.setCourseId(10L);
        Question r = service.createQuestion(in);
        assertEquals(0, r.getUsageCount());
        assertEquals(BigDecimal.ZERO, r.getCorrectRate());
        assertTrue(r.getIsActive());
        verify(questionMapper).insert(any(Question.class));
    }

    @Test
    @DisplayName("createQuestion 保留传入默认值")
    void create_keepProvided() {
        Question in = new Question();
        in.setContent("x");
        in.setCourseId(10L);
        in.setUsageCount(3);
        in.setCorrectRate(new BigDecimal("0.5"));
        in.setIsActive(false);
        Question r = service.createQuestion(in);
        assertEquals(3, r.getUsageCount());
        assertEquals(new BigDecimal("0.5"), r.getCorrectRate());
        assertFalse(r.getIsActive());
    }

    @Test
    @DisplayName("createQuestion 缺 courseId 抛业务异常（P0-B 新题必须归属课程）")
    void create_requiresCourse() {
        Question in = new Question();
        in.setContent("无课程题");
        assertThrows(BusinessException.class, () -> service.createQuestion(in));
        verify(questionMapper, never()).insert(any(Question.class));
    }

    // ===================== generateByAI =====================

    @Test
    @DisplayName("generateByAI 解析 JSON 并落库")
    void ai_ok() {
        String json = "{\"content\":\"什么是函数?\",\"options\":[\"A\",\"B\"],\"correctAnswers\":\"A\",\"explanation\":\"说明\",\"score\":10}";
        when(aiService.generateQuestion(1L, "single", "easy", 1)).thenReturn(json);

        Question r = service.generateByAI(1L, "single", "easy", "函数");
        assertNotNull(r);
        assertEquals("什么是函数?", r.getContent());
        assertEquals("[\"A\",\"B\"]", r.getOptions());
        // 翻向说明（DR-88）：原断言 "A" 是**裸串**，而 correct_answers 是 JSON 列，MySQL 直接拒收；
        // 落库必须带引号成 JSON 字符串标量，判分侧 normalizeAnswer 会脱引号还原成 A。
        assertEquals("\"A\"", r.getCorrectAnswers());
        assertEquals("说明", r.getExplanation());
        assertEquals(new BigDecimal("10"), r.getScore());
        // 翻向说明（DR-88）：knowledge_points 同为 JSON 列，裸串 "函数" 写不进库，
        // 按列注释与读取侧口径落 JSON 数组。
        assertEquals("[\"函数\"]", r.getKnowledgePoints());
        assertEquals(BigDecimal.ZERO, r.getCorrectRate());
        verify(questionMapper).insert(any(Question.class));
    }

    @Test
    @DisplayName("generateByAI 缺省字段回退默认（correctAnswers 必须是 null 而非空串——JSON 列拒收空串）")
    void ai_defaults() {
        String json = "{\"content\":\"仅题干\"}";
        when(aiService.generateQuestion(2L, "single", "easy", 1)).thenReturn(json);

        Question r = service.generateByAI(2L, "single", "easy", "代数");
        assertEquals("仅题干", r.getContent());
        assertNull(r.getOptions());
        // 翻向说明（DR-88）：原断言是 ""，而 `questions.correct_answers` 是 `JSON NULL`
        // （V1__init_schema.sql:505），MySQL 对空串报 `Invalid JSON text: "The document is empty."`，
        // 于是"模型没回 correctAnswers"这一常见形态必然 400 + 事务回滚（真实 Key 下实测复现）。
        assertNull(r.getCorrectAnswers());
        assertEquals("", r.getExplanation());
        assertEquals(new BigDecimal("5"), r.getScore());
    }

    @Test
    @DisplayName("generateByAI 标量答案落成 JSON 字符串标量（裸串被 MySQL 拒收，包成数组会让单选判错）")
    void ai_scalarAnswer_becomesJsonArray() {
        String json = "{\"content\":\"题干\",\"correctAnswers\":\"A\"}";
        when(aiService.generateQuestion(6L, "single", "easy", 1)).thenReturn(json);

        Question r = service.generateByAI(6L, "single", "easy", "x");
        assertEquals("\"A\"", r.getCorrectAnswers());
    }

    @Test
    @DisplayName("generateByAI 知识点串必须落成 JSON 数组（knowledge_points 也是 JSON 列，DR-88 同族）")
    void ai_knowledgePoints_becomesJsonArray() {
        String json = "{\"content\":\"题干\",\"correctAnswers\":\"A\"}";
        when(aiService.generateQuestion(8L, "single", "easy", 1)).thenReturn(json);

        Question one = service.generateByAI(8L, "single", "easy", "进程与线程");
        assertEquals("[\"进程与线程\"]", one.getKnowledgePoints());

        Question many = service.generateByAI(8L, "single", "easy", "第一章，第二章;第三章");
        assertEquals("[\"第一章\",\"第二章\",\"第三章\"]", many.getKnowledgePoints());

        Question none = service.generateByAI(8L, "single", "easy", "  ");
        assertNull(none.getKnowledgePoints());
    }

    @Test
    @DisplayName("generateByAI 模型已给 JSON 数组时逐字保留，不得二次包装")
    void ai_jsonArrayAnswer_passthrough() {
        String json = "{\"content\":\"题干\",\"correctAnswers\":[\"A\",\"C\"]}";
        when(aiService.generateQuestion(7L, "single", "easy", 1)).thenReturn(json);

        Question r = service.generateByAI(7L, "single", "easy", "x");
        assertEquals("[\"A\",\"C\"]", r.getCorrectAnswers());
    }

    @Test
    @DisplayName("generateByAI 模型没给 content 时不得落库（DR-89：空题干 200 是假成功，比 400 更坏）")
    void ai_blankContent_refusesToSave() {
        // 真实 Key 下实测形态：模型把题干放在 stem 里，而下游只读 content
        String json = "{\"stem\":\"什么是进程?\",\"options\":[\"A\",\"B\"],\"correctAnswers\":\"A\"}";
        when(aiService.generateQuestion(9L, "single", "easy", 1)).thenReturn(json);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.generateByAI(9L, "single", "easy", "进程"));
        assertTrue(ex.getMessage().contains("content"), "异常应点名缺失的键：" + ex.getMessage());
        verify(questionMapper, never()).insert(any(Question.class));
    }

    @Test
    @DisplayName("generateByAI AI 返回非法 JSON 抛业务异常")
    void ai_parseError() {
        when(aiService.generateQuestion(3L, "single", "easy", 1)).thenReturn("not-json");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.generateByAI(3L, "single", "easy", "x"));
        assertTrue(ex.getMessage().contains("解析失败"));
    }

    @Test
    @DisplayName("generateByAI 必须吃掉 ```json 代码栅栏（DR-87：模型常把 JSON 包进栅栏，此前直接 400）")
    void ai_fencedJson() {
        String fenced = "```json\n"
                + "{\"content\":\"什么是进程?\",\"options\":[\"A\",\"B\"],"
                + "\"correctAnswers\":\"A\",\"explanation\":\"说明\",\"score\":10}\n"
                + "```";
        when(aiService.generateQuestion(4L, "single", "easy", 1)).thenReturn(fenced);

        Question r = service.generateByAI(4L, "single", "easy", "进程");
        assertEquals("什么是进程?", r.getContent());
        assertEquals("[\"A\",\"B\"]", r.getOptions());
        assertEquals(new BigDecimal("10"), r.getScore());
    }

    @Test
    @DisplayName("generateByAI 栅栏内的嵌套对象不得被截断（非贪婪正则遇首个 } 就停是致命形态）")
    void ai_fencedJsonWithNestedObject() {
        String fenced = "```json\n"
                + "{\"content\":\"下列哪项正确?\",\"options\":{\"a\":{\"k\":1}},\"score\":5}\n"
                + "```";
        when(aiService.generateQuestion(5L, "single", "easy", 1)).thenReturn(fenced);

        Question r = service.generateByAI(5L, "single", "easy", "选项");
        assertEquals("下列哪项正确?", r.getContent());
        assertEquals("{\"a\":{\"k\":1}}", r.getOptions());
    }

    // ===================== generateBatchByAI =====================

    @Test
    @DisplayName("generateBatchByAI 解析 JSON 数组批量落库")
    void batch_array() {
        String json = "[{\"content\":\"q1\",\"options\":[\"A\"],\"correctAnswers\":\"A\",\"score\":5},"
                + "{\"content\":\"q2\",\"options\":[\"B\"],\"correctAnswers\":\"B\",\"score\":5}]";
        when(aiService.generateQuestion(1L, "single", "easy", 2)).thenReturn(json);

        List<Question> r = service.generateBatchByAI(1L, "single", "easy", "函数", 2, 99L);
        assertEquals(2, r.size());
        assertEquals("q1", r.get(0).getContent());
        assertEquals(99L, r.get(0).getCreatedBy());
        verify(questionMapper, times(2)).insert(any(Question.class));
    }

    @Test
    @DisplayName("generateBatchByAI 解析 {questions:[...]} 嵌套结构")
    void batch_nested() {
        String json = "{\"questions\":[{\"content\":\"q1\",\"score\":5},{\"content\":\"q2\",\"score\":5}]}";
        when(aiService.generateQuestion(1L, "single", "easy", 2)).thenReturn(json);

        List<Question> r = service.generateBatchByAI(1L, "single", "easy", "函数", 2, 99L);
        assertEquals(2, r.size());
    }

    @Test
    @DisplayName("generateBatchByAI 解析单对象包装为列表")
    void batch_single() {
        String json = "{\"content\":\"单题\",\"score\":5}";
        when(aiService.generateQuestion(1L, "single", "easy", 1)).thenReturn(json);

        List<Question> r = service.generateBatchByAI(1L, "single", "easy", "函数", 1, 99L);
        assertEquals(1, r.size());
        assertEquals("单题", r.get(0).getContent());
    }

    @Test
    @DisplayName("generateBatchByAI 非法 JSON 抛业务异常")
    void batch_error() {
        when(aiService.generateQuestion(1L, "single", "easy", 2)).thenReturn("garbage");
        assertThrows(BusinessException.class,
                () -> service.generateBatchByAI(1L, "single", "easy", "x", 2, 99L));
    }

    @Test
    @DisplayName("generateBatchByAI options 为字符串直接采用")
    void batch_optionsString() {
        String json = "[{\"content\":\"q1\",\"options\":\"A\",\"correctAnswers\":\"A\",\"score\":5}]";
        when(aiService.generateQuestion(1L, "single", "easy", 1)).thenReturn(json);

        List<Question> r = service.generateBatchByAI(1L, "single", "easy", "函数", 1, 99L);
        assertEquals("A", r.get(0).getOptions());
    }

    // ===================== batchImport =====================

    @Test
    @DisplayName("batchImport 跳过空白题干并设置默认")
    void batchImport_ok() {
        Question valid = new Question();
        valid.setContent("导入题");
        valid.setCourseId(1L);
        Question blank = new Question();
        blank.setContent("   ");
        Question partial = new Question();
        partial.setContent("带默认");
        partial.setCourseId(1L);
        partial.setType(""); // 触发默认 single
        partial.setDifficulty(""); // 触发默认 medium

        int n = service.batchImport(List.of(blank, valid, partial), 88L);
        assertEquals(2, n); // blank 被跳过
        assertEquals("single", partial.getType());
        assertEquals("medium", partial.getDifficulty());
        assertEquals(new BigDecimal("5"), partial.getScore());
        assertEquals(88L, partial.getCreatedBy());
        verify(questionMapper, times(2)).insert(any(Question.class));
    }

    @Test
    @DisplayName("batchImport 空列表返回 0")
    void batchImport_empty() {
        assertEquals(0, service.batchImport(new ArrayList<>(), 1L));
        verify(questionMapper, never()).insert(any(Question.class));
    }

    @Test
    @DisplayName("batchImport 有题干但缺课程归属时拒绝整批")
    void batchImport_requiresCourse() {
        Question invalid = new Question();
        invalid.setContent("无课程导入题");
        assertThrows(BusinessException.class, () -> service.batchImport(List.of(invalid), 1L));
        verify(questionMapper, never()).insert(any(Question.class));
    }

    // ===================== reviewQuestion =====================

    @Test
    @DisplayName("reviewQuestion 通过置启用并更新")
    void review_pass() {
        service.reviewQuestion(100L, true);
        assertTrue(sample.getIsActive());
        verify(questionMapper).updateById(any(Question.class));
    }

    @Test
    @DisplayName("reviewQuestion 拒绝置禁用")
    void review_reject() {
        service.reviewQuestion(100L, false);
        assertFalse(sample.getIsActive());
        verify(questionMapper).updateById(any(Question.class));
    }

    @Test
    @DisplayName("reviewQuestion 题目不存在抛异常")
    void review_null() {
        when(questionMapper.selectById(anyLong())).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.reviewQuestion(1L, true));
    }

    // ===================== copyQuestion =====================

    @Test
    @DisplayName("copyQuestion 复制全部字段并重置统计")
    void copy_ok() {
        Question r = service.copyQuestion(100L);
        assertNotNull(r);
        assertNull(r.getId()); // 新 ID
        assertEquals(sample.getContent(), r.getContent());
        assertEquals(sample.getCourseId(), r.getCourseId());
        assertEquals(0, r.getUsageCount());
        assertEquals(BigDecimal.ZERO, r.getCorrectRate());
        assertTrue(r.getIsActive());
        verify(questionMapper).insert(any(Question.class));
    }

    @Test
    @DisplayName("copyQuestion 源题目不存在抛异常")
    void copy_null() {
        when(questionMapper.selectById(anyLong())).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.copyQuestion(1L));
    }

    @Test
    @DisplayName("copyQuestion 历史无课程题不得复制成新无归属题")
    void copy_requiresCourse() {
        Question legacy = new Question();
        legacy.setId(2L);
        legacy.setContent("历史题");
        legacy.setCourseId(null);
        when(questionMapper.selectById(eq(2L))).thenReturn(legacy);
        assertThrows(BusinessException.class, () -> service.copyQuestion(2L));
        verify(questionMapper, never()).insert(any(Question.class));
    }

    // ===================== searchQuestions =====================

    @Test
    @DisplayName("searchQuestions 正常分页返回")
    void search_ok() {
        Question a = q(1L, "SINGLE", new BigDecimal("5"), "函数");
        Question b = q(2L, "SINGLE", new BigDecimal("5"), "函数");
        when(questionMapper.selectPage(any(Page.class), any(Wrapper.class))).thenAnswer(inv -> {
            Page<Question> p = inv.getArgument(0);
            p.setRecords(List.of(a, b));
            p.setTotal(2);
            return p;
        });

        Page<Question> r = service.searchQuestions(10L, "SINGLE", null, "函数", 1, 10);
        assertEquals(2, r.getRecords().size());
        assertEquals(2, r.getTotal());
    }

    // ===================== getQuestionDetail =====================

    @Test
    @DisplayName("getQuestionDetail 解析选项 JSON")
    void detail_ok() {
        sample.setOptions("[{\"key\":\"A\",\"text\":\"选项A\"}]");
        Map<String, Object> r = service.getQuestionDetail(100L);
        assertEquals(100L, r.get("id"));
        assertTrue(r.get("options") instanceof List);
        assertTrue(r.containsKey("courseId")); // 详情仅含 id/type/content/.../courseId，无 knowledgePoints
    }

    @Test
    @DisplayName("getQuestionDetail 选项为空则不解析")
    void detail_noOptions() {
        sample.setOptions(null);
        Map<String, Object> r = service.getQuestionDetail(100L);
        assertFalse(r.containsKey("options"));
    }

    @Test
    @DisplayName("getQuestionDetail 选项非法 JSON 回退原字符串")
    void detail_badOptions() {
        sample.setOptions("破损的json");
        Map<String, Object> r = service.getQuestionDetail(100L);
        assertEquals("破损的json", r.get("options"));
    }

    @Test
    @DisplayName("getQuestionDetail 题目不存在抛异常")
    void detail_null() {
        when(questionMapper.selectById(anyLong())).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.getQuestionDetail(1L));
    }

    // ===================== randomSelect =====================

    @Test
    @DisplayName("randomSelect count<=0 返回空")
    void random_nocount() {
        assertTrue(service.randomSelect(10L, "SINGLE", "easy", 0).isEmpty());
    }

    @Test
    @DisplayName("randomSelect 候选为空返回空")
    void random_emptyCandidates() {
        when(questionMapper.selectObjs(any(Wrapper.class))).thenReturn(new ArrayList<>());
        assertTrue(service.randomSelect(10L, "SINGLE", "easy", 5).isEmpty());
    }

    @Test
    @DisplayName("randomSelect 正常按 id 回查")
    void random_ok() {
        when(questionMapper.selectObjs(any(Wrapper.class))).thenReturn(List.of(101L, 102L));
        Question q1 = q(101L, "SINGLE", new BigDecimal("5"), "函数");
        Question q2 = q(102L, "SINGLE", new BigDecimal("5"), "函数");
        when(questionMapper.selectBatchIds(anyCollection())).thenReturn(new ArrayList<>(List.of(q1, q2)));

        List<Question> r = service.randomSelect(10L, "SINGLE", "easy", 5);
        assertEquals(2, r.size());
        verify(questionMapper).selectBatchIds(anyCollection());
    }

    // ===================== getByKnowledgePoint =====================

    @Test
    @DisplayName("getByKnowledgePoint 按知识点名称 JSON 精确命中")
    void byKp_ok() {
        KnowledgePoint kp = new KnowledgePoint();
        kp.setId(7L);
        kp.setName("函数");
        when(knowledgePointMapper.selectById(7L)).thenReturn(kp);
        Question a = q(1L, "SINGLE", new BigDecimal("5"), "函数");
        when(questionMapper.selectList(any(Wrapper.class))).thenReturn(List.of(a));
        List<Question> r = service.getByKnowledgePoint(7L);
        assertEquals(1, r.size());
    }

    @Test
    @DisplayName("getByKnowledgePoint 有显式绑定时不再回退名称匹配")
    void byKp_explicitBindingSkipsNameFallback() {
        KnowledgePoint kp = new KnowledgePoint();
        kp.setId(7L);
        kp.setName("函数");
        when(knowledgePointMapper.selectById(7L)).thenReturn(kp);
        when(questionKnowledgePointService.questionIdsOf(7L)).thenReturn(List.of(11L));
        Question a = q(11L, "SINGLE", new BigDecimal("5"), "旧名称");
        when(questionMapper.selectList(any(Wrapper.class))).thenReturn(List.of(a));

        List<Question> r = service.getByKnowledgePoint(7L);

        assertEquals(1, r.size());
        ArgumentCaptor<Wrapper<Question>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(questionMapper).selectList(captor.capture());
        assertFalse(captor.getValue().getSqlSegment().contains("JSON_CONTAINS"),
                "显式绑定存在时不得再按名称 JSON 匹配");
    }

    @Test
    @DisplayName("getByKnowledgePoint 知识点不存在返回空")
    void byKp_missingKpReturnsEmpty() {
        when(knowledgePointMapper.selectById(7L)).thenReturn(null);
        assertTrue(service.getByKnowledgePoint(7L).isEmpty());
    }

    @Test
    @DisplayName("getByKnowledgePoint 无命中返回空")
    void byKp_none() {
        KnowledgePoint kp = new KnowledgePoint();
        kp.setId(7L);
        kp.setName("函数");
        when(knowledgePointMapper.selectById(7L)).thenReturn(kp);
        when(questionMapper.selectList(any(Wrapper.class))).thenReturn(new ArrayList<>());
        assertTrue(service.getByKnowledgePoint(7L).isEmpty());
    }

    // ===================== updateCorrectRate =====================

    @Test
    @DisplayName("updateCorrectRate 答对：原子 SQL 记 1 次正确")
    void rate_correct() {
        when(questionMapper.recordAnswer(100L, 1)).thenReturn(1);
        service.updateCorrectRate(100L, true);
        verify(questionMapper).recordAnswer(100L, 1);
    }

    @Test
    @DisplayName("updateCorrectRate 答错：原子 SQL 记 0 次正确")
    void rate_wrong() {
        when(questionMapper.recordAnswer(100L, 0)).thenReturn(1);
        service.updateCorrectRate(100L, false);
        verify(questionMapper).recordAnswer(100L, 0);
    }

    @Test
    @DisplayName("updateCorrectRate 题目不存在抛异常")
    void rate_null() {
        when(questionMapper.recordAnswer(1L, 1)).thenReturn(0);
        assertThrows(BusinessException.class, () -> service.updateCorrectRate(1L, true));
    }

    @Test
    @DisplayName("recordAnswerStats 题目不存在时静默跳过")
    void recordStats_missingQuestion_noThrow() {
        when(questionMapper.recordAnswer(9L, 1)).thenReturn(0);
        assertDoesNotThrow(() -> service.recordAnswerStats(9L, true));
    }

    @Test
    @DisplayName("recordAnswerStats 写库异常不外抛（不影响判分）")
    void recordStats_dbError_swallowed() {
        when(questionMapper.recordAnswer(9L, 0)).thenThrow(new RuntimeException("db down"));
        assertDoesNotThrow(() -> service.recordAnswerStats(9L, false));
    }

    @Test
    @DisplayName("recordAnswerStats null 题号不落库")
    void recordStats_nullId_noop() {
        service.recordAnswerStats(null, true);
        verify(questionMapper, never()).recordAnswer(any(), anyInt());
    }

    // ===================== getQuestionStats =====================

    @Test
    @DisplayName("getQuestionStats 返回统计字段")
    void stats_ok() {
        QuestionStatsVO r = service.getQuestionStats(100L);
        assertEquals(100L, r.getQuestionId());
        assertEquals(sample.getUsageCount(), r.getUsageCount());
        assertEquals("MEDIUM", r.getDifficulty());
    }

    @Test
    @DisplayName("getQuestionStats 题目不存在抛异常")
    void stats_null() {
        when(questionMapper.selectById(anyLong())).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.getQuestionStats(1L));
    }

    @Test
    @DisplayName("getBankStatistics 返回总题数与今日新增")
    void bankStats_ok() {
        when(questionMapper.selectCount(any())).thenReturn(213L, 5L);
        QuestionBankStatisticsVO r = service.getBankStatistics();
        assertEquals(213L, r.getTotalCount());
        assertEquals(5L, r.getTodayCount());
    }

    // ===================== getErrorProneQuestions =====================

    @Test
    @DisplayName("getErrorProneQuestions 正常 limit")
    void errorProne_ok() {
        Question a = q(1L, "SINGLE", new BigDecimal("5"), "函数");
        when(questionMapper.selectList(any(Wrapper.class))).thenReturn(List.of(a));
        List<Question> r = service.getErrorProneQuestions(10L, 5);
        assertEquals(1, r.size());
    }

    @Test
    @DisplayName("getErrorProneQuestions 钳制负 limit 为 1")
    void errorProne_clampLow() {
        Question a = q(1L, "SINGLE", new BigDecimal("5"), "函数");
        when(questionMapper.selectList(any(Wrapper.class))).thenReturn(List.of(a));
        List<Question> r = service.getErrorProneQuestions(10L, 0);
        assertEquals(1, r.size());
    }

    @Test
    @DisplayName("getErrorProneQuestions 钳制超大 limit 为 100")
    void errorProne_clampHigh() {
        Question a = q(1L, "SINGLE", new BigDecimal("5"), "函数");
        when(questionMapper.selectList(any(Wrapper.class))).thenReturn(List.of(a));
        List<Question> r = service.getErrorProneQuestions(10L, 500);
        assertEquals(1, r.size());
    }

    // ===================== D-03 审核流与迁移 =====================

    @Test
    @DisplayName("submitReview：草稿题提交为 PENDING；已通过题禁止重复提交")
    void submitReview_okAndGuard() {
        sample.setReviewStatus("DRAFT");
        Question r = service.submitReview(100L, 7L);
        assertEquals("PENDING", r.getReviewStatus());

        sample.setReviewStatus("APPROVED");
        assertThrows(BusinessException.class, () -> service.submitReview(100L, 7L));
    }

    @Test
    @DisplayName("reviewQuestion 带意见：通过置 APPROVED/审核人/时间，意见超长拒绝")
    void reviewWithNote_okAndGuard() {
        sample.setReviewStatus("PENDING");
        Question r = service.reviewQuestion(100L, true, "内容准确", 9L);
        assertEquals("APPROVED", r.getReviewStatus());
        assertEquals("内容准确", r.getReviewNote());
        assertEquals(9L, r.getReviewedBy());
        assertNotNull(r.getReviewedAt());
        assertTrue(r.getIsActive());

        assertThrows(BusinessException.class, () -> service.reviewQuestion(100L, false, "x".repeat(501), 9L));
    }

    @Test
    @DisplayName("migrateQuestion：跨课程复制为草稿并记录来源题；同课程/缺目标拒绝")
    void migrateQuestion_copyAndGuards() {
        Question source = q(100L, "SINGLE", new BigDecimal("5"), "TCP");
        source.setContent("TCP 三次握手");
        when(questionMapper.selectById(100L)).thenReturn(source);

        Question created = service.migrateQuestion(100L, 200L, 9L);
        assertEquals(200L, created.getCourseId());
        assertEquals("DRAFT", created.getReviewStatus());
        assertEquals(100L, created.getSourceQuestionId());
        assertEquals(9L, created.getCreatedBy());
        assertEquals("TCP 三次握手", created.getContent());
        verify(questionMapper).insert(created);

        assertThrows(BusinessException.class, () -> service.migrateQuestion(100L, 10L, 9L));
    }
}
