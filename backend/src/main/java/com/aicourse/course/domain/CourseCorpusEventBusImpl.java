package com.aicourse.course.domain;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 课程语料事件总线实现（D-02）。
 *
 * <p>默认在事务提交后写入 Redis Stream；未配置事务时立即写入；Redis 不可用或模式为
 * {@code local} 时回退到进程内 {@link CourseCorpusChangedEvent}（由
 * {@link CourseCorpusSyncListener} 兜底），保证单机功能不因中间件故障被阻断。</p>
 */
@Slf4j
@Component
public class CourseCorpusEventBusImpl implements CourseCorpusEventBus {

    private final ApplicationEventPublisher fallbackPublisher;
    private final CourseCorpusStreamTransport transport;
    private final String mode;

    public CourseCorpusEventBusImpl(ApplicationEventPublisher fallbackPublisher,
                                    CourseCorpusStreamTransport transport,
                                    @Value("${events.course-corpus.mode:redis}") String mode) {
        this.fallbackPublisher = fallbackPublisher;
        this.transport = transport;
        this.mode = mode == null ? "redis" : mode.trim();
    }

    @Override
    public void publish(Long courseId, String trigger) {
        if (courseId == null) {
            return;
        }
        if (!"redis".equalsIgnoreCase(mode)) {
            fallbackPublisher.publishEvent(new CourseCorpusChangedEvent(courseId, trigger));
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send(courseId, trigger);
                }
            });
        } else {
            send(courseId, trigger);
        }
    }

    private void send(Long courseId, String trigger) {
        try {
            if (transport.publish(courseId, trigger)) {
                return;
            }
        } catch (RuntimeException e) {
            log.warn("[event-mq] 投递异常，回退本地事件: courseId={}, error={}", courseId, e.getMessage());
        }
        fallbackPublisher.publishEvent(new CourseCorpusChangedEvent(courseId, trigger));
    }
}