package com.aicourse.ai.model;

import java.util.List;
import java.util.Map;

/** 计网计算题（X-05）：生成时不下发答案，仅返回题干、参数与步骤要求。 */
public record NetworkCalcProblemVO(
        String type,
        String title,
        String question,
        Map<String, Object> params,
        List<StepSpec> steps) {

    public record StepSpec(String key, String label, int points) {
    }
}