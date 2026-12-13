package com.aicourse.assessment.infrastructure;

import com.aicourse.assessment.model.ExamQuestion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * ExamQuestion 数据访问 Mapper 接口
 * 继承自 MyBatis-Plus 的 {@code BaseMapper}，提供该实体的基础 CRUD 操作，未定义额外自定义方法。
 */
@Mapper
public interface ExamQuestionMapper extends BaseMapper<ExamQuestion> {
}
