package com.aicourse.course.domain.chapter;

import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 历史完成态回填协作者单测（V47）。
 * 三条回填语句（task_completions / learning_records / submissions）都要被调用，
 * 且单条失败不得拖垮其余两条。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LegacyCompletionBackfillComponentTest {

    @Mock private ChapterItemProgressMapper progressMapper;
    @InjectMocks private LegacyCompletionBackfillComponent component;

    @Test
    @DisplayName("三个来源都回填，行数求和")
    void backfill_allSources() {
        when(progressMapper.backfillFromTaskCompletions(anyLong())).thenReturn(3);
        when(progressMapper.backfillFromLearningRecords(anyLong())).thenReturn(5);
        when(progressMapper.backfillFromSubmissions(anyLong())).thenReturn(7);

        assertEquals(15, component.backfillForCourse(1L));

        verify(progressMapper).backfillFromTaskCompletions(1L);
        verify(progressMapper).backfillFromLearningRecords(1L);
        verify(progressMapper).backfillFromSubmissions(1L);
    }

    @Test
    @DisplayName("单条回填失败不影响其余来源（失败只记日志）")
    void backfill_oneSourceFails() {
        when(progressMapper.backfillFromTaskCompletions(anyLong()))
                .thenThrow(new IllegalStateException("db down"));
        when(progressMapper.backfillFromLearningRecords(anyLong())).thenReturn(2);
        when(progressMapper.backfillFromSubmissions(anyLong())).thenReturn(4);

        assertEquals(6, component.backfillForCourse(1L));

        verify(progressMapper).backfillFromLearningRecords(1L);
        verify(progressMapper).backfillFromSubmissions(1L);
    }

    @Test
    @DisplayName("课程ID为空时不查库")
    void backfill_nullCourse() {
        assertEquals(0, component.backfillForCourse(null));
        verify(progressMapper, never()).backfillFromTaskCompletions(anyLong());
    }
}
