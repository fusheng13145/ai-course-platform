package com.aicourse.service.component.exam;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * 考试防作弊乱序的唯一实现源（W-07）。
 *
 * <p>会话开考时把乱序方案固化为两段 JSON，之后出卷与判分都只读这两段，保证
 * 「学生看到的顺序」与「判分反解的依据」恒为同一份，不因重新出卷或重试判分而漂移：</p>
 * <ul>
 *   <li>{@code questionOrder}：按展示顺序排列的 questionId 数组；</li>
 *   <li>{@code optionOrders}：{@code {questionId: [原题选项下标...]}}，数组下标＝展示位、值＝原题下标。</li>
 * </ul>
 *
 * <p>仅对客观选择题（SINGLE_CHOICE / SINGLE / MULTIPLE_CHOICE / MULTIPLE）生成选项乱序；
 * 判断题的「正确/错误」按钮不参与，避免语义反转。主观题没有选项，亦不参与。</p>
 *
 * <p>所有方法为无状态纯函数（除注入的 ObjectMapper），便于单测直接验证：
 * 乱序方案保留原题全集、不丢不重；反解只作用在展示位字母上，原题字母与历史会话保持兼容。</p>
 */
@Slf4j
@Component
public class ExamSessionShuffleComponent {

    /** 选项乱序只作用于这两类选择题；判断题/主观题保持原顺序。 */
    private static final String SINGLE = "SINGLE_CHOICE";
    private static final String SINGLE_ALIAS = "SINGLE";
    private static final String MULTIPLE = "MULTIPLE_CHOICE";
    private static final String MULTIPLE_ALIAS = "MULTIPLE";

    private final ObjectMapper objectMapper;
    private final Random random;

    @Autowired
    public ExamSessionShuffleComponent(ObjectMapper objectMapper) {
        this(objectMapper, new Random());
    }

    /** 可注入固定种子的 Random，供单测确定性验证排列正确性（不参与容器注入）。 */
    public ExamSessionShuffleComponent(ObjectMapper objectMapper, Random random) {
        this.objectMapper = objectMapper;
        this.random = random;
    }

    /** 生成题目乱序方案：对题号列表做一次洗牌，返回 JSON 数组。 */
    public String generateQuestionOrder(List<Long> questionIds) {
        List<Long> order = new ArrayList<>(questionIds);
        Collections.shuffle(order, random);
        return toJson(order);
    }

    /**
     * 生成选项乱序方案。
     *
     * @param optionCounts questionId → 原题选项个数；只有选择题类型才会传入
     * @return {@code {questionId: [原题下标按展示位排列...]}} 的 JSON；无选项时返回 "{}"
     */
    public String generateOptionOrders(Map<Long, Integer> optionCounts) {
        Map<Long, int[]> result = new HashMap<>();
        for (Map.Entry<Long, Integer> e : optionCounts.entrySet()) {
            int n = e.getValue() == null ? 0 : e.getValue();
            if (n < 2) {
                continue;
            }
            int[] displayToOriginal = new int[n];
            for (int i = 0; i < n; i++) {
                displayToOriginal[i] = i;
            }
            // Fisher-Yates，避免 Collections.shuffle 对 primitive int[] 无从下手
            for (int i = n - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int tmp = displayToOriginal[i];
                displayToOriginal[i] = displayToOriginal[j];
                displayToOriginal[j] = tmp;
            }
            result.put(e.getKey(), displayToOriginal);
        }
        return toJson(result);
    }

    /** 题型是否参与选项乱序。 */
    public boolean isChoiceType(String type) {
        if (type == null) {
            return false;
        }
        String t = type.trim();
        return SINGLE.equals(t) || SINGLE_ALIAS.equals(t) || MULTIPLE.equals(t) || MULTIPLE_ALIAS.equals(t);
    }

    /**
     * 读取题目展示顺序。空白/损坏/与真实题目集不一致时返回 null，调用方回退原始顺序。
     * 「不一致」判定：必须恰好等于真实题号集合，防历史脏数据把某题整题丢失。
     */
    public List<Long> readQuestionOrder(String json, List<Long> actualQuestionIds) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            List<Long> order = objectMapper.readValue(json, new TypeReference<List<Long>>() {});
            if (order == null || order.size() != actualQuestionIds.size()) {
                return null;
            }
            if (order.stream().anyMatch(Objects::isNull) || !order.stream().allMatch(actualQuestionIds::contains)) {
                return null;
            }
            return order;
        } catch (JsonProcessingException e) {
            log.warn("考试乱序方案 JSON 损坏，回退原序: {}", e.getMessage());
            return null;
        }
    }

    /** 读取选项映射；非法 JSON 返回空 Map（等价于不乱序）。 */
    public Map<Long, int[]> readOptionOrders(String json) {
        if (json == null || json.isBlank()) {
            return new HashMap<>();
        }
        try {
            Map<Long, int[]> parsed = objectMapper.readValue(json,
                    new TypeReference<Map<Long, int[]>>() {});
            return parsed == null ? new HashMap<>() : parsed;
        } catch (JsonProcessingException e) {
            log.warn("选项乱序映射 JSON 损坏，回退原序: {}", e.getMessage());
            return new HashMap<>();
        }
    }

    /**
     * 按展示位映射重排选项列表：展示位 i 显示原题下标 displayToOriginal[i] 的选项。
     * 映射越界或缺失时整题回退原序，绝不输出半重排的残缺选项。
     */
    public List<String> applyOptionOrder(List<String> originalOptions, int[] displayToOriginal) {
        if (displayToOriginal == null || displayToOriginal.length != originalOptions.size()) {
            return originalOptions;
        }
        for (int idx : displayToOriginal) {
            if (idx < 0 || idx >= originalOptions.size()) {
                return originalOptions;
            }
        }
        List<String> ordered = new ArrayList<>(originalOptions.size());
        for (int idx : displayToOriginal) {
            ordered.add(originalOptions.get(idx));
        }
        return ordered;
    }

    /**
     * 把学生提交的「展示位字母」反解为「原题字母」。
     *
     * <p>只处理 A-Z 单字母（含多选的逗号串在调用方拆分后逐个传入）。非字母输入原样返回，
     * 保证历史会话（optionOrders 为空）与判断题 true/false 不受影响。</p>
     *
     * @param displayLetter 展示位字母，如 "A"
     * @param displayToOriginal 该题展示位→原题下标映射
     * @return 原题字母，如 "C"
     */
    public String restoreLetter(String displayLetter, int[] displayToOriginal) {
        if (displayLetter == null || displayToOriginal == null) {
            return displayLetter;
        }
        String letter = displayLetter.trim();
        if (letter.length() != 1 || letter.charAt(0) < 'A' || letter.charAt(0) > 'Z') {
            return displayLetter;
        }
        int displayIndex = letter.charAt(0) - 'A';
        if (displayIndex >= displayToOriginal.length) {
            return displayLetter;
        }
        int originalIndex = displayToOriginal[displayIndex];
        return String.valueOf((char) ('A' + originalIndex));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("乱序方案序列化失败", e);
        }
    }
}
