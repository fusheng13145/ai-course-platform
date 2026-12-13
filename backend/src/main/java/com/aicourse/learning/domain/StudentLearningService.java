package com.aicourse.learning.domain;

import com.aicourse.learning.model.StudentTodosVO;

import java.util.Map;

/**
 * 学生端学习核心服务
 * <p>对标超星学习通的学生核心模块，聚合：
 * 1) 学生首页/学习空间驾驶舱（课程+待办+消息+学情）
 * 2) 成绩总览
 * 3) 学情可视化
 * <p>设计纪律（沿用教师端重构）：
 * - 聚合结果不进 Redis 缓存（规避泛型擦除/序列化陷阱）。
 * - 每个子聚合独立 try/catch 兜底，保证驾驶舱永不整体空白。
 *
 * <p><b>V47（2026-12-05）</b>：章节任务点的完成度与完成态读写统一到 V46 的
 * {@code chapter_item_progress}，原「按旧任务点计完成度」的 6 个方法
 * （学习中心 / 进度摘要 / 标记完成 / 视频状态 / 视频心跳 / 测验提交）已下线，
 * 对外只保留 {@code GET /student/courses/{courseId}/outline} 一套完成度口径。</p>
 */
public interface StudentLearningService {

    /**
     * 学生首页/学习空间聚合驾驶舱
     * @param userId 当前学生ID
     * @return 聚合 Map：courses / todos(assignments,exams,signIns) / notifications / learningStats / analytics / summary
     */
    Map<String, Object> getStudentDashboard(Long userId);

    /**
     * 学生成绩总览（按课程聚合作业/考试/总评）
     */
    Map<String, Object> getGrades(Long userId);

    /**
     * 学生端学情可视化数据（D7 增强，供 Dashboard 图表渲染）。
     * 纯聚合查询、不落缓存、子项独立兜底：
     * <ul>
     *   <li>{@code durationTrend}：近 14 天学习时长趋势（learning_records.duration 按日聚合）；</li>
     *   <li>{@code radarData}：课程薄弱度雷达（wrong_questions 按课程统计未掌握率，取前 6）；</li>
     *   <li>{@code heatmapData}：课程 × 近 7 天学习活跃热力图（learning_records 按课程×日期聚合时长）。</li>
     * </ul>
     * @param userId 当前学生ID
     * @return 上述三组数据的聚合 Map
     */
    Map<String, Object> getVisualizationData(Long userId);

    /**
     * 学生待办统一聚合（L1-08）：未交作业 / 未完成任务点 / 待考 / 待签到。
     * <p>实时派生不落表，计数与列表同源；学生完成任一项后再次调用即不再返回该项。</p>
     * @param userId 当前学生ID
     * @return 统一待办结构 {@link StudentTodosVO}
     */
    StudentTodosVO getTodos(Long userId);
}
