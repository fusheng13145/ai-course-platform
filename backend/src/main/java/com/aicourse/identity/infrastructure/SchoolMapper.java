package com.aicourse.identity.infrastructure;

import com.aicourse.identity.model.School;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * School 数据访问 Mapper 接口
 */
@Mapper
public interface SchoolMapper extends BaseMapper<School> {
}
