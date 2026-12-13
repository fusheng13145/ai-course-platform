package com.aicourse.learning.domain;

import com.aicourse.learning.domain.LearningTimelineService;
import com.aicourse.learning.domain.LearningTimelineComponent;
import com.aicourse.learning.model.LearningTimelineVO;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/** 学习轨迹服务实现：控制器只依赖本接口，归并细节留在 component 层。 */
@Service
public class LearningTimelineServiceImpl implements LearningTimelineService {

    private final LearningTimelineComponent timelineComponent;

    public LearningTimelineServiceImpl(LearningTimelineComponent timelineComponent) {
        this.timelineComponent = timelineComponent;
    }

    @Override
    public LearningTimelineVO timeline(Long userId, Long courseId, LocalDate date) {
        return timelineComponent.timeline(userId, courseId, date);
    }
}
