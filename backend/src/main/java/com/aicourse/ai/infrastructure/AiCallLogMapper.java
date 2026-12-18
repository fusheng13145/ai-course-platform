package com.aicourse.ai.infrastructure;

import com.aicourse.ai.model.AiCallLog;
import com.aicourse.ai.model.AiCapacityRow;
import com.aicourse.ai.model.AiModelCostRow;
import com.aicourse.ai.model.AiModelDayRow;
import com.aicourse.ai.model.AiUsageByCourseVO;
import com.aicourse.ai.model.AiUsageByDayVO;
import com.aicourse.ai.model.AiUsageBySceneVO;
import com.aicourse.ai.model.AiSceneMetricRow;
import com.aicourse.ai.model.AiSceneModelRow;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 调用日志 Mapper
 */
@Mapper
public interface AiCallLogMapper extends BaseMapper<AiCallLog> {

    /**
     * 按课程聚合指定时间窗内的 AI 用量。
     *
     * <p>时间窗为左闭右开 {@code [from, to)}，与前端"最近 N 天"的口径一致；
     * 关联 {@code courses} 取课程名，未绑定课程（{@code course_id IS NULL}）与课程已删除
     * 的行都会作为独立分组返回（左连接，不丢行）。</p>
     *
     * @param from 起始时间（含）
     * @param to   结束时间（不含）
     * @return 按调用次数倒序的聚合行
     */
    @Select("""
            SELECT l.course_id    AS courseId,
                   c.name         AS courseName,
                   COUNT(*)       AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COALESCE(AVG(l.duration_ms), 0)                          AS avgDurationMs,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls
            FROM ai_call_logs l
            LEFT JOIN courses c ON c.id = l.course_id
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
            GROUP BY l.course_id, c.name
            ORDER BY calls DESC, l.course_id ASC
            """)
    List<AiUsageByCourseVO> selectUsageByCourse(@Param("from") LocalDateTime from,
                                                @Param("to") LocalDateTime to);

    /**
     * 按课程聚合指定时间窗内、且属于指定学院的 AI 用量。
     *
     * <p>与 {@link #selectUsageByCourse} 的口径差异：使用内连接并按 {@code courses.college_id}
     * 过滤，因此 {@code course_id IS NULL} 的平台级调用不会出现在院系视图中（无学院归属）。</p>
     *
     * @param from 起始时间（含）
     * @param to   结束时间（不含）
     * @param collegeId 学院ID
     * @return 该学院按调用次数倒序的聚合行
     */
    @Select("""
            SELECT l.course_id    AS courseId,
                   c.name         AS courseName,
                   COUNT(*)       AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COALESCE(AVG(l.duration_ms), 0)                          AS avgDurationMs,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls
            FROM ai_call_logs l
            INNER JOIN courses c ON c.id = l.course_id
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
              AND c.college_id = #{collegeId}
            GROUP BY l.course_id, c.name
            ORDER BY calls DESC, l.course_id ASC
            """)
    List<AiUsageByCourseVO> selectUsageByCourseForCollege(@Param("from") LocalDateTime from,
                                                         @Param("to") LocalDateTime to,
                                                         @Param("collegeId") Long collegeId);

    /**
     * 按日聚合指定时间窗内的 AI 用量（2026-11-07 P2 批次：补齐「按日维度」）。
     *
     * <p>时间窗为左闭右开 {@code [from, to)}；没有调用的日期不出行，由前端按区间补零。
     * day 按服务器时区的 {@code DATE(created_at)} 归组。</p>
     *
     * @return 按日期升序的聚合行
     */
    @Select("""
            SELECT DATE_FORMAT(l.created_at, '%Y-%m-%d') AS day,
                   COUNT(*)       AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COALESCE(AVG(l.duration_ms), 0)                          AS avgDurationMs,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls
            FROM ai_call_logs l
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
            GROUP BY DATE_FORMAT(l.created_at, '%Y-%m-%d')
            ORDER BY day ASC
            """)
    List<AiUsageByDayVO> selectUsageByDay(@Param("from") LocalDateTime from,
                                          @Param("to") LocalDateTime to);

    /**
     * 按日聚合指定时间窗内、且属于指定学院的 AI 用量（内连接口径，未绑定课程不计入）。
     */
    @Select("""
            SELECT DATE_FORMAT(l.created_at, '%Y-%m-%d') AS day,
                   COUNT(*)       AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COALESCE(AVG(l.duration_ms), 0)                          AS avgDurationMs,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls
            FROM ai_call_logs l
            INNER JOIN courses c ON c.id = l.course_id
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
              AND c.college_id = #{collegeId}
            GROUP BY DATE_FORMAT(l.created_at, '%Y-%m-%d')
            ORDER BY day ASC
            """)
    List<AiUsageByDayVO> selectUsageByDayForCollege(@Param("from") LocalDateTime from,
                                                    @Param("to") LocalDateTime to,
                                                    @Param("collegeId") Long collegeId);

