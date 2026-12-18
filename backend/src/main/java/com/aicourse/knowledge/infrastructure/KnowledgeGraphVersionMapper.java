package com.aicourse.knowledge.infrastructure;

import com.aicourse.knowledge.model.KnowledgeGraphVersion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface KnowledgeGraphVersionMapper extends BaseMapper<KnowledgeGraphVersion> {
}