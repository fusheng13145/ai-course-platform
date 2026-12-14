package com.aicourse.assessment.application;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionKnowledgePoint;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.assessment.domain.QuestionKnowledgePointService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.knowledge.api.vo.KnowledgeVOs;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 题目知识点显式绑定：把“这道题考哪个知识点”从名称字符串升级为知识点主键。
 *
 * <p>读路径优先本表，未绑定的存量题仍回退 {@code questions.knowledge_points} 名称匹配；
 * 写入前要求题目与知识点同属一门课，避免跨课程串点。</p>
 */
@Service
public class QuestionKnowledgePointApplicationService {

    private final QuestionService questionService;
    private final KnowledgePointService knowledgePointService;
    private final QuestionKnowledgePointService mappingService;
    private final CourseAccessControl courseAccessControl;

    public QuestionKnowledgePointApplicationService(QuestionService questionService,
                                                    KnowledgePointService knowledgePointService,
                                                    QuestionKnowledgePointService mappingService,
                                                    CourseAccessControl courseAccessControl) {
        this.questionService = questionService;
        this.knowledgePointService = knowledgePointService;
        this.mappingService = mappingService;
        this.courseAccessControl = courseAccessControl;
    }

    /** 查询某题显式绑定的知识点；按绑定顺序返回。 */
    public List<KnowledgeVOs.PointVO> list(Long questionId, Authentication auth) {
        Question question = requireQuestion(questionId);
        if (question.getCourseId() != null) {
            courseAccessControl.assertCanReadCourse(question.getCourseId(), auth);
        }
        return pointsOf(question);
    }

    /** 整组替换某题的知识点绑定；空数组表示解绑全部。 */
    @Transactional(rollbackFor = Exception.class)
    public List<KnowledgeVOs.PointVO> replace(Long questionId, List<Long> rawPointIds,
                                               Authentication auth) {
        Question question = requireQuestion(questionId);
        if (question.getCourseId() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "题目未归属课程");
        }
        courseAccessControl.assertCanManageCourseForWrite(question.getCourseId(), auth);

        List<Long> pointIds = new ArrayList<>(new LinkedHashSet<>(
                rawPointIds == null ? List.of() : rawPointIds));
        pointIds.removeIf(Objects::isNull);
        if (pointIds.size() > 50) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "一道题最多绑定 50 个知识点");
        }
        Map<Long, KnowledgePoint> points = pointIds.isEmpty()
                ? Map.of()
                : knowledgePointService.listByIds(pointIds).stream()
                        .filter(Objects::nonNull)
                        .filter(point -> point.getId() != null)
                        .collect(Collectors.toMap(KnowledgePoint::getId, Function.identity(),
                                (left, right) -> left));
        for (Long pointId : pointIds) {
            KnowledgePoint point = points.get(pointId);
            if (point == null) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "知识点不存在或已删除：" + pointId);
            }
            if (!Objects.equals(point.getCourseId(), question.getCourseId())) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "知识点不属于当前题目所在课程：" + pointId);
            }
        }

        mappingService.remove(new LambdaQueryWrapper<QuestionKnowledgePoint>()
                .eq(QuestionKnowledgePoint::getQuestionId, question.getId()));
        Long userId = AccessSupport.requirePrincipalId(auth);
        for (Long pointId : pointIds) {
            QuestionKnowledgePoint mapping = new QuestionKnowledgePoint();
            mapping.setQuestionId(question.getId());
            mapping.setKnowledgePointId(pointId);
            mapping.setCreatedBy(userId);
            mappingService.save(mapping);
        }
        return pointsOf(question, pointIds, points);
    }

    private List<KnowledgeVOs.PointVO> pointsOf(Question question) {
        List<Long> pointIds = mappingService.knowledgePointIdsOf(question.getId());
        if (pointIds.isEmpty()) {
            return List.of();
        }
        Map<Long, KnowledgePoint> points = knowledgePointService.listByIds(pointIds).stream()
                .filter(Objects::nonNull)
                .filter(point -> point.getId() != null)
                .collect(Collectors.toMap(KnowledgePoint::getId, Function.identity(),
                        (left, right) -> left));
        return pointsOf(question, pointIds, points);
    }

    private List<KnowledgeVOs.PointVO> pointsOf(Question question, List<Long> orderedIds,
                                                Map<Long, KnowledgePoint> points) {
        List<KnowledgeVOs.PointVO> result = new ArrayList<>();
        for (Long pointId : orderedIds) {
            KnowledgePoint point = points.get(pointId);
            if (point == null || !Objects.equals(point.getCourseId(), question.getCourseId())) {
                continue;
            }
            result.add(KnowledgeVOs.PointVO.from(point));
        }
        return result;
    }

    private Question requireQuestion(Long questionId) {
        if (questionId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "题目ID不能为空");
        }
        Question question = questionService.getById(questionId);
        if (question == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "题目不存在");
        }
        return question;
    }
}