    /**
     * 按能力（调用场景 scene）聚合指定时间窗内的 AI 用量（补齐「按能力维度」）。
     *
     * @return 按调用次数倒序的聚合行
     */
    @Select("""
            SELECT l.scene        AS scene,
                   COUNT(*)       AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COALESCE(AVG(l.duration_ms), 0)                          AS avgDurationMs,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls
            FROM ai_call_logs l
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
            GROUP BY l.scene
            ORDER BY calls DESC, l.scene ASC
            """)
    List<AiUsageBySceneVO> selectUsageByScene(@Param("from") LocalDateTime from,
                                              @Param("to") LocalDateTime to);

    /**
     * 按能力聚合指定时间窗内、且属于指定学院的 AI 用量（内连接口径，未绑定课程不计入）。
     */
    @Select("""
            SELECT l.scene        AS scene,
                   COUNT(*)       AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COALESCE(AVG(l.duration_ms), 0)                          AS avgDurationMs,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls
            FROM ai_call_logs l
            INNER JOIN courses c ON c.id = l.course_id
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
              AND c.college_id = #{collegeId}
            GROUP BY l.scene
            ORDER BY calls DESC, l.scene ASC
            """)
    List<AiUsageBySceneVO> selectUsageBySceneForCollege(@Param("from") LocalDateTime from,
                                                        @Param("to") LocalDateTime to,
                                                        @Param("collegeId") Long collegeId);

    // ==================== SC-07 成本与容量看板 ====================

    /** 成本看板：按「供应商 × 模型」聚合（全校口径）。 */
    @Select("""
            SELECT l.provider AS provider,
                   l.model    AS model,
                   COUNT(*)   AS calls,
                   COALESCE(SUM(l.prompt_tokens), 0)     AS promptTokens,
                   COALESCE(SUM(l.completion_tokens), 0) AS completionTokens
            FROM ai_call_logs l
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
            GROUP BY l.provider, l.model
            ORDER BY calls DESC, l.model ASC
            """)
    List<AiModelCostRow> selectCostByModel(@Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to);

    /** 成本看板：按「供应商 × 模型」聚合，院系口径（内连接 courses，未绑定课程的调用不计入）。 */
    @Select("""
            SELECT l.provider AS provider,
                   l.model    AS model,
                   COUNT(*)   AS calls,
                   COALESCE(SUM(l.prompt_tokens), 0)     AS promptTokens,
                   COALESCE(SUM(l.completion_tokens), 0) AS completionTokens
            FROM ai_call_logs l
            INNER JOIN courses c ON c.id = l.course_id
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
              AND c.college_id = #{collegeId}
            GROUP BY l.provider, l.model
            ORDER BY calls DESC, l.model ASC
            """)
    List<AiModelCostRow> selectCostByModelForCollege(@Param("from") LocalDateTime from,
                                                     @Param("to") LocalDateTime to,
                                                     @Param("collegeId") Long collegeId);

    /** 成本看板：按「日 × 供应商 × 模型」聚合（全校口径）。 */
    @Select("""
            SELECT DATE_FORMAT(l.created_at, '%Y-%m-%d') AS day,
                   l.provider AS provider,
                   l.model    AS model,
                   COUNT(*)   AS calls,
                   COALESCE(SUM(l.prompt_tokens), 0)     AS promptTokens,
                   COALESCE(SUM(l.completion_tokens), 0) AS completionTokens
            FROM ai_call_logs l
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
            GROUP BY DATE_FORMAT(l.created_at, '%Y-%m-%d'), l.provider, l.model
            ORDER BY day ASC
            """)
    List<AiModelDayRow> selectCostByDayModel(@Param("from") LocalDateTime from,
                                             @Param("to") LocalDateTime to);

    /** 成本看板：按「日 × 供应商 × 模型」聚合，院系口径。 */
    @Select("""
            SELECT DATE_FORMAT(l.created_at, '%Y-%m-%d') AS day,
                   l.provider AS provider,
                   l.model    AS model,
                   COUNT(*)   AS calls,
                   COALESCE(SUM(l.prompt_tokens), 0)     AS promptTokens,
                   COALESCE(SUM(l.completion_tokens), 0) AS completionTokens
            FROM ai_call_logs l
            INNER JOIN courses c ON c.id = l.course_id
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
              AND c.college_id = #{collegeId}
            GROUP BY DATE_FORMAT(l.created_at, '%Y-%m-%d'), l.provider, l.model
            ORDER BY day ASC
            """)
    List<AiModelDayRow> selectCostByDayModelForCollege(@Param("from") LocalDateTime from,
                                                       @Param("to") LocalDateTime to,
                                                       @Param("collegeId") Long collegeId);

