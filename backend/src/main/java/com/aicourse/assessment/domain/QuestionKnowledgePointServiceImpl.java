package com.aicourse.assessment.domain;

import com.aicourse.knowledge.domain.KnowledgePointNameUtils;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionKnowledgePoint;
import com.aicourse.knowledge.infrastructure.KnowledgePointMapper;
import com.aicourse.assessment.infrastructure.QuestionKnowledgePointMapper;
import com.aicourse.assessment.domain.QuestionKnowledgePointService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 题目 ↔ 知识点显式绑定服务实现。 */
@Service
public class QuestionKnowledgePointServiceImpl
        extends ServiceImpl<QuestionKnowledgePointMapper, QuestionKnowledgePoint>
        implements QuestionKnowledgePointService {

    private final KnowledgePointMapper knowledgePointMapper;

    public QuestionKnowledgePointServiceImpl(KnowledgePointMapper knowledgePointMapper) {
        this.knowledgePointMapper = knowledgePointMapper;
    }

    @Override
    public List<Long> knowledgePointIdsOf(Long questionId) {
        if (questionId == null) {
            return List.of();
        }
        return list(new LambdaQueryWrapper<QuestionKnowledgePoint>()
                .eq(QuestionKnowledgePoint::getQuestionId, questionId)
                .orderByAsc(QuestionKnowledgePoint::getId))
                .stream()
                .map(QuestionKnowledgePoint::getKnowledgePointId)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public List<Long> questionIdsOf(Long knowledgePointId) {
        if (knowledgePointId == null) {
            return List.of();
        }
        return list(new LambdaQueryWrapper<QuestionKnowledgePoint>()
                .eq(QuestionKnowledgePoint::getKnowledgePointId, knowledgePointId)
                .orderByAsc(QuestionKnowledgePoint::getId))
                .stream()
                .map(QuestionKnowledgePoint::getQuestionId)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public int syncByExactNames(Question question, Long createdBy) {
        if (question == null || question.getId() == null || question.getCourseId() == null) {
            return 0;
        }
        List<String> names = KnowledgePointNameUtils.split(question.getKnowledgePoints());
        if (names.isEmpty()) {
            return 0;
        }
        List<KnowledgePoint> coursePoints = knowledgePointMapper.selectList(
                new LambdaQueryWrapper<KnowledgePoint>()
                        .eq(KnowledgePoint::getCourseId, question.getCourseId())
                        .isNotNull(KnowledgePoint::getName));
        Map<String, List<KnowledgePoint>> byNormalizedName = new HashMap<>();
        for (KnowledgePoint point : coursePoints) {
            if (point == null || point.getId() == null) {
                continue;
            }
            String key = KnowledgePointNameUtils.normalize(point.getName());
            if (!key.isEmpty()) {
                byNormalizedName.computeIfAbsent(key, ignored -> new java.util.ArrayList<>()).add(point);
            }
        }
        Set<Long> existing = new HashSet<>(knowledgePointIdsOf(question.getId()));
        int bound = 0;
        for (String name : names) {
            List<KnowledgePoint> candidates = byNormalizedName.get(
                    KnowledgePointNameUtils.normalize(name));
            // 重名知识点天然歧义，自动绑定会静默选错；留给教师显式绑定。
            if (candidates == null || candidates.size() != 1) {
                continue;
            }
            Long pointId = candidates.get(0).getId();
            if (!existing.add(pointId)) {
                continue;
            }
            QuestionKnowledgePoint mapping = new QuestionKnowledgePoint();
            mapping.setQuestionId(question.getId());
            mapping.setKnowledgePointId(pointId);
            mapping.setCreatedBy(createdBy);
            save(mapping);
            bound++;
        }
        return bound;
    }
}
