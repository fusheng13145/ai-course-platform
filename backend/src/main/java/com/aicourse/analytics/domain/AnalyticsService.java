package com.aicourse.analytics.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.aicourse.learning.model.CourseRiskPredictionVO;

/**
 * 数据统计分析业务接口
 * 提供平台总览、用户学习数据、课程分析、考试统计等全方位数据分析功能
 */
public interface AnalyticsService {

    /**
     * 获取平台总览数据（基础仪表盘）
     * @return 仪表盘统计数据
     */
    Map<String, Object> getDashboard();

    /**
     * 获取平台总览数据（院系口径）。
     * @param collegeId 学院ID；null 表示校级
     * @return 仪表盘统计数据
     */
    Map<String, Object> getDashboard(Long collegeId);

    /**
     * 获取平台综合总览（增强版：含活跃度、完成率等）
     * @return 平台总览数据
     */
    Map<String, Object> getPlatformOverview();

    /**
     * 获取平台综合总览（院系口径）。
     * @param collegeId 学院ID；null 表示校级
     * @return 平台总览数据
     */
    Map<String, Object> getPlatformOverview(Long collegeId);

    /**
     * 获取个人学习数据概览
     * @param userId 用户ID
     * @return 个人统计数据
     */
    Map<String, Object> getUserDashboard(Long userId);

    /**
     * 获取用户学习趋势数据
     * @param userId 用户ID
     * @return 趋势数据列表
     */
    List<Map<String, Object>> getLearningTrends(Long userId);

    /**
     * 获取学习热力图数据（按日期统计学习时长）
     * @param userId 用户ID
     * @param startDate 开始日期
     * @param endDate 结束日期
     * @return 热力图数据列表
     */
    List<Map<String, Object>> getLearningHeatmap(Long userId, LocalDate startDate, LocalDate endDate);

    /**
     * 获取平台级热力图数据（管理员专用，聚合所有用户按星期+时段的活跃度）
     * @param days 统计天数
     * @return 热力图数据列表 [dayOfWeek, hour, count]
     */
    List<Map<String, Object>> getPlatformHeatmap(int days);

    /**
     * 获取平台级热力图数据（院系口径）。
     * @param days 统计天数
     * @param collegeId 学院ID；null 表示校级
     * @return 热力图数据列表 [dayOfWeek, hour, count]
     */
    List<Map<String, Object>> getPlatformHeatmap(int days, Long collegeId);

    /**
     * 获取课程成绩分布（基础版）
     * @param courseId 课程ID
     * @return 成绩分布数据
     */
    Map<String, Object> getGradeDistribution(Long courseId);

    /**
     * 获取课程成绩分布直方图（增强版：按分数段统计）
     * @param courseId 课程ID
     * @return 成绩分布直方图数据
     */
    Map<String, Object> getGradeDistributionHistogram(Long courseId);

    /**
     * 获取课程综合分析数据
     * @param courseId 课程ID
     * @return 课程分析结果
     */
    Map<String, Object> getCourseAnalysis(Long courseId);

    /**
     * 获取热门课程排行（按选课人数排序）
     * @return 课程排行榜列表
     */
    List<Map<String, Object>> getCourseRanking();

    /**
     * 教学监督 / 成绩概览共用聚合（2026-11-07 全量实现批）：每课的
     * 在学人数、平均进度/总评、预警数、进行中考试、待批阅提交。
     * @return 每课一行，按学生数降序
     */
    List<Map<String, Object>> getTeachingSummary();

    /**
     * 获取热门课程排行（院系口径）。
     * @param collegeId 学院ID；null 表示校级
     * @return 课程排行榜列表
     */
    List<Map<String, Object>> getCourseRanking(Long collegeId);

    /**
     * 获取用户增长趋势（按天统计新增用户）
     * @param days 统计天数
     * @return 用户增长趋势数据
     */
    List<Map<String, Object>> getUserGrowthTrend(int days);

    /**
     * 获取用户增长趋势（院系口径）。
     * @param days 统计天数
     * @param collegeId 学院ID；null 表示校级
     * @return 用户增长趋势数据
     */
    List<Map<String, Object>> getUserGrowthTrend(int days, Long collegeId);

    /**
     * 获取考试统计详情
     * @param examPaperId 试卷ID
     * @return 考试统计数据
     */
    Map<String, Object> getExamStatistics(Long examPaperId);

    /**
     * 获取教师端仪表盘数据
     * @param teacherId 教师ID
     * @return 教师统计数据（课程数、学生数、待批改数、平均分等）
     */
    Map<String, Object> getTeacherDashboard(Long teacherId);

    /**
     * 获取挂科风险学生列表（管理员/教师）
     * @param groupBy 分组维度（class/department/major）
     * @param courseId 课程ID（可选）
     * @param department 院系（可选）
     * @param major 专业（可选）
     * @param classId 班级ID（可选）
     * @return 挂科风险数据
     */
    Map<String, Object> getAtRiskStudents(String groupBy, Long courseId, String department, String major, Long classId);

    /**
     * 获取挂科风险学生列表（院系口径）。
     * @param groupBy 分组维度（class/department/major）
     * @param courseId 课程ID（可选）
     * @param department 院系（可选）
     * @param major 专业（可选）
     * @param classId 班级ID（可选）
     * @param collegeId 学院ID；null 表示校级
     * @return 挂科风险数据
     */
    Map<String, Object> getAtRiskStudents(String groupBy, Long courseId, String department, String major,
                                          Long classId, Long collegeId);

    /**
     * 导出教学报告
     * @param courseId 课程ID
     * @return 报告数据
     */
    Map<String, Object> exportReport(Long courseId);

    /**
     * 获取课程下全体学生的学情进度列表（教师端按课程查看每个学生的学习情况）
     * @param courseId 课程ID
     * @return 学生学情列表：姓名、学号、学习进度、任务点完成数、作业均分、考试均分、最后活跃时间
     */
    List<Map<String, Object>> getStudentCourseProgressList(Long courseId);

    /**
     * 获取某学生在指定课程下的个体学情明细（任务点完成情况 + 作业成绩 + 考试成绩）
     * @param courseId 课程ID
     * @param studentId 学生ID
     * @return 个体学情明细
     */
    Map<String, Object> getStudentCourseDetail(Long courseId, Long studentId);

    /**
     * 预测指定课程的学生学情风险（P2 预测性学情预警）
     * @param courseId 课程ID
     * @return 课程级风险预测（含汇总与各学生风险明细）
     */
    CourseRiskPredictionVO predictCourseRisk(Long courseId);
}