package com.aicourse.communication.domain;

/**
 * 事务提交后扇出的执行上下文。
 *
 * <p>公告扇出在 {@code afterCommit} 中执行，但 Spring 此时仍保留事务同步器；
 * 下游“提交后再推送”的注册不会再被触发。用线程标记明确告知通知服务：
 * 当前已经是提交后阶段，应直接推送实时帧，而不是再注册一次 afterCommit。</p>
 */
public final class RealtimePushPhase {

    private static final ThreadLocal<Boolean> AFTER_COMMIT = ThreadLocal.withInitial(() -> false);

    private RealtimePushPhase() {
    }

    /** 在已知事务已提交的回调中执行扇出，允许下游同步推送。 */
    public static void runAfterCommit(Runnable action) {
        boolean previous = AFTER_COMMIT.get();
        AFTER_COMMIT.set(true);
        try {
            action.run();
        } finally {
            AFTER_COMMIT.set(previous);
        }
    }

    public static boolean isAfterCommit() {
        return Boolean.TRUE.equals(AFTER_COMMIT.get());
    }
}
