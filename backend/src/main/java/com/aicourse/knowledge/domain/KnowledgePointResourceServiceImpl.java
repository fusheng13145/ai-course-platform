package com.aicourse.knowledge.domain;

import com.aicourse.knowledge.model.KnowledgePointResource;
import com.aicourse.knowledge.infrastructure.KnowledgePointResourceMapper;
import com.aicourse.knowledge.domain.KnowledgePointResourceService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

import java.util.List;

/** 知识点资源挂接服务实现。 */
@Service
public class KnowledgePointResourceServiceImpl
        extends ServiceImpl<KnowledgePointResourceMapper, KnowledgePointResource>
        implements KnowledgePointResourceService {

    @Override
    public List<Long> resourceIdsOf(Long knowledgePointId) {
        if (knowledgePointId == null) {
            return List.of();
        }
        return list(new LambdaQueryWrapper<KnowledgePointResource>()
                .eq(KnowledgePointResource::getKnowledgePointId, knowledgePointId)
                .orderByAsc(KnowledgePointResource::getId))
                .stream()
                .map(KnowledgePointResource::getResourceId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
    }
}
