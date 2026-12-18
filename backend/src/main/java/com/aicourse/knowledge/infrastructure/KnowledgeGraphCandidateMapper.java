package com.aicourse.knowledge.infrastructure;

import com.aicourse.knowledge.model.KnowledgeGraphCandidate;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface KnowledgeGraphCandidateMapper extends BaseMapper<KnowledgeGraphCandidate> {
}