package com.aicourse.assessment.infrastructure;

import com.aicourse.assessment.model.ProctorEvent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 监考风险事件 Mapper
 */
@Mapper
public interface ProctorEventMapper extends BaseMapper<ProctorEvent> {
}
