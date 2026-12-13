package com.aicourse.assessment.domain;

import com.aicourse.assessment.domain.grade.GradeSyncComponent;
import com.aicourse.assessment.model.GradeSyncResultVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 过程性成绩自动汇总服务实现测试（P0-7）。
 *
 * <p>服务层只做委托：验证它把调用原样转给组件，并把组件结果透出给控制器。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("成绩汇总服务实现")
class GradeAggregationServiceImplTest {

    @Mock
    private GradeSyncComponent gradeSyncComponent;

    @InjectMocks
    private GradeAggregationServiceImpl service;

    @Test
    @DisplayName("重算单个学生：委托组件并透出结果")
    void delegatesStudentSync() {
        GradeSyncResultVO expected = new GradeSyncResultVO(2, 1, List.of("usual"), List.of("提示"));
        when(gradeSyncComponent.syncStudentCourse(45L, 4178L)).thenReturn(expected);

        GradeSyncResultVO actual = service.syncStudentCourse(45L, 4178L);

        assertThat(actual.getSyncedDimensions()).isEqualTo(2);
        assertThat(actual.getClearedDimensions()).isEqualTo(1);
        assertThat(actual.getManualDimensions()).containsExactly("usual");
        verify(gradeSyncComponent).syncStudentCourse(45L, 4178L);
    }

    @Test
    @DisplayName("重算全班：委托组件并透出统计")
    void delegatesCourseSync() {
        Map<String, Object> expected = Map.of("students", 5, "syncedDimensions", 10);
        when(gradeSyncComponent.syncCourse(4178L)).thenReturn(expected);

        assertThat(service.syncCourse(4178L)).containsEntry("students", 5);
        verify(gradeSyncComponent).syncCourse(4178L);
    }
}
