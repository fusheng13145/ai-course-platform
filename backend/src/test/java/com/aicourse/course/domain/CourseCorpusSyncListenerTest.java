package com.aicourse.course.domain;

import com.aicourse.storage.domain.ResourceLifecycleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 课程语料提交后监听器：只负责调用重建，异常不能反向打断已提交的业务。 */
class CourseCorpusSyncListenerTest {

    private final ResourceLifecycleService lifecycleService = mock(ResourceLifecycleService.class);
    private final CourseCorpusSyncListener listener = new CourseCorpusSyncListener(lifecycleService);

    @Test
    @DisplayName("有课程 ID 时调用 reconcile")
    void onEvent_reconcilesCourse() {
        when(lifecycleService.reconcile(10L)).thenReturn(Map.of("ragSync", "ENGINE"));
        listener.onCourseCorpusChanged(new CourseCorpusChangedEvent(10L, "CHAPTER_UPDATE"));
        verify(lifecycleService).reconcile(10L);
    }

    @Test
    @DisplayName("空课程 ID 直接忽略；同步异常被吞掉，不反向报错")
    void onEvent_ignoresNullAndSwallowsFailure() {
        listener.onCourseCorpusChanged(new CourseCorpusChangedEvent(null, "MODERATION_HIDE"));
        verifyNoInteractions(lifecycleService);

        when(lifecycleService.reconcile(10L)).thenThrow(new IllegalStateException("engine down"));
        listener.onCourseCorpusChanged(new CourseCorpusChangedEvent(10L, "MODERATION_HIDE"));
        verify(lifecycleService).reconcile(10L);
    }
}
