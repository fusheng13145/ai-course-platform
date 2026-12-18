package com.aicourse.ai.infrastructure;

import com.aicourse.ai.model.AiHintLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 分层提示使用日志 Mapper（X-05）。 */
@Mapper
public interface AiHintLogMapper extends BaseMapper<AiHintLog> {
}