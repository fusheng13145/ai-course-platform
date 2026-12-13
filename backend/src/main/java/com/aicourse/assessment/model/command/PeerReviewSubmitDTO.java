package com.aicourse.assessment.model.command;

import lombok.Data;

import java.math.BigDecimal;

/** 学生提交一次自评/互评（L0-05）。 */
@Data
public class PeerReviewSubmitDTO {

    private BigDecimal score;

    private String comment;

    /** 评价耗时（秒），用于「评价过快」质量提示；前端可传。 */
    private Integer timeSpentSeconds;
}
