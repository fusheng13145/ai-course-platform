package com.aicourse.learning.domain;

import com.aicourse.learning.model.LearningTimelineVO;

import java.time.LocalDate;

/** 学习轨迹时间线（L1-10）：学生按课程 + 日期回看，导出复用同一读数。 */
public interface LearningTimelineService {

    LearningTimelineVO timeline(Long userId, Long courseId, LocalDate date);
}
