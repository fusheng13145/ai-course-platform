package com.aicourse.ai.model;

import java.util.List;

/** 计网计算题步骤评分结果（X-05）。 */
public record NetworkCalcGradeVO(
        String type,
        int score,
        int maxScore,
        boolean passed,
        List<StepResult> steps,
        List<String> errorCauses,
        String summary) {

    public record StepResult(
            String key,
            String label,
            String submitted,
            String expected,
            boolean correct,
            int pointsAwarded,
            int maxPoints,
            String errorCause) {
    }
}