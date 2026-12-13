package com.aicourse.enrollment.infrastructure;

import com.aicourse.enrollment.model.TeachingClass;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * TeachingClass 数据访问 Mapper 接口
 */
@Mapper
public interface TeachingClassMapper extends BaseMapper<TeachingClass> {
}
