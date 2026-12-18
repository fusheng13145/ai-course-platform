package com.aicourse.ai.model;

import com.aicourse.ai.domain.AiCoreComponent;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 当前线程的"AI 调用归属上下文"。
 *
 * <p><b>为什么需要它：</b>真正发起大模型调用的位置是 {@link com.aicourse.ai.domain.AiCoreComponent}（token 估算、供应商、
 * 耗时都在那里才拿得到），而调用者身份（userId）、归属课程（courseId）与业务场景（scene）只在
 * 控制器入口处才知道。两者之间隔着若干层服务调用，若逐层透传参数会把 AI 服务签名全部污染，
 * 故用<b>显式作用域</b>（{@link #run}）把入口信息带到执行点。</p>
 *
 * <p>⚠️ 两条使用纪律（写进手册 §19 相邻条）：
 * <ol>
 *   <li>只允许通过 {@link #run} 成对设置/清理，且清理必须在 {@code finally} 里——
 *       否则线程池复用会把上一个请求的归属串到下一个请求（污染统计，比不记更糟）；</li>
 *   <li>该上下文是 {@link ThreadLocal}，<b>跨线程即失效</b>：本控制器的 AI 端点以
 *       {@code Callable} 在 MVC 异步线程上执行，作用域必须设在 {@code Callable} 内部；
 *       流式（SSE）路径的实际调用发生在订阅线程上，须在作用域内用 {@link #capture()}
 *       捕获 {@link Snapshot} 随 Flux 闭包携带，终止回调才能拿到归属。</li>
 * </ol>
 */
public final class AiCallContext {

    private static final ThreadLocal<AiCallContext> HOLDER = new ThreadLocal<>();

    private final Long userId;
    private final Long courseId;
    private final String scene;
    private final String traceId;
    /** 本次生成所依据的检索证据（X-06-3）：检索模式、来源数与来源 ID JSON；非检索场景为空。 */
    private String retrievalMode;
    private Integer sourceCount;
    private String sourceIdsJson;
    /** prompt 版本登记（X-06-1）：未显式挂接时由调用方 type 反查登记表。 */
    private String promptKey;
    private String promptVersion;

    private AiCallContext(Long userId, Long courseId, String scene, String traceId) {
        this.userId = userId;
        this.courseId = courseId;
        this.scene = scene;
        this.traceId = traceId;
    }

    /** 生成一次 AI 交互的追溯ID（32 位十六进制，无连字符）。 */
    private static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 调用归属的不可变快照：供流式（SSE）路径在作用域内捕获后，随 Flux 闭包跨线程携带。
     *
     * <p>流式订阅发生在 Reactor 线程上，{@link ThreadLocal} 作用域跨线程即失效；
     * 快照把「归属三元组 + traceId」从 Tomcat 线程显式搬运到流终止回调，是流式调用落库的唯一归属来源。</p>
     */
    public record Snapshot(Long userId, Long courseId, String scene, String traceId,
                           String retrievalMode, Integer sourceCount, String sourceIdsJson,
                           String promptKey, String promptVersion) {
        /** 兼容旧测试/旧调用方的三参构造：traceId 缺失时按 null 处理。 */
        public Snapshot(Long userId, Long courseId, String scene) {
            this(userId, courseId, scene, null, null, null, null, null, null);
        }

        /** 兼容旧调用方的四参构造：无检索证据与 prompt 版本。 */
        public Snapshot(Long userId, Long courseId, String scene, String traceId) {
            this(userId, courseId, scene, traceId, null, null, null, null, null);
        }

        /** 兼容 V87 时期的七参构造：无 prompt 版本。 */
        public Snapshot(Long userId, Long courseId, String scene, String traceId,
                        String retrievalMode, Integer sourceCount, String sourceIdsJson) {
            this(userId, courseId, scene, traceId, retrievalMode, sourceCount, sourceIdsJson, null, null);
        }
    }

    /**
     * 捕获当前线程作用域的不可变快照；未处于作用域内返回 {@code null}（流式路径据此跳过落库，
     * 与同步路径"宁可少记、不记错归属"的口径一致）。
     */
    public static Snapshot capture() {
        AiCallContext ctx = HOLDER.get();
        return ctx == null ? null : new Snapshot(ctx.userId, ctx.courseId, ctx.scene, ctx.traceId,
                ctx.retrievalMode, ctx.sourceCount, ctx.sourceIdsJson, ctx.promptKey, ctx.promptVersion);
    }

    /**
     * 挂接本次调用命中的 prompt 版本登记（X-06-1）。未显式挂接时由 {@code AiCoreComponent}
     * 按调用方 type 反查登记表；流式路径需在 {@link #capture()} 之前调用。
     */
    public static void attachPrompt(String promptKey, String promptVersion) {
        AiCallContext ctx = HOLDER.get();
        if (ctx == null) {
            return;
        }
        ctx.promptKey = promptKey;
        ctx.promptVersion = promptVersion;
    }

    /**
     * 把本轮生成的检索证据挂到当前线程的调用归属上，供 {@code AiCoreComponent} 落 {@code ai_call_logs}。
     * <p>仅影响当前线程内后续的 LLM 调用；未处于 {@link #run} 作用域时静默跳过。流式路径在
     * {@link #capture()} 之前调用即可随快照跨线程带到终止回调。</p>
     *
     * @param mode      检索模式：ENGINE / LOCAL / NONE
     * @param sourceIds 来源 ID 列表（可为空；空列表表示无来源）
     */
    public static void attachEvidence(String mode, java.util.List<String> sourceIds) {
        AiCallContext ctx = HOLDER.get();
        if (ctx == null) {
            return;
        }
        ctx.retrievalMode = mode;
        ctx.sourceCount = sourceIds == null ? 0 : sourceIds.size();
        ctx.sourceIdsJson = sourceIdsToJson(sourceIds);
    }

    private static String sourceIdsToJson(java.util.List<String> sourceIds) {
        if (sourceIds == null || sourceIds.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        int written = 0;
        for (String raw : sourceIds) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String escaped = raw.trim().replace("\\", "\\\\").replace("\"", "\\\"");
            int extra = escaped.length() + (written == 0 ? 2 : 3);
            if (written >= 20 || sb.length() + extra > 1000) {
                break;
            }
            if (written > 0) {
                sb.append(',');
            }
            sb.append('"').append(escaped).append('"');
            written++;
        }
        sb.append(']');
        return sb.toString();
    }

    /** 设置当前线程的调用归属（由 {@link #run} 调用，业务代码不要直接调用）。 */
    public static void set(Long userId, Long courseId, String scene) {
        set(userId, courseId, scene, newTraceId());
    }

    /** 设置当前线程的调用归属并显式指定 traceId（测试/跨线程恢复用）。 */
    public static void set(Long userId, Long courseId, String scene, String traceId) {
        HOLDER.set(new AiCallContext(userId, courseId, scene, traceId));
    }

    /**
     * 在"AI 调用归属"作用域内执行一段逻辑：进入时设置，退出时（含异常路径）清理。
     *
     * <p>控制器入口统一用它包裹会触发大模型调用的那段代码，例如：</p>
     * <pre>{@code
     * return () -> AiCallContext.run(userId, cid, "QA_ASK", () -> { ... 原有逻辑 ... });
     * }</pre>
     *
     * <p>⚠️ 只允许这一种用法——不要自己 {@code set} 之后忘记 {@code clear}（见类注释第 1 条纪律）。</p>
     *
     * @param userId   调用者用户ID（可空）
     * @param courseId 归属课程ID（可空 = 未绑定课程）
     * @param scene    业务场景
     * @param body     产生 AI 调用的业务逻辑
     * @return {@code body} 的返回值
     */
    public static <T> T run(Long userId, Long courseId, String scene, Supplier<T> body) {
        set(userId, courseId, scene);
        try {
            return body.get();
        } finally {
            // 必须在 finally 清理：线程池复用会把归属串到下一个请求
            clear();
        }
    }

    /** 读取当前线程的调用归属；未处于作用域内返回 {@code null}（此时不落库）。 */
    public static AiCallContext get() {
        return HOLDER.get();
    }

    /** 清理当前线程的调用归属。 */
    public static void clear() {
        HOLDER.remove();
    }

    public Long getUserId() {
        return userId;
    }

    public Long getCourseId() {
        return courseId;
    }

    public String getScene() {
        return scene;
    }

    public String getTraceId() {
        return traceId;
    }

    /** 当前线程的 traceId；未处于作用域内返回 {@code null}。 */
    public static String currentTraceId() {
        AiCallContext ctx = HOLDER.get();
        return ctx == null ? null : ctx.traceId;
    }

    public String getRetrievalMode() {
        return retrievalMode;
    }

    public Integer getSourceCount() {
        return sourceCount;
    }

    public String getSourceIdsJson() {
        return sourceIdsJson;
    }

    public String getPromptKey() {
        return promptKey;
    }

    public String getPromptVersion() {
        return promptVersion;
    }
}
