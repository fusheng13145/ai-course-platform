package com.aicourse.assessment.infrastructure;

import com.aicourse.assessment.model.QuestionKnowledgePoint;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 题目知识点显式绑定 Mapper。 */
@Mapper
public interface QuestionKnowledgePointMapper extends BaseMapper<QuestionKnowledgePoint> {
}
