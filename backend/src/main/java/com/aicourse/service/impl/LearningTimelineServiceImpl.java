package com.aicourse.service.impl;

import com.aicourse.service.LearningTimelineService;
import com.aicourse.service.component.learning.LearningTimelineComponent;
import com.aicourse.vo.LearningTimelineVO;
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
