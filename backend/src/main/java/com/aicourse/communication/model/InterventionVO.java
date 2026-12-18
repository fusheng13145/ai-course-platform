package com.aicourse.communication.model;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 学情干预记录出参（L1-11）。 */
@Data
public class InterventionVO {

    private Long id;

    private Long courseId;

    private Long studentId;

    private String studentName;

    private String studentNo;

    /** HIGH / MID / LOW */
    private String riskLevel;

    private Integer riskScore;

    /** NOTICE / MEETING / PRACTICE */
    private String actionType;

    private String note;

    /** OPEN / CLOSED */
    private String status;

    private LocalDateTime followUpAt;

    /** 仅 PRACTICE 有值。 */
    private List<Long> practiceQuestionIds;

    private Long createdBy;

    private LocalDateTime closedAt;

    private String conclusion;

    private LocalDateTime createdAt;

    /** OPEN 且 followUpAt 已过：教师端显示“待复核/已到期”。 */
    private boolean overdue;

    /** 关闭响应中附带发起后的再测证据摘要；列表接口不填充。 */
    private InterventionRetestVO retest;
}
