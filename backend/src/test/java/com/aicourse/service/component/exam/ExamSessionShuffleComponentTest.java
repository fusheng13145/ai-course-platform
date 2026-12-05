package com.aicourse.service.component.exam;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 防作弊乱序组件单测（W-07）。
 *
 * <p>判据集中在三件事：方案不丢题不丢选项、展示顺序可逆、反解只作用于字母。
 * 用固定种子 Random 保证排列确定性，避免随机断言偶发红。</p>
 */
@DisplayName("考试乱序组件")
class ExamSessionShuffleComponentTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ExamSessionShuffleComponent componentWithSeed(long seed) {
        return new ExamSessionShuffleComponent(objectMapper, new Random(seed));
    }

    @Test
    @DisplayName("题目乱序：题号全集不变，不丢不重")
    void questionOrderKeepsAllIds() throws Exception {
        List<Long> ids = Arrays.asList(11L, 22L, 33L, 44L, 55L);
        String json = componentWithSeed(7L).generateQuestionOrder(ids);

        List<Long> order = objectMapper.readValue(json,
                new com.fasterxml.jackson.core.type.TypeReference<List<Long>>() {});
        assertThat(order).hasSize(ids.size()).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    @DisplayName("题目乱序：相邻种子产生不同排列（证明确实洗牌，而非原样返回）")
    void questionOrderActuallyShuffles() {
        List<Long> ids = new ArrayList<>();
        for (long i = 0; i < 20; i++) ids.add(i);
        String a = componentWithSeed(1L).generateQuestionOrder(ids);
        String b = componentWithSeed(999L).generateQuestionOrder(ids);
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("选项乱序：每个题的映射都是原题下标的完整排列")
    void optionOrderIsFullPermutation() throws Exception {
        Map<Long, Integer> counts = new HashMap<>();
        counts.put(101L, 4);
        counts.put(102L, 2);
        counts.put(103L, 1); // 单选项不参与乱序
        String json = componentWithSeed(42L).generateOptionOrders(counts);

        Map<Long, int[]> parsed = objectMapper.readValue(json,
                new com.fasterxml.jackson.core.type.TypeReference<Map<Long, int[]>>() {});
        assertThat(parsed).containsKeys(101L, 102L).doesNotContainKey(103L);
        assertThat(parsed.get(101L)).hasSize(4).containsExactlyInAnyOrder(0, 1, 2, 3);
        assertThat(parsed.get(102L)).hasSize(2).containsExactlyInAnyOrder(0, 1);
    }

    @Test
    @DisplayName("应用选项顺序：展示位取原题下标对应选项，越界时整题回退原序")
    void applyOptionOrder() {
        ExamSessionShuffleComponent c = componentWithSeed(1L);
        List<String> options = Arrays.asList("A内容", "B内容", "C内容", "D内容");
        int[] mapping = {2, 0, 3, 1};

        assertThat(c.applyOptionOrder(options, mapping))
                .containsExactly("C内容", "A内容", "D内容", "B内容");
        // 越界 → 原样返回，绝不半重排
        assertThat(c.applyOptionOrder(options, new int[]{2, 0, 9, 1})).isEqualTo(options);
        assertThat(c.applyOptionOrder(options, new int[]{0, 1})).isEqualTo(options); // 长度不等
        assertThat(c.applyOptionOrder(options, null)).isEqualTo(options);
    }

    @Test
    @DisplayName("反解：展示位字母还原为原题字母，可逆闭环")
    void restoreLetterRoundTrip() {
        ExamSessionShuffleComponent c = componentWithSeed(1L);
        int[] mapping = {2, 0, 3, 1}; // 展示位0→原题C，1→A，2→D，3→B

        assertThat(c.restoreLetter("A", mapping)).isEqualTo("C");
        assertThat(c.restoreLetter("B", mapping)).isEqualTo("A");
        assertThat(c.restoreLetter("C", mapping)).isEqualTo("D");
        assertThat(c.restoreLetter("D", mapping)).isEqualTo("B");
        // 非字母（判断题 true/false）原样返回
        assertThat(c.restoreLetter("true", mapping)).isEqualTo("true");
        assertThat(c.restoreLetter(null, mapping)).isNull();
    }

    @Test
    @DisplayName("读取题目顺序：非法/缺题/不一致方案一律判废，回退原序")
    void readQuestionOrderRejectsCorruptData() throws Exception {
        ExamSessionShuffleComponent c = componentWithSeed(1L);
        List<Long> actual = Arrays.asList(1L, 2L, 3L);

        assertThat(c.readQuestionOrder(null, actual)).isNull();
        assertThat(c.readQuestionOrder("{bad json", actual)).isNull();
        assertThat(c.readQuestionOrder("[1,2]", actual)).isNull(); // 少一题
        assertThat(c.readQuestionOrder("[1,2,999]", actual)).isNull(); // 外来题号
        assertThat(c.readQuestionOrder("[1,null,2]", actual)).isNull(); // 含 null 题号
        String valid = objectMapper.writeValueAsString(Arrays.asList(3L, 1L, 2L));
        assertThat(c.readQuestionOrder(valid, actual)).containsExactly(3L, 1L, 2L);
    }

    @Test
    @DisplayName("读取选项映射：非法 JSON 返回空映射，不抛异常")
    void readOptionOrdersToleratesCorruption() {
        ExamSessionShuffleComponent c = componentWithSeed(1L);
        assertThat(c.readOptionOrders(null)).isEmpty();
        assertThat(c.readOptionOrders("{bad")).isEmpty();
    }

    @Test
    @DisplayName("题型判定：仅选择题参与选项乱序")
    void choiceTypeRecognition() {
        ExamSessionShuffleComponent c = componentWithSeed(1L);
        assertThat(c.isChoiceType("SINGLE_CHOICE")).isTrue();
        assertThat(c.isChoiceType("SINGLE")).isTrue();
        assertThat(c.isChoiceType("MULTIPLE_CHOICE")).isTrue();
        assertThat(c.isChoiceType("MULTIPLE")).isTrue();
        assertThat(c.isChoiceType("TRUE_FALSE")).isFalse();
        assertThat(c.isChoiceType("ESSAY")).isFalse();
        assertThat(c.isChoiceType(null)).isFalse();
    }

    @Test
    @DisplayName("选项个数为 null 时跳过该题，不抛异常")
    void nullOptionCountIsSkipped() throws Exception {
        Map<Long, Integer> counts = new HashMap<>();
        counts.put(1L, null);
        counts.put(2L, 3);
        String json = componentWithSeed(1L).generateOptionOrders(counts);
        Map<Long, int[]> parsed = objectMapper.readValue(json,
                new com.fasterxml.jackson.core.type.TypeReference<Map<Long, int[]>>() {});
        assertThat(parsed).containsOnlyKeys(2L);
    }

    @Test
    @DisplayName("选项映射 JSON 为 null 字面量或空对象时返回空映射")
    void nullJsonYieldsEmptyMap() {
        assertThat(componentWithSeed(1L).readOptionOrders("null")).isEmpty();
        assertThat(componentWithSeed(1L).readOptionOrders("{}")).isEmpty();
        assertThat(componentWithSeed(1L).readOptionOrders("")).isEmpty();
    }

    @Test
    @DisplayName("反解边界：展示位越界、小写字母、空串一律原样返回")
    void restoreLetterEdgeCases() {
        ExamSessionShuffleComponent c = componentWithSeed(1L);
        int[] shortMapping = {0, 1};
        assertThat(c.restoreLetter("Z", shortMapping)).isEqualTo("Z"); // 越界
        assertThat(c.restoreLetter("a", shortMapping)).isEqualTo("a"); // 非大写
        assertThat(c.restoreLetter("5", shortMapping)).isEqualTo("5"); // 数字字符 < 'A'
        assertThat(c.restoreLetter("", shortMapping)).isEmpty();
        assertThat(c.restoreLetter("A", null)).isEqualTo("A");
    }

    @Test
    @DisplayName("序列化失败时明确抛异常，不静默吞掉乱序方案错误")
    void serializationFailureThrows() throws Exception {
        ObjectMapper broken = org.mockito.Mockito.mock(ObjectMapper.class);
        when(broken.writeValueAsString(any())).thenThrow(
                new com.fasterxml.jackson.core.JsonProcessingException("boom") {});
        ExamSessionShuffleComponent c = new ExamSessionShuffleComponent(broken);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> c.generateQuestionOrder(List.of(1L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("乱序方案序列化失败");
    }

    @Test
    @DisplayName("空输入边界：空题集与空选项不产生方案")
    void emptyInputs() throws Exception {
        ExamSessionShuffleComponent c = componentWithSeed(1L);
        assertThat(objectMapper.readValue(c.generateQuestionOrder(Collections.emptyList()), List.class)).isEmpty();
        assertThat(objectMapper.readValue(c.generateOptionOrders(Collections.emptyMap()), Map.class)).isEmpty();
    }
}
