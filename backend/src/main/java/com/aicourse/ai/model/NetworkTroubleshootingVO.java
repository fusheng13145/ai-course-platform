package com.aicourse.ai.model;

import java.util.List;

/** 协议排错案例（X-05）。 */
public record NetworkTroubleshootingVO(
        String id,
        String title,
        String scenario,
        String symptom,
        List<Step> steps,
        String conclusion,
        List<String> relatedConcepts) {

    public record Step(String action, String expected) {
    }
}