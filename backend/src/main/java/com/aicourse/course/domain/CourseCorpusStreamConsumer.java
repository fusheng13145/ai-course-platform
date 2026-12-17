package com.aicourse.course.domain;

import com.aicourse.storage.domain.ResourceLifecycleService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 课程语料事件流消费者（D-02）：消费 Redis Stream，成功处理后再 ack。
 */
@Slf4j
@Component
public class CourseCorpusStreamConsumer {

    private final CourseCorpusStreamTransport transport;
    private final ResourceLifecycleService resourceLifecycleService;
    private final boolean enabled;

    public CourseCorpusStreamConsumer(CourseCorpusStreamTransport transport,
                                      ResourceLifecycleService resourceLifecycleService,
                                      @Value("${events.course-corpus.consumer-enabled:true}") boolean enabled) {
        this.transport = transport;
        this.resourceLifecycleService = resourceLifecycleService;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${events.course-corpus.poll-ms:2000}")
    public void pollOnce() {
        if (!enabled) {
            return;
        }
        List<CourseCorpusStreamTransport.Message> messages;
        try {
            messages = transport.poll();
        } catch (RuntimeException e) {
            log.debug("[event-mq] 拉取失败: {}", e.getMessage());
            return;
        }
        for (CourseCorpusStreamTransport.Message message : messages) {
            try {
                Map<String, Object> result = resourceLifecycleService.reconcile(message.courseId());
                log.info("课程语料流事件处理: courseId={}, trigger={}, ragSync={}, stale={}",
                        message.courseId(), message.trigger(), result.get("ragSync"), result.get("stale"));
                transport.ack(message.recordId());
            } catch (RuntimeException e) {
                log.warn("课程语料流事件处理失败，保留待重试: courseId={}, recordId={}, error={}",
                        message.courseId(), message.recordId(), e.getMessage());
            }
        }
    }
}