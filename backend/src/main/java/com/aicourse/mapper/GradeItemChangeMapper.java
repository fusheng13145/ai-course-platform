package com.aicourse.mapper;

import com.aicourse.entity.GradeItemChange;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 成绩手动调整留痕 Mapper（仅追加与按课程读取）。
 */
@Mapper
public interface GradeItemChangeMapper extends BaseMapper<GradeItemChange> {
}
