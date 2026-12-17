package com.aicourse.course.domain;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Redis Streams 实现（D-02）：课程语料事件不再依赖单进程内存，多实例共享同一消费组。
 */
@Slf4j
@Component
public class RedisCourseCorpusStreamTransport implements CourseCorpusStreamTransport {

    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final String streamKey;
    private final String group;
    private final String consumerName;

    public RedisCourseCorpusStreamTransport(
            ObjectProvider<StringRedisTemplate> redisProvider,
            @Value("${events.course-corpus.stream-key:aicourse:events:course-corpus}") String streamKey,
            @Value("${events.course-corpus.group:aicourse-corpus-sync}") String group,
            @Value("${events.course-corpus.consumer:${random.value:consumer}}") String consumerName) {
        this.redisProvider = redisProvider;
        this.streamKey = streamKey;
        this.group = group;
        this.consumerName = consumerName;
    }

    @Override
    public boolean publish(Long courseId, String trigger) {
        if (courseId == null) {
            return true;
        }
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return false;
        }
        try {
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("eventType", "COURSE_CORPUS_CHANGED");
            fields.put("courseId", String.valueOf(courseId));
            fields.put("trigger", trigger == null ? "" : trigger);
            redis.opsForStream().add(streamKey, fields);
            return true;
        } catch (RuntimeException e) {
            log.warn("[event-mq] Redis Stream 写入失败，回退本地事件: courseId={}, error={}", courseId, e.getMessage());
            return false;
        }
    }

    @Override
    public List<Message> poll() {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null) {
            return List.of();
        }
        try {
            ensureGroup(redis);
            List<MapRecord<String, Object, Object>> records = redis.opsForStream().read(
                    Consumer.from(group, consumerName),
                    StreamReadOptions.empty().count(20),
                    StreamOffset.create(streamKey, ReadOffset.lastConsumed()));
            if (records == null || records.isEmpty()) {
                return List.of();
            }
            List<Message> messages = new ArrayList<>();
            for (MapRecord<String, Object, Object> record : records) {
                Long courseId = parseLong(record.getValue().get("courseId"));
                if (courseId == null) {
                    ack(record.getId().getValue());
                    continue;
                }
                Object trigger = record.getValue().get("trigger");
                messages.add(new Message(record.getId().getValue(), courseId, trigger == null ? "" : String.valueOf(trigger)));
            }
            return messages;
        } catch (RuntimeException e) {
            log.debug("[event-mq] Redis Stream 拉取跳过: {}", e.getMessage());
            return List.of();
        }
    }

    @Override
    public void ack(String recordId) {
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        if (redis == null || recordId == null) {
            return;
        }
        try {
            redis.opsForStream().acknowledge(streamKey, group, recordId);
        } catch (RuntimeException e) {
            log.warn("[event-mq] Redis Stream ack 失败: recordId={}, error={}", recordId, e.getMessage());
        }
    }

    private void ensureGroup(StringRedisTemplate redis) {
        if (!Boolean.TRUE.equals(redis.hasKey(streamKey))) {
            return;
        }
        try {
            redis.opsForStream().createGroup(streamKey, ReadOffset.from("0"), group);
        } catch (RuntimeException e) {
            // BUSYGROUP：消费组已存在；其他异常交由读取阶段处理
            log.debug("[event-mq] 创建消费组跳过 stream={} group={}: {}", streamKey, group, e.getMessage());
        }
    }

    private static Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            log.debug("[event-mq] recordId 非数字，忽略: {}", value);
            return null;
        }
    }
}