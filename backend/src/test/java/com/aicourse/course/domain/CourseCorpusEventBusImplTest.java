package com.aicourse.course.domain;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("D-02 课程语料事件总线")
class CourseCorpusEventBusImplTest {

    private final ApplicationEventPublisher fallback = mock(ApplicationEventPublisher.class);
    private final CourseCorpusStreamTransport transport = mock(CourseCorpusStreamTransport.class);

    @AfterEach
    void clearTx() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("redis 模式优先写入 Stream，成功后不走本地事件")
    void redisModeUsesTransport() {
        when(transport.publish(7L, "chapter")).thenReturn(true);
        new CourseCorpusEventBusImpl(fallback, transport, "redis").publish(7L, "chapter");
        verify(transport).publish(7L, "chapter");
        verify(fallback, never()).publishEvent(any());
    }

    @Test
    @DisplayName("传输不可用时回退本地 ApplicationEvent")
    void transportUnavailableFallsBack() {
        when(transport.publish(7L, "chapter")).thenReturn(false);
        new CourseCorpusEventBusImpl(fallback, transport, "redis").publish(7L, "chapter");
        verify(fallback).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("local 模式不触碰 Stream")
    void localModeSkipsTransport() {
        new CourseCorpusEventBusImpl(fallback, transport, "local").publish(7L, "chapter");
        verify(transport, never()).publish(anyLong(), anyString());
        verify(fallback).publishEvent(any(CourseCorpusChangedEvent.class));
    }

    @Test
    @DisplayName("事务内延迟到 afterCommit 才写入 Stream")
    void defersUntilAfterCommit() {
        when(transport.publish(7L, "chapter")).thenReturn(true);
        TransactionSynchronizationManager.initSynchronization();
        new CourseCorpusEventBusImpl(fallback, transport, "redis").publish(7L, "chapter");
        verify(transport, never()).publish(anyLong(), anyString());
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        for (TransactionSynchronization sync : syncs) {
            sync.afterCommit();
        }
        verify(transport).publish(7L, "chapter");
    }

    @Test
    @DisplayName("Redis 模板不可用时传输层返回 false")
    void redisAbsentReturnsFalse() {
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<org.springframework.data.redis.core.StringRedisTemplate> provider =
                mock(org.springframework.beans.factory.ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        RedisCourseCorpusStreamTransport transport = new RedisCourseCorpusStreamTransport(provider, "k", "g", "c");
        org.assertj.core.api.Assertions.assertThat(transport.publish(7L, "chapter")).isFalse();
    }
}