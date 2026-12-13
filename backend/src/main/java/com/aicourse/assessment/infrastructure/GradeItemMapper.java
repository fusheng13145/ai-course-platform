package com.aicourse.assessment.infrastructure;

import com.aicourse.assessment.model.GradeItem;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 成绩明细项 Mapper
 */
@Mapper
public interface GradeItemMapper extends BaseMapper<GradeItem> {
}
