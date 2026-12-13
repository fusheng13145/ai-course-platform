package com.aicourse.assessment.infrastructure;

import com.aicourse.assessment.model.GradePolicy;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 成绩方案 Mapper
 */
@Mapper
public interface GradePolicyMapper extends BaseMapper<GradePolicy> {
}
