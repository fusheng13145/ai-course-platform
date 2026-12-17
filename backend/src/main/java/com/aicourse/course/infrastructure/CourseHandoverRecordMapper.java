package com.aicourse.course.infrastructure;

import com.aicourse.course.model.CourseHandoverRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 课程负责人移交流水 Mapper（V80 / SC-09）。
 */
@Mapper
public interface CourseHandoverRecordMapper extends BaseMapper<CourseHandoverRecord> {
}