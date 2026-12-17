package com.aicourse.course.domain;

import com.aicourse.storage.domain.ResourceLifecycleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("D-02 课程语料事件流消费者")
class CourseCorpusStreamConsumerTest {

    private final CourseCorpusStreamTransport transport = mock(CourseCorpusStreamTransport.class);
    private final ResourceLifecycleService lifecycle = mock(ResourceLifecycleService.class);

    @Test
    @DisplayName("成功处理后 ack")
    void acksAfterReconcile() {
        when(transport.poll()).thenReturn(List.of(new CourseCorpusStreamTransport.Message("1-0", 4178L, "chapter")));
        when(lifecycle.reconcile(4178L)).thenReturn(Map.of("ragSync", "OK", "stale", 0));
        new CourseCorpusStreamConsumer(transport, lifecycle, true).pollOnce();
        verify(lifecycle).reconcile(4178L);
        verify(transport).ack("1-0");
    }

    @Test
    @DisplayName("处理失败保留消息不 ack，等待重试")
    void keepsMessageOnFailure() {
        when(transport.poll()).thenReturn(List.of(new CourseCorpusStreamTransport.Message("2-0", 4178L, "res")));
        when(lifecycle.reconcile(anyLong())).thenThrow(new RuntimeException("engine down"));
        new CourseCorpusStreamConsumer(transport, lifecycle, true).pollOnce();
        verify(transport, never()).ack("2-0");
    }

    @Test
    @DisplayName("关闭开关时不拉取")
    void disabledSkipsPoll() {
        new CourseCorpusStreamConsumer(transport, lifecycle, false).pollOnce();
        verify(transport, never()).poll();
    }
}