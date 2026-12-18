package com.aicourse.ai.domain;

import com.aicourse.ai.model.AiUsageByDayVO;
import com.aicourse.ai.model.AiUsageBySceneVO;
import java.util.Map;

/**
 * AI 调用日志与统计服务：为"跨课程 AI 统计"提供唯一数据面。
 *
 * <p>职责边界：
 * <ul>
 *   <li>写入——每次真实发起的大模型调用落一行 {@code ai_call_logs}（由 {@code AiCoreComponent} 调用）；</li>
 *   <li>聚合——按课程维度的管理端统计。</li>
 * </ul>
 *
 * <p>"调用归属"（userId / courseId / scene）不经本接口传递，而是由控制器用
 * {@code AiCallContext#run} 建立线程级作用域（见其类注释）。</p>
 *
 * <p>⚠️ <b>写入必须失败安全</b>：埋点异常绝不能影响 AI 主流程（否则"统计"会把"问答"搞挂）。
 */
public interface AiCallLogService {

    /**
     * 记录一次 AI 调用。
     *
     * <p>本方法自身捕获全部异常（只记 warn 日志），调用方无需 try/catch。</p>
     *
     * @param userId       调用者用户ID（可空）
     * @param courseId     归属课程ID（可空，表示未绑定课程）
     * @param scene        业务场景（见 V8 迁移的列注释）
     * @param provider     供应商名（未配置则为 null）
     * @param promptTokens 输入 token 估算
     * @param outputText   模型输出原文（用于估算 completion token；失败传 null）
     * @param durationMs   本次调用耗时(ms)
     * @param success      是否成功（降级为兜底文案按失败计）
     * @param errorMsg     失败原因（可空，超长自动截断）
     */
    void record(Long userId, Long courseId, String scene, String provider,
                long promptTokens, String outputText, long durationMs,
                boolean success, String errorMsg);

    /**
     * 记录一次 AI 调用并携带追溯ID。
     *
     * <p>默认实现回退到旧签名（traceId 丢失），保证既有实现/测试不被破坏；
     * 生产实现应覆写并把 traceId 落库。</p>
     */
    default void record(Long userId, Long courseId, String scene, String provider,
                        long promptTokens, String outputText, long durationMs,
                        boolean success, String errorMsg, String traceId) {
        record(userId, courseId, scene, provider, promptTokens, outputText, durationMs, success, errorMsg);
    }

    /**
     * 记录一次 AI 调用并携带追溯ID与实际模型名。
     *
     * <p>默认实现丢弃 model 回退到 10 参签名，保证既有实现不被破坏；
     * 生产实现覆写并落库。</p>
     */
    default void record(Long userId, Long courseId, String scene, String provider, String model,
                        long promptTokens, String outputText, long durationMs,
                        boolean success, String errorMsg, String traceId) {
        record(userId, courseId, scene, provider, promptTokens, outputText, durationMs,
                success, errorMsg, traceId);
    }

    /**
     * 记录一次 AI 调用并携带实际降级归因。
     * <p>默认实现丢弃降级字段，生产实现应覆写并落库（fallback_used/fallback_reason）。</p>
     */
    default void record(Long userId, Long courseId, String scene, String provider, String model,
                        long promptTokens, String outputText, long durationMs,
                        boolean success, String errorMsg, String traceId,
                        boolean fallbackUsed, String fallbackReason) {
        record(userId, courseId, scene, provider, model, promptTokens, outputText,
                durationMs, success, errorMsg, traceId);
    }

    /**
     * 记录一次 AI 调用并携带检索证据 trace（X-06-3）。
     * <p>默认实现丢弃检索字段，生产实现应覆写并落库（retrieval_mode/source_count/source_ids_json）。</p>
     */
    default void record(Long userId, Long courseId, String scene, String provider, String model,
                        long promptTokens, String outputText, long durationMs,
                        boolean success, String errorMsg, String traceId,
                        boolean fallbackUsed, String fallbackReason,
                        String retrievalMode, Integer sourceCount, String sourceIdsJson) {
        record(userId, courseId, scene, provider, model, promptTokens, outputText,
                durationMs, success, errorMsg, traceId, fallbackUsed, fallbackReason);
    }

    /**
     * 记录一次 AI 调用并携带 prompt 版本登记（X-06-1）。
     * <p>默认实现丢弃 prompt 字段，生产实现应覆写并落库（prompt_key/prompt_version）。</p>
     */
    default void record(Long userId, Long courseId, String scene, String provider, String model,
                        long promptTokens, String outputText, long durationMs,
                        boolean success, String errorMsg, String traceId,
                        boolean fallbackUsed, String fallbackReason,
                        String retrievalMode, Integer sourceCount, String sourceIdsJson,
                        String promptKey, String promptVersion) {
        record(userId, courseId, scene, provider, model, promptTokens, outputText,
                durationMs, success, errorMsg, traceId, fallbackUsed, fallbackReason,
                retrievalMode, sourceCount, sourceIdsJson);
    }

    /**
     * 管理端统计：最近 {@code days} 天的 AI 用量（按课程聚合 + 总览）。
     *
     * <p>返回结构：{@code rangeDays / since / until / note / totalCalls / totalTokens /
     * distinctCourses / unboundCalls / avgDurationMs / successRate / courses[]}。</p>
     *
     * @param days 统计天数（1–365，越界自动收敛）
     * @return 统计结果
     */
    Map<String, Object> statistics(int days);

    /**
     * 管理端统计（院系口径）：仅统计归属指定学院课程的调用。
     *
     * <p>未绑定课程（{@code course_id IS NULL}）的调用无学院归属，不计入院系视图；
     * 返回值中通过 {@code scopeNote} 明确声明该口径。</p>
     *
     * @param days 统计天数（1–365，越界自动收敛）
     * @param collegeId 学院ID；null 表示校级
     * @return 统计结果
     */
    Map<String, Object> statistics(int days, Long collegeId);

    /**
     * 按日聚合的 AI 用量统计（2026-11-07 P2 批次：补齐「按日维度」）。
     *
     * @param days 统计天数（1–365 越界收敛）
     * @return {rangeDays, since, until, collectionNote, days:[AiUsageByDayVO]}；
     *         没有调用的日期不出行，由前端按区间补零
     */
    Map<String, Object> statisticsByDay(int days);

    /** 院系口径的按日聚合：内连接 courses.college_id，未绑定课程的调用不计入。 */
    Map<String, Object> statisticsByDay(int days, Long collegeId);

    /**
     * 按能力（调用场景）聚合的 AI 用量统计（补齐「按能力维度」）。
     *
     * @return {rangeDays, since, until, collectionNote, scenes:[AiUsageBySceneVO]}
     */
    Map<String, Object> statisticsByScene(int days);

    /** 院系口径的按能力聚合：内连接 courses.college_id，未绑定课程的调用不计入。 */
    Map<String, Object> statisticsByScene(int days, Long collegeId);
}
