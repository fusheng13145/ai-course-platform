package com.aicourse.communication.infrastructure;

import com.aicourse.communication.model.DiscussionPost;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 讨论回复 Mapper
 */
@Mapper
public interface DiscussionPostMapper extends BaseMapper<DiscussionPost> {
}