    /** 容量看板：指定时间窗的总量/活跃用户/延迟/成功数。 */
    @Select("""
            SELECT COUNT(*) AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COUNT(DISTINCT l.user_id) AS activeUsers,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls,
                   COALESCE(AVG(l.duration_ms), 0) AS avgDurationMs,
                   COALESCE(MAX(l.duration_ms), 0) AS maxDurationMs
            FROM ai_call_logs l
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
            """)
    AiCapacityRow selectCapacity(@Param("from") LocalDateTime from,
                                 @Param("to") LocalDateTime to);

    /** 容量看板：院系口径（内连接 courses）。 */
    @Select("""
            SELECT COUNT(*) AS calls,
                   COALESCE(SUM(l.prompt_tokens + l.completion_tokens), 0) AS tokens,
                   COUNT(DISTINCT l.user_id) AS activeUsers,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls,
                   COALESCE(AVG(l.duration_ms), 0) AS avgDurationMs,
                   COALESCE(MAX(l.duration_ms), 0) AS maxDurationMs
            FROM ai_call_logs l
            INNER JOIN courses c ON c.id = l.course_id
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
              AND c.college_id = #{collegeId}
            """)
    AiCapacityRow selectCapacityForCollege(@Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to,
                                           @Param("collegeId") Long collegeId);

    /** 容量看板：单分钟调用峰值（全校口径）。 */
    @Select("""
            SELECT COALESCE(MAX(t.c), 0)
            FROM (
                SELECT COUNT(*) AS c
                FROM ai_call_logs l
                WHERE l.created_at >= #{from} AND l.created_at < #{to}
                GROUP BY DATE_FORMAT(l.created_at, '%Y-%m-%d %H:%i')
            ) t
            """)
    Long selectPeakCallsPerMinute(@Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to);

    /** 容量看板：单分钟调用峰值，院系口径。 */
    @Select("""
            SELECT COALESCE(MAX(t.c), 0)
            FROM (
                SELECT COUNT(*) AS c
                FROM ai_call_logs l
                INNER JOIN courses c ON c.id = l.course_id
                WHERE l.created_at >= #{from} AND l.created_at < #{to}
                  AND c.college_id = #{collegeId}
                GROUP BY DATE_FORMAT(l.created_at, '%Y-%m-%d %H:%i')
            ) t
            """)
    Long selectPeakCallsPerMinuteForCollege(@Param("from") LocalDateTime from,
                                             @Param("to") LocalDateTime to,
                                             @Param("collegeId") Long collegeId);

    // ==================== X-06-5 场景阈值评估 ====================

    /** 时间窗内按场景聚合调用量/成功率/回落率/平均耗时（全校口径）。 */
    @Select("""
            SELECT l.scene AS scene,
                   COUNT(*) AS calls,
                   COALESCE(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END), 0) AS successCalls,
                   COALESCE(SUM(CASE WHEN l.fallback_used = 1 THEN 1 ELSE 0 END), 0) AS fallbackCalls,
                   COALESCE(AVG(l.duration_ms), 0) AS avgDurationMs,
                   COALESCE(SUM(l.prompt_tokens), 0) AS promptTokens,
                   COALESCE(SUM(l.completion_tokens), 0) AS completionTokens
            FROM ai_call_logs l
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
            GROUP BY l.scene
            """)
    List<AiSceneMetricRow> selectSceneMetrics(@Param("from") LocalDateTime from,
                                               @Param("to") LocalDateTime to);

    /** 时间窗内按场景 × 模型聚合 token 用量，供按当前单价估算场景日均成本。 */
    @Select("""
            SELECT l.scene AS scene,
                   l.provider AS provider,
                   l.model AS model,
                   COUNT(*) AS calls,
                   COALESCE(SUM(l.prompt_tokens), 0) AS promptTokens,
                   COALESCE(SUM(l.completion_tokens), 0) AS completionTokens
            FROM ai_call_logs l
            WHERE l.created_at >= #{from} AND l.created_at < #{to}
            GROUP BY l.scene, l.provider, l.model
            """)
    List<AiSceneModelRow> selectSceneModelUsage(@Param("from") LocalDateTime from,
                                                @Param("to") LocalDateTime to);
}
