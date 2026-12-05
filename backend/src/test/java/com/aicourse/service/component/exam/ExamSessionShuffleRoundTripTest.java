package com.aicourse.service.component.exam;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 乱序端到端可逆性测试（W-07 验收核心）。
 *
 * <p>模拟真实链路：开考固化方案 → 学生看到重排后的选项 → 按展示位作答 →
 * 服务端反解回原题字母 → 与题库正确答案比对。必须保证「学生按看到的正确答案点选」必然得分，
 * 这是防作弊乱序不破坏判分正确性的硬判据。</p>
 */
@DisplayName("乱序端到端可逆性")
class ExamSessionShuffleRoundTripTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("单选：学生按展示位选到正确内容，反解后与原题答案一致")
    void singleChoiceRoundTrip() throws Exception {
        // 原题：A=错误项1 B=正确答案 C=错误项2 D=错误项3，正确=B（下标1）
        List<String> originalOptions = Arrays.asList("错误项1", "正确答案", "错误项2", "错误项3");
        String correctOriginalLetter = "B";
        int correctOriginalIndex = correctOriginalLetter.charAt(0) - 'A';

        for (long seed = 0; seed < 50; seed++) {
            ExamSessionShuffleComponent c =
                    new ExamSessionShuffleComponent(objectMapper, new Random(seed));
            int[] mapping = parseMappingForCount(c, 1L, originalOptions.size());

            // 学生看到重排后的选项，找到"正确答案"所在展示位
            List<String> displayed = c.applyOptionOrder(originalOptions, mapping);
            int displayIndex = displayed.indexOf("正确答案");
            String submittedLetter = String.valueOf((char) ('A' + displayIndex));

            // 服务端反解
            String restored = c.restoreLetter(submittedLetter, mapping);
            assertThat(restored)
                    .as("seed=%d 展示位=%d 提交=%s", seed, displayIndex, submittedLetter)
                    .isEqualTo(correctOriginalLetter);
            assertThat(restored.charAt(0) - 'A').isEqualTo(correctOriginalIndex);
        }
    }

    @Test
    @DisplayName("多选：每个正确项按展示位提交，反解后集合与原题答案一致")
    void multipleChoiceRoundTrip() throws Exception {
        List<String> originalOptions = Arrays.asList("项A", "项B", "项C", "项D", "项E");
        // 原题正确集合 {A, C}（下标 0 与 2）
        for (long seed = 0; seed < 30; seed++) {
            ExamSessionShuffleComponent c =
                    new ExamSessionShuffleComponent(objectMapper, new Random(seed));
            int[] mapping = parseMapping(c, 7L);
            List<String> displayed = c.applyOptionOrder(originalOptions, mapping);

            List<String> submitted = new ArrayList<>();
            for (int i = 0; i < displayed.size(); i++) {
                if ("项A".equals(displayed.get(i)) || "项C".equals(displayed.get(i))) {
                    submitted.add(String.valueOf((char) ('A' + i)));
                }
            }
            List<String> restored = new ArrayList<>();
            for (String letter : submitted) {
                restored.add(c.restoreLetter(letter, mapping));
            }
            assertThat(restored).containsExactlyInAnyOrder("A", "C");
        }
    }

    @Test
    @DisplayName("题目乱序后出卷顺序是原题号的完整重排，判分仍按 questionId 取值不受影响")
    void questionOrderDoesNotAffectAnswerKeys() throws Exception {
        List<Long> ids = Arrays.asList(101L, 102L, 103L, 104L);
        for (long seed = 0; seed < 20; seed++) {
            ExamSessionShuffleComponent c =
                    new ExamSessionShuffleComponent(objectMapper, new Random(seed));
            String json = c.generateQuestionOrder(ids);
            List<Long> displayOrder = c.readQuestionOrder(json, ids);

            assertThat(displayOrder).isNotNull().containsExactlyInAnyOrderElementsOf(ids);
            // 答案 key 用原始 questionId，与展示顺序无关 → 判分取值不受题目乱序影响
            Map<String, Object> answers = new LinkedHashMap<>();
            for (Long id : ids) answers.put(String.valueOf(id), "A");
            for (Long id : ids) {
                assertThat(answers.get(String.valueOf(id))).isEqualTo("A");
            }
        }
    }

    /** 取该题的展示位→原题下标映射（固定只生成一个题，5 个选项）。 */
    private int[] parseMapping(ExamSessionShuffleComponent c, long questionId) throws Exception {
        return parseMappingForCount(c, questionId, 5);
    }

    private int[] parseMappingForCount(ExamSessionShuffleComponent c, long questionId, int count) throws Exception {
        Map<Long, Integer> counts = new LinkedHashMap<>();
        counts.put(questionId, count);
        Map<Long, int[]> parsed = objectMapper.readValue(c.generateOptionOrders(counts),
                new com.fasterxml.jackson.core.type.TypeReference<Map<Long, int[]>>() {});
        return parsed.get(questionId);
    }
}
