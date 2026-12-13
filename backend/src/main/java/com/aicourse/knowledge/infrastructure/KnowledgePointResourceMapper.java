package com.aicourse.knowledge.infrastructure;

import com.aicourse.knowledge.model.KnowledgePointResource;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 知识点资源挂接 Mapper。 */
@Mapper
public interface KnowledgePointResourceMapper extends BaseMapper<KnowledgePointResource> {
}
