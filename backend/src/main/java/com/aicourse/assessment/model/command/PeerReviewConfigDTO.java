package com.aicourse.assessment.model.command;

import lombok.Data;

import java.math.BigDecimal;

/** 任务自评/互评配置（L0-05）。默认关闭；权重为百分比，教师权重 = 100 - 自评 - 互评。 */
@Data
public class PeerReviewConfigDTO {

    private Boolean enabled;

    private BigDecimal selfWeight;

    private BigDecimal peerWeight;

    private Integer reviewerCount;
}
