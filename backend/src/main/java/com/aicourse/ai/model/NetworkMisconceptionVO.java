package com.aicourse.ai.model;

/** 《计算机网络》高频误解条目（X-05）。 */
public record NetworkMisconceptionVO(
        String id,
        String title,
        String concept,
        String symptom,
        String correction,
        String knowledgePoint,
        String verificationQuestion) {
}