package com.aicourse.communication.model;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 干预发起后的学生再测（PRACTICE_ANSWER）证据摘要。 */
@Data
public class InterventionRetestVO {

    private Long interventionId;

    private Long studentId;

    private Long courseId;

    /** 干预发起后该生在本课程完成的练习提交次数。 */
    private int practiceCount;

    /** 其中答对次数。 */
    private int correctCount;

    /** 练习覆盖的知识点 ID（去重）。 */
    private List<Long> knowledgePointIds;

    private LocalDateTime lastPracticedAt;

    /** 是否有可引用的再测记录。 */
    private boolean hasEvidence;
}