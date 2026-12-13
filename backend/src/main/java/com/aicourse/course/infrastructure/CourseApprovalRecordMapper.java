package com.aicourse.course.infrastructure;

import com.aicourse.course.model.CourseApprovalRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 课程审批流水 Mapper。
 */
@Mapper
public interface CourseApprovalRecordMapper extends BaseMapper<CourseApprovalRecord> {
}
