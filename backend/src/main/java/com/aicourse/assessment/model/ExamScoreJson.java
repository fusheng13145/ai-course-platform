package com.aicourse.assessment.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 考试题目得分 JSON 的只读解析工具。
 *
 * <p>自动阅卷把主观题写成 {@code -1} 哨兵，但会话状态仍是 {@code GRADED}。
 * 展示层需要知道“还有几题等人工评分”，否则会把客观题暂评误报成已阅卷。
 * 这里只做计数，不参与评分本身。</p>
 */
public final class ExamScoreJson {

    private static final Logger log = LoggerFactory.getLogger(ExamScoreJson.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ExamScoreJson() {
    }

    /**
     * 统计 question_scores 中值为负（待人工评分）的题目数。
     * 非法/空 JSON 一律按 0 处理，避免展示层因历史脏数据再次失败。
     */
    public static int countPending(String questionScores) {
        if (questionScores == null || questionScores.isBlank()) {
            return 0;
        }
        try {
            JsonNode root = MAPPER.readTree(questionScores);
            if (root == null || !root.isObject()) {
                return 0;
            }
            int pending = 0;
            for (JsonNode value : root) {
                if (value != null && value.isNumber() && value.decimalValue().signum() < 0) {
                    pending++;
                }
            }
            return pending;
        } catch (Exception e) {
            log.debug("考试得分 JSON 解析失败，按 0 处理", e);
            return 0;
        }
    }
}
