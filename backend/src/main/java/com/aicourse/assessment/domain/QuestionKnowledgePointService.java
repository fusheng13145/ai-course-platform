package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionKnowledgePoint;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/** 题目 ↔ 知识点显式绑定服务。 */
public interface QuestionKnowledgePointService extends IService<QuestionKnowledgePoint> {

    /** 按绑定顺序返回某题显式绑定的知识点ID。 */
    List<Long> knowledgePointIdsOf(Long questionId);

    /** 按绑定顺序返回某知识点显式绑定的题目ID。 */
    List<Long> questionIdsOf(Long knowledgePointId);

    /**
     * 创建题目后按名称 JSON 列做一次“同课程规范化名称唯一精确匹配”的自动绑定。
     *
     * <p>只补不删：更新题目时不调用，避免冲掉教师显式绑定；重名或近义名称不猜。</p>
     *
     * @return 新增绑定条数
     */
    int syncByExactNames(Question question, Long createdBy);
}
