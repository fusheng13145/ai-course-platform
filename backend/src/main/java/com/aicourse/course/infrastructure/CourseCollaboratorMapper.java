package com.aicourse.course.infrastructure;

import com.aicourse.course.model.CourseCollaborator;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 课程协作者 Mapper（V80 / SC-09）。
 */
@Mapper
public interface CourseCollaboratorMapper extends BaseMapper<CourseCollaborator> {
}