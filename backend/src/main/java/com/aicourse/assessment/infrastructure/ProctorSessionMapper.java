package com.aicourse.assessment.infrastructure;

import com.aicourse.assessment.model.ProctorSession;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 监考会话 Mapper
 */
@Mapper
public interface ProctorSessionMapper extends BaseMapper<ProctorSession> {
}
