package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.GradeSyncResultVO;

import java.util.Map;

/**
 * 过程性成绩自动汇总服务（P0-7）。
 *
 * <p>成绩方案（{@code grade_policies}）与加权算法（{@code GradeServiceImpl#buildFinal}）齐备，
 * 但生产链路里没有任何一处把考试分/作业分写进明细表 {@code grade_items}，
 * 导致总评分母恒为空、总评恒为 0。本服务负责把来源数据按方案维度汇总回写。</p>
 *
 * <p>汇总不依赖事件时序：判分与批改后自动触发，也提供教师手动重算入口，
 * 因此历史数据补录与口径修正都能得到一致结果。</p>
 */
public interface GradeAggregationService {

    /**
     * 重算某学生在某课程下由系统托管的维度。
     *
     * @param studentId 学生ID
     * @param courseId  课程ID
     * @return 汇总摘要
     */
    GradeSyncResultVO syncStudentCourse(Long studentId, Long courseId);

    /**
     * 重算某课程下全部在读学生的自动维度。
     *
     * @param courseId 课程ID
     * @return 汇总统计（学生数、写入维度数、清空维度数）
     */
    Map<String, Object> syncCourse(Long courseId);
}
