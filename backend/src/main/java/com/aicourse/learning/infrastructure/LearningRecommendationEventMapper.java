package com.aicourse.learning.infrastructure;

import com.aicourse.learning.model.LearningRecommendationEvent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 推荐动作事件 Mapper（X-04）。 */
@Mapper
public interface LearningRecommendationEventMapper extends BaseMapper<LearningRecommendationEvent> {
}