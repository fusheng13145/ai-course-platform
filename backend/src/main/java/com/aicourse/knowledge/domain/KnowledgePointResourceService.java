package com.aicourse.knowledge.domain;

import com.aicourse.knowledge.model.KnowledgePointResource;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/** 知识点 ↔ 课程资源显式挂接服务。 */
public interface KnowledgePointResourceService extends IService<KnowledgePointResource> {

    /** 按绑定顺序返回某知识点挂接的资源ID。 */
    List<Long> resourceIdsOf(Long knowledgePointId);
}
