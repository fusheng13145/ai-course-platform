package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.GradeItem;
import com.aicourse.assessment.model.GradeAdjustmentVO;

import java.math.BigDecimal;
import java.util.List;

/**
 * 成绩手动调整留痕：只在教师手工录入/改分时写入，自动汇总不经过这里。
 */
public interface GradeAdjustmentService {

    /**
     * 记录一次手动调整。分数未变化（旧值 = 新值）时不写库。
     *
     * @param courseId   课程ID
     * @param item       落库后的成绩项（取 id / policyId / studentId / componentKey）
     * @param oldScore   调整前分数，首次录入传 null
     * @param newScore   调整后分数
     * @param operatorId 操作人
     * @param reason     原因（录入备注）
     */
    void record(Long courseId, GradeItem item, BigDecimal oldScore, BigDecimal newScore,
                Long operatorId, String reason);

    /** 某课程最近的手动调整记录（按时间倒序）。 */
    List<GradeAdjustmentVO> listByCourse(Long courseId, int limit);
}
