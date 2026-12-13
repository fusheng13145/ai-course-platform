package com.aicourse.course.infrastructure;

import com.aicourse.course.model.Semester;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 学期注册表 Mapper
 */
@Mapper
public interface SemesterMapper extends BaseMapper<Semester> {
}
