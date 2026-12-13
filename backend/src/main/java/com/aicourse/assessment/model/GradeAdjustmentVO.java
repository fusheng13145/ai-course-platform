package com.aicourse.assessment.model;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 成绩手动调整留痕出参。
 * 姓名按需回填（学生/操作人），查不到时回落为 ID 或 null，不阻断记录展示。
 */
@Data
public class GradeAdjustmentVO {

    private Long id;

    private Long itemId;

    private Long studentId;

    private String studentName;

    private String componentKey;

    /** 维度名称（按当前成绩方案回填；方案已改则可能为空） */
    private String componentName;

    /** 调整前分数；null 表示首次录入 */
    private BigDecimal oldScore;

    private BigDecimal newScore;

    private Long operatorId;

    private String operatorName;

    private String reason;

    private LocalDateTime createdAt;
}
