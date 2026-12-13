package com.aicourse.assessment.domain;

import com.aicourse.assessment.domain.GradeAggregationService;
import com.aicourse.assessment.domain.grade.GradeSyncComponent;
import com.aicourse.assessment.model.GradeSyncResultVO;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 过程性成绩自动汇总服务实现（P0-7）。
 *
 * <p>只做委托：聚合口径与写库语义都在 {@link GradeSyncComponent} 里，
 * 本类负责把组件暴露到 service 接口层，供控制器与领域服务调用。</p>
 */
@Service
public class GradeAggregationServiceImpl implements GradeAggregationService {

    private final GradeSyncComponent gradeSyncComponent;

    public GradeAggregationServiceImpl(GradeSyncComponent gradeSyncComponent) {
        this.gradeSyncComponent = gradeSyncComponent;
    }

    @Override
    public GradeSyncResultVO syncStudentCourse(Long studentId, Long courseId) {
        return gradeSyncComponent.syncStudentCourse(studentId, courseId);
    }

    @Override
    public Map<String, Object> syncCourse(Long courseId) {
        return gradeSyncComponent.syncCourse(courseId);
    }
}
