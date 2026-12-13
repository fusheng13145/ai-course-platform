package com.aicourse.communication.infrastructure;

import com.aicourse.communication.model.DiscussionTopic;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 讨论话题 Mapper
 */
@Mapper
public interface DiscussionTopicMapper extends BaseMapper<DiscussionTopic> {
}
