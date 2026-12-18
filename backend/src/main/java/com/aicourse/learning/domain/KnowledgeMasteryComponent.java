package com.aicourse.learning.domain;

import com.aicourse.knowledge.domain.KnowledgePointNameUtils;
import com.aicourse.assessment.model.constant.ExamSessionStatus;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointRelation;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionKnowledgePoint;
import com.aicourse.learning.model.WrongQuestion;
import com.aicourse.assessment.infrastructure.ExamPaperMapper;
import com.aicourse.assessment.infrastructure.ExamQuestionMapper;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.knowledge.infrastructure.KnowledgePointMapper;
import com.aicourse.knowledge.infrastructure.KnowledgePointRelationMapper;
import com.aicourse.assessment.infrastructure.QuestionKnowledgePointMapper;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.learning.model.WeakPrerequisiteVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 知识点掌握度计算组件（2026-11-16，阶段 4 P0-4）。
 *
 * <p><b>为什么单独拆组件</b>：掌握度同时依赖题库题目、错题本、考试会话与试卷题目分值。
 * 旧实现直接写在 {@code KnowledgePointServiceImpl} 中，题目查询漏 {@code course_id}，
 * 并把“没有错题”直接当成 100 分；本组件按课程一次性加载证据，避免逐知识点 N+1，也让
 * 单点查询与薄弱点快照共用同一套算法。</p>
 *
 * <p><b>证据优先级</b>：同一道题优先取该学生最近一次已阅卷考试的题目得分比例；
 * 没有考试记录时，取该题最新一次学生练习结果；练习也没有时，才取错题本中该题的
 * {@code mastered} 状态。三者都没有的题目视为“未作答”，不计入分母，也不把缺失
 * 数据伪装成 0 分或 100 分。</p>
 */
@Component
public class KnowledgeMasteryComponent {

    private static final String PRACTICE_ANSWER = "PRACTICE_ANSWER";
    private static final String PREREQUISITE = "PREREQUISITE";
    private static final BigDecimal WEAK_THRESHOLD = new BigDecimal("60");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal FULL_SCORE = BigDecimal.ONE;
    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(KnowledgeMasteryComponent.class);

    private static final ObjectMapper JSON = new ObjectMapper();

    private final QuestionService questionService;
    private final WrongQuestionService wrongQuestionService;
    private final ExamPaperMapper examPaperMapper;
    private final ExamSessionMapper examSessionMapper;
    private final ExamQuestionMapper examQuestionMapper;
    private final LearningRecordService learningRecordService;
    private final KnowledgePointMapper knowledgePointMapper;
    private final KnowledgePointRelationMapper relationMapper;
    private final QuestionKnowledgePointMapper questionKnowledgePointMapper;

    public KnowledgeMasteryComponent(QuestionService questionService,
                                     WrongQuestionService wrongQuestionService,
                                     ExamPaperMapper examPaperMapper,
                                     ExamSessionMapper examSessionMapper,
                                     ExamQuestionMapper examQuestionMapper,
                                     LearningRecordService learningRecordService,
                                     KnowledgePointMapper knowledgePointMapper,
                                     KnowledgePointRelationMapper relationMapper,
                                     QuestionKnowledgePointMapper questionKnowledgePointMapper) {
        this.questionService = questionService;
        this.wrongQuestionService = wrongQuestionService;
        this.examPaperMapper = examPaperMapper;
        this.examSessionMapper = examSessionMapper;
        this.examQuestionMapper = examQuestionMapper;
        this.learningRecordService = learningRecordService;
        this.knowledgePointMapper = knowledgePointMapper;
        this.relationMapper = relationMapper;
        this.questionKnowledgePointMapper = questionKnowledgePointMapper;
    }

    /**
     * 计算单个知识点掌握度。
     */
    public MasteryVO evaluate(KnowledgePoint point, Long studentId) {
        if (point == null) {
            return MasteryVO.unknown(0, "知识点不存在");
        }
        return evaluate(List.of(point), studentId).getOrDefault(point.getId(),
                MasteryVO.unknown(0, "知识点不存在"));
    }

    /**
     * 按知识点返回其关联题目 ID（与掌握度计算同一索引口径：显式绑定优先、否则名称匹配）。
     * 诊断服务用它把作答证据挂回知识点，不重复实现索引逻辑。
     */
    public Map<Long, List<Long>> linkedQuestionIds(List<KnowledgePoint> points) {
        if (points == null || points.isEmpty()) {
            return Collections.emptyMap();
        }
        MasteryContext context = buildContext(points);
        if (context == null) {
            return Collections.emptyMap();
        }
        Map<Long, List<Long>> result = new LinkedHashMap<>();
        for (KnowledgePoint point : context.points()) {
            if (point != null && point.getId() != null) {
                result.put(point.getId(), context.index().questionsOf(point));
            }
        }
        return result;
    }

    /**
     * 批量计算知识点掌握度，返回知识点 ID -> 结果。
     */
    public Map<Long, MasteryVO> evaluate(List<KnowledgePoint> points, Long studentId) {
        if (points == null || points.isEmpty() || studentId == null) {
            return Collections.emptyMap();
        }
        MasteryContext context = buildContext(points);
        if (context == null) {
            return Collections.emptyMap();
        }
        return evaluateWithContext(context, studentId,
                loadWrongBook(studentId, context.allQuestionIds()),
                loadExamEvidence(studentId, context.courseIds()),
                loadPracticeEvidence(studentId, context.courseIds()));
    }

    /**
     * 多名学生共用一次题目/关系索引，证据按学生批量读取。
     * 班级学情用它替代“逐人 evaluate”，把 N 名学生 × 固定查询压成固定次数查询。
     */
    public Map<Long, Map<Long, MasteryVO>> evaluateForStudents(List<KnowledgePoint> points,
                                                               Collection<Long> studentIds) {
        if (points == null || points.isEmpty() || studentIds == null || studentIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = studentIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        MasteryContext context = buildContext(points);
        if (context == null) {
            return Collections.emptyMap();
        }

        Map<Long, Map<Long, Boolean>> wrongByStudent =
                loadWrongBookForStudents(ids, context.allQuestionIds());
        Map<Long, Map<Long, BigDecimal>> examByStudent =
                loadExamEvidenceForStudents(ids, context.courseIds());
        Map<Long, Map<Long, BigDecimal>> practiceByStudent =
                loadPracticeEvidenceForStudents(ids, context.courseIds());

        Map<Long, Map<Long, MasteryVO>> result = new LinkedHashMap<>();
        for (Long studentId : ids) {
            result.put(studentId, evaluateWithContext(context, studentId,
                    wrongByStudent.getOrDefault(studentId, Collections.emptyMap()),
                    examByStudent.getOrDefault(studentId, Collections.emptyMap()),
                    practiceByStudent.getOrDefault(studentId, Collections.emptyMap())));
        }
        return result;
    }

    private MasteryContext buildContext(List<KnowledgePoint> points) {
        List<Long> courseIds = points.stream()
                .map(KnowledgePoint::getCourseId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (courseIds.isEmpty()) {
            return null;
        }
        List<Question> questions = safeList(questionService.list(
                new LambdaQueryWrapper<Question>()
                        .in(Question::getCourseId, courseIds)
                        .eq(Question::getIsActive, true)));
        QuestionIndex index = new QuestionIndex(indexQuestions(questions),
                indexExplicitBindings(questions, points));
        Set<Long> allQuestionIds = questions.stream()
                .map(Question::getId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        List<KnowledgePointRelation> relations = loadPrerequisiteRelations(points);
        return new MasteryContext(points, courseIds, index, allQuestionIds, relations,
                loadRelationSources(relations));
    }

    private Map<Long, MasteryVO> evaluateWithContext(MasteryContext context, Long studentId,
                                                     Map<Long, Boolean> wrongMasteredByQuestion,
                                                     Map<Long, BigDecimal> latestExamRatioByQuestion,
                                                     Map<Long, BigDecimal> latestPracticeRatioByQuestion) {
        Map<Long, MasteryVO> result = new LinkedHashMap<>();
        for (KnowledgePoint point : context.points()) {
            if (point == null || point.getId() == null) {
                continue;
            }
            List<Long> linkedQuestionIds = context.index().questionsOf(point);
            result.put(point.getId(), evaluatePoint(linkedQuestionIds, wrongMasteredByQuestion,
                    latestExamRatioByQuestion, latestPracticeRatioByQuestion));
        }
        attachWeakPrerequisites(context.points(), result, context.index(),
                wrongMasteredByQuestion, latestExamRatioByQuestion,
                latestPracticeRatioByQuestion, context.relations(), context.sourcePoints());
        return result;
    }

    private List<KnowledgePointRelation> loadPrerequisiteRelations(List<KnowledgePoint> points) {
        List<Long> targetIds = points.stream()
                .filter(java.util.Objects::nonNull)
                .map(KnowledgePoint::getId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (targetIds.isEmpty()) {
            return Collections.emptyList();
        }
        return safeList(relationMapper.selectList(
                new LambdaQueryWrapper<KnowledgePointRelation>()
                        .in(KnowledgePointRelation::getTargetId, targetIds)
                        .eq(KnowledgePointRelation::getRelationType, PREREQUISITE)
                        .and(wrapper -> wrapper.isNull(KnowledgePointRelation::getIsQuarantined)
                                .or()
                                .eq(KnowledgePointRelation::getIsQuarantined, false))));
    }

    private Map<Long, KnowledgePoint> loadRelationSources(List<KnowledgePointRelation> relations) {
        Set<Long> sourceIds = relations.stream()
                .map(KnowledgePointRelation::getSourceId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        if (sourceIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return safeList(knowledgePointMapper.selectBatchIds(sourceIds)).stream()
                .filter(java.util.Objects::nonNull)
                .filter(point -> point.getId() != null)
                .collect(Collectors.toMap(KnowledgePoint::getId, point -> point, (left, right) -> left));
    }

    /**
     * 直接前置归因：当前点与直接前置点都已判弱时，给出可解释的原因。
     *
     * <p>只读 {@code knowledge_point_relations} 的直接 PREREQUISITE 边，最多一层；
     * 不递归、不改分。没有前置证据或前置点未评估时不写空壳。</p>
     */
    private void attachWeakPrerequisites(List<KnowledgePoint> points,
                                         Map<Long, MasteryVO> result,
                                         QuestionIndex questionIndex,
                                         Map<Long, Boolean> wrongMasteredByQuestion,
                                         Map<Long, BigDecimal> latestExamRatioByQuestion,
                                         Map<Long, BigDecimal> latestPracticeRatioByQuestion,
                                         List<KnowledgePointRelation> relations,
                                         Map<Long, KnowledgePoint> sourcePoints) {
        if (relations.isEmpty() || sourcePoints.isEmpty()) {
            return;
        }
        Map<Long, KnowledgePoint> targetPoints = points.stream()
                .filter(java.util.Objects::nonNull)
                .filter(point -> point.getId() != null)
                .collect(Collectors.toMap(KnowledgePoint::getId, point -> point, (left, right) -> left));

        Map<Long, List<WeakPrerequisiteVO>> weakByTarget = new LinkedHashMap<>();
        Set<String> seen = new java.util.HashSet<>();
        for (KnowledgePointRelation relation : relations) {
            MasteryVO current = result.get(relation.getTargetId());
            KnowledgePoint source = sourcePoints.get(relation.getSourceId());
            KnowledgePoint target = targetPoints.get(relation.getTargetId());
            if (!isWeak(current) || source == null || target == null) {
                continue;
            }
            if (!java.util.Objects.equals(source.getCourseId(), target.getCourseId())) {
                continue;
            }
            String key = relation.getTargetId() + ":" + source.getId();
            if (!seen.add(key)) {
                continue;
            }
            MasteryVO sourceMastery = masteryForPoint(source, questionIndex, wrongMasteredByQuestion,
                    latestExamRatioByQuestion, latestPracticeRatioByQuestion);
            if (!isWeak(sourceMastery)) {
                continue;
            }
            WeakPrerequisiteVO weak = new WeakPrerequisiteVO();
            weak.setId(source.getId());
            weak.setName(source.getName());
            weak.setScore(sourceMastery.getScore());
            weak.setLevel(sourceMastery.getLevel());
            weakByTarget.computeIfAbsent(relation.getTargetId(), ignored -> new ArrayList<>()).add(weak);
        }
        weakByTarget.forEach((targetId, weakList) -> {
            MasteryVO target = result.get(targetId);
            if (target != null) {
                target.setWeakPrerequisites(weakList);
            }
        });
    }

    private MasteryVO masteryForPoint(KnowledgePoint point,
                                      QuestionIndex questionIndex,
                                      Map<Long, Boolean> wrongMasteredByQuestion,
                                      Map<Long, BigDecimal> latestExamRatioByQuestion,
                                      Map<Long, BigDecimal> latestPracticeRatioByQuestion) {
        List<Long> linkedQuestionIds = questionIndex.questionsOf(point);
        return evaluatePoint(linkedQuestionIds, wrongMasteredByQuestion,
                latestExamRatioByQuestion, latestPracticeRatioByQuestion);
    }

    private boolean isWeak(MasteryVO mastery) {
        return mastery != null
                && mastery.isAnswered()
                && mastery.getScore() != null
                && mastery.getScore().compareTo(WEAK_THRESHOLD) < 0;
    }

    private MasteryVO evaluatePoint(List<Long> linkedQuestionIds,
                                    Map<Long, Boolean> wrongMasteredByQuestion,
                                    Map<Long, BigDecimal> latestExamRatioByQuestion,
                                    Map<Long, BigDecimal> latestPracticeRatioByQuestion) {
        if (linkedQuestionIds == null || linkedQuestionIds.isEmpty()) {
            return MasteryVO.unknown(0, "该知识点暂无关联题目");
        }

        List<BigDecimal> evidenceRatios = new ArrayList<>();
        for (Long questionId : linkedQuestionIds) {
            BigDecimal examRatio = latestExamRatioByQuestion.get(questionId);
            if (examRatio != null) {
                evidenceRatios.add(examRatio);
                continue;
            }
            BigDecimal practiceRatio = latestPracticeRatioByQuestion.get(questionId);
            if (practiceRatio != null) {
                evidenceRatios.add(practiceRatio);
                continue;
            }
            Boolean mastered = wrongMasteredByQuestion.get(questionId);
            if (mastered != null) {
                evidenceRatios.add(Boolean.TRUE.equals(mastered) ? FULL_SCORE : BigDecimal.ZERO);
            }
        }

        if (evidenceRatios.isEmpty()) {
            return MasteryVO.unknown(linkedQuestionIds.size(), "该知识点暂无作答记录");
        }

        BigDecimal sum = evidenceRatios.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal score = sum.divide(BigDecimal.valueOf(evidenceRatios.size()), 4, RoundingMode.HALF_UP)
                .multiply(HUNDRED)
                .setScale(2, RoundingMode.HALF_UP);
        int correctQuestions = (int) evidenceRatios.stream()
                .filter(ratio -> ratio.compareTo(FULL_SCORE) >= 0)
                .count();
        int answeredQuestions = evidenceRatios.size();
        int wrongQuestions = answeredQuestions - correctQuestions;

        MasteryVO vo = new MasteryVO();
        vo.setScore(score);
        vo.setLevel(levelOf(score));
        vo.setAnswered(true);
        vo.setTotalQuestions(linkedQuestionIds.size());
        vo.setAnsweredQuestions(answeredQuestions);
        vo.setCorrectQuestions(correctQuestions);
        vo.setWrongQuestions(wrongQuestions);
        vo.setNote("共 " + linkedQuestionIds.size() + " 道关联题，已作答 " + answeredQuestions + " 道");
        return vo;
    }

    private Map<Long, Map<String, List<Long>>> indexQuestions(List<Question> questions) {
        Map<Long, Map<String, List<Long>>> index = new HashMap<>();
        for (Question question : questions) {
            if (question == null || question.getId() == null || question.getCourseId() == null) {
                continue;
            }
            for (String name : KnowledgePointNameUtils.split(question.getKnowledgePoints())) {
                String key = KnowledgePointNameUtils.normalize(name);
                if (key.isEmpty()) {
                    continue;
                }
                List<Long> ids = index
                        .computeIfAbsent(question.getCourseId(), ignored -> new HashMap<>())
                        .computeIfAbsent(key, ignored -> new ArrayList<>());
                if (!ids.contains(question.getId())) {
                    ids.add(question.getId());
                }
            }
        }
        return index;
    }

    private Map<Long, List<Long>> indexExplicitBindings(List<Question> questions,
                                                        List<KnowledgePoint> points) {
        List<Long> pointIds = points.stream()
                .filter(java.util.Objects::nonNull)
                .map(KnowledgePoint::getId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (pointIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Set<Long> activeQuestionIds = questions.stream()
                .map(Question::getId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, List<Long>> index = new LinkedHashMap<>();
        for (QuestionKnowledgePoint mapping : safeList(questionKnowledgePointMapper.selectList(
                new LambdaQueryWrapper<QuestionKnowledgePoint>()
                        .in(QuestionKnowledgePoint::getKnowledgePointId, pointIds)))) {
            if (mapping == null || mapping.getQuestionId() == null
                    || mapping.getKnowledgePointId() == null) {
                continue;
            }
            // 只要知识点存在绑定记录，就登记该知识点（列表可为空），
            // 避免“只绑定了停用题”时被历史名称重新匹配。
            List<Long> ids = index.computeIfAbsent(mapping.getKnowledgePointId(),
                    ignored -> new ArrayList<>());
            if (activeQuestionIds.contains(mapping.getQuestionId())
                    && !ids.contains(mapping.getQuestionId())) {
                ids.add(mapping.getQuestionId());
            }
        }
        return index;
    }

    private record MasteryContext(List<KnowledgePoint> points,
                                  List<Long> courseIds,
                                  QuestionIndex index,
                                  Set<Long> allQuestionIds,
                                  List<KnowledgePointRelation> relations,
                                  Map<Long, KnowledgePoint> sourcePoints) {
    }

    private record ExamPaperContext(List<Long> paperIds,
                                    Map<String, BigDecimal> pointsByPaperQuestion) {
    }

    /**
     * 掌握度题目索引：显式绑定优先，名称索引只服务未绑定过的存量题。
     */
    private static final class QuestionIndex {
        private final Map<Long, Map<String, List<Long>>> byName;
        private final Map<Long, List<Long>> explicitByPoint;

        private QuestionIndex(Map<Long, Map<String, List<Long>>> byName,
                              Map<Long, List<Long>> explicitByPoint) {
            this.byName = byName;
            this.explicitByPoint = explicitByPoint;
        }

        private List<Long> questionsOf(KnowledgePoint point) {
            if (point == null || point.getId() == null) {
                return Collections.emptyList();
            }
            // 有显式绑定就以显式关系为准，即使列表为空也不回退名称，
            // 否则教师解绑后会被历史名称重新匹配。
            if (explicitByPoint.containsKey(point.getId())) {
                return explicitByPoint.getOrDefault(point.getId(), Collections.emptyList());
            }
            return byName
                    .getOrDefault(point.getCourseId(), Collections.emptyMap())
                    .getOrDefault(KnowledgePointNameUtils.normalize(point.getName()),
                            Collections.emptyList());
        }
    }

    private Map<Long, Boolean> loadWrongBook(Long studentId, Collection<Long> questionIds) {
        if (questionIds == null || questionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<WrongQuestion> records = safeList(wrongQuestionService.list(
                new LambdaQueryWrapper<WrongQuestion>()
                        .eq(WrongQuestion::getStudentId, studentId)
                        .in(WrongQuestion::getQuestionId, questionIds)));
        Map<Long, Boolean> result = new HashMap<>();
        for (WrongQuestion record : records) {
            if (record != null && record.getQuestionId() != null) {
                result.put(record.getQuestionId(), Boolean.TRUE.equals(record.getMastered()));
            }
        }
        return result;
    }

    private Map<Long, Map<Long, Boolean>> loadWrongBookForStudents(Collection<Long> studentIds,
                                                                  Collection<Long> questionIds) {
        if (questionIds == null || questionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<WrongQuestion> records = safeList(wrongQuestionService.list(
                new LambdaQueryWrapper<WrongQuestion>()
                        .in(WrongQuestion::getStudentId, studentIds)
                        .in(WrongQuestion::getQuestionId, questionIds)));
        Map<Long, Map<Long, Boolean>> result = new HashMap<>();
        for (WrongQuestion record : records) {
            if (record == null || record.getStudentId() == null || record.getQuestionId() == null) {
                continue;
            }
            result.computeIfAbsent(record.getStudentId(), ignored -> new HashMap<>())
                    .put(record.getQuestionId(), Boolean.TRUE.equals(record.getMastered()));
        }
        return result;
    }

    /**
     * 取该学生在这些课程中“最近一次已阅卷考试”的每题得分比例。
     * 同一道题只保留最近一次记录；待人工评分的 {@code -1} 不产生证据。
     */
    private Map<Long, BigDecimal> loadExamEvidence(Long studentId, List<Long> courseIds) {
        ExamPaperContext paperContext = loadExamPaperContext(courseIds);
        if (paperContext.paperIds().isEmpty()) {
            return Collections.emptyMap();
        }
        List<ExamSession> sessions = safeList(examSessionMapper.selectList(
                new LambdaQueryWrapper<ExamSession>()
                        .eq(ExamSession::getStudentId, studentId)
                        .in(ExamSession::getExamPaperId, paperContext.paperIds())
                        .eq(ExamSession::getStatus, ExamSessionStatus.GRADED)
                        .isNotNull(ExamSession::getQuestionScores)));
        return ratiosFromSessions(sessions, paperContext.pointsByPaperQuestion());
    }

    private Map<Long, Map<Long, BigDecimal>> loadExamEvidenceForStudents(
            Collection<Long> studentIds, List<Long> courseIds) {
        ExamPaperContext paperContext = loadExamPaperContext(courseIds);
        if (paperContext.paperIds().isEmpty()) {
            return Collections.emptyMap();
        }
        List<ExamSession> sessions = safeList(examSessionMapper.selectList(
                new LambdaQueryWrapper<ExamSession>()
                        .in(ExamSession::getStudentId, studentIds)
                        .in(ExamSession::getExamPaperId, paperContext.paperIds())
                        .eq(ExamSession::getStatus, ExamSessionStatus.GRADED)
                        .isNotNull(ExamSession::getQuestionScores)));
        Map<Long, List<ExamSession>> byStudent = new LinkedHashMap<>();
        for (ExamSession session : sessions) {
            if (session != null && session.getStudentId() != null) {
                byStudent.computeIfAbsent(session.getStudentId(), ignored -> new ArrayList<>())
                        .add(session);
            }
        }
        Map<Long, Map<Long, BigDecimal>> result = new HashMap<>();
        byStudent.forEach((studentId, studentSessions) -> result.put(studentId,
                ratiosFromSessions(studentSessions, paperContext.pointsByPaperQuestion())));
        return result;
    }

    private ExamPaperContext loadExamPaperContext(List<Long> courseIds) {
        List<ExamPaper> papers = safeList(examPaperMapper.selectList(
                new LambdaQueryWrapper<ExamPaper>().in(ExamPaper::getCourseId, courseIds)));
        List<Long> paperIds = papers.stream()
                .map(ExamPaper::getId)
                .filter(java.util.Objects::nonNull)
                .toList();
        if (paperIds.isEmpty()) {
            return new ExamPaperContext(Collections.emptyList(), Collections.emptyMap());
        }
        Map<String, BigDecimal> pointsByPaperQuestion = new HashMap<>();
        for (ExamQuestion examQuestion : safeList(examQuestionMapper.selectList(
                new LambdaQueryWrapper<ExamQuestion>().in(ExamQuestion::getExamPaperId, paperIds)))) {
            if (examQuestion != null && examQuestion.getExamPaperId() != null
                    && examQuestion.getQuestionId() != null && examQuestion.getPoints() != null) {
                pointsByPaperQuestion.put(paperQuestionKey(examQuestion.getExamPaperId(),
                        examQuestion.getQuestionId()), examQuestion.getPoints());
            }
        }
        return new ExamPaperContext(paperIds, pointsByPaperQuestion);
    }

    private Map<Long, BigDecimal> ratiosFromSessions(List<ExamSession> source,
                                                     Map<String, BigDecimal> pointsByPaperQuestion) {
        List<ExamSession> sessions = safeList(source).stream()
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(ArrayList::new));
        sessions.sort(latestSessionFirst());
        Map<Long, BigDecimal> latestRatio = new HashMap<>();
        for (ExamSession session : sessions) {
            if (session.getExamPaperId() == null) {
                continue;
            }
            Map<Long, BigDecimal> scores = parseQuestionScores(session.getQuestionScores());
            for (Map.Entry<Long, BigDecimal> entry : scores.entrySet()) {
                Long questionId = entry.getKey();
                if (latestRatio.containsKey(questionId)) {
                    continue;
                }
                BigDecimal score = entry.getValue();
                if (score == null || score.compareTo(BigDecimal.ZERO) < 0) {
                    continue;
                }
                BigDecimal points = pointsByPaperQuestion.get(
                        paperQuestionKey(session.getExamPaperId(), questionId));
                if (points == null || points.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal ratio = score.divide(points, 4, RoundingMode.HALF_UP);
                if (ratio.compareTo(FULL_SCORE) > 0) {
                    ratio = FULL_SCORE;
                }
                latestRatio.put(questionId, ratio);
            }
        }
        return latestRatio;
    }

    /**
     * 读取课程内每个题目最新一次练习结果。记录按时间倒序读取，同一道题只看第一条；
     * metadata 逐条解析，单条脏数据只跳过该条，不能拖垮整批掌握度。
     */
    private Map<Long, BigDecimal> loadPracticeEvidence(Long studentId, List<Long> courseIds) {
        List<LearningRecord> records = safeList(learningRecordService.list(
                new LambdaQueryWrapper<LearningRecord>()
                        .eq(LearningRecord::getUserId, studentId)
                        .in(LearningRecord::getCourseId, courseIds)
                        .eq(LearningRecord::getActionType, PRACTICE_ANSWER)
                        .isNotNull(LearningRecord::getMetadata)
                        .orderByDesc(LearningRecord::getCreatedAt)
                        .orderByDesc(LearningRecord::getId)));
        return practiceEvidenceFromRecords(records);
    }

    private Map<Long, Map<Long, BigDecimal>> loadPracticeEvidenceForStudents(
            Collection<Long> studentIds, List<Long> courseIds) {
        List<LearningRecord> records = safeList(learningRecordService.list(
                new LambdaQueryWrapper<LearningRecord>()
                        .in(LearningRecord::getUserId, studentIds)
                        .in(LearningRecord::getCourseId, courseIds)
                        .eq(LearningRecord::getActionType, PRACTICE_ANSWER)
                        .isNotNull(LearningRecord::getMetadata)
                        .orderByDesc(LearningRecord::getCreatedAt)
                        .orderByDesc(LearningRecord::getId)));
        Map<Long, List<LearningRecord>> byStudent = new LinkedHashMap<>();
        for (LearningRecord record : records) {
            if (record != null && record.getUserId() != null) {
                byStudent.computeIfAbsent(record.getUserId(), ignored -> new ArrayList<>())
                        .add(record);
            }
        }
        Map<Long, Map<Long, BigDecimal>> result = new HashMap<>();
        byStudent.forEach((studentId, studentRecords) -> result.put(studentId,
                practiceEvidenceFromRecords(studentRecords)));
        return result;
    }

    private Map<Long, BigDecimal> practiceEvidenceFromRecords(List<LearningRecord> records) {
        Map<Long, BigDecimal> result = new HashMap<>();
        Set<Long> seenQuestions = new java.util.HashSet<>();
        for (LearningRecord record : safeList(records)) {
            if (record == null || record.getMetadata() == null || record.getMetadata().isBlank()) {
                continue;
            }
            try {
                JsonNode root = JSON.readTree(record.getMetadata());
                JsonNode questionNode = root == null ? null : root.get("questionId");
                if (questionNode == null || questionNode.isNull()) {
                    continue;
                }
                Long questionId = questionNode.isNumber()
                        ? Long.valueOf(questionNode.longValue())
                        : Long.parseLong(questionNode.asText().trim());
                if (questionId <= 0 || seenQuestions.contains(questionId)) {
                    continue;
                }
                JsonNode correctNode = root.get("correct");
                if (correctNode == null || correctNode.isNull()) {
                    continue;
                }
                boolean correct = correctNode.isBoolean()
                        ? correctNode.booleanValue()
                        : Boolean.parseBoolean(correctNode.asText());
                seenQuestions.add(questionId);
                result.put(questionId, correct ? FULL_SCORE : BigDecimal.ZERO);
            } catch (Exception ignored) {
                log.debug("掌握度计算跳过脏练习记录: {}", ignored.getMessage());
            }
        }
        return result;
    }

    private Comparator<ExamSession> latestSessionFirst() {
        return (left, right) -> {
            LocalDateTime leftTime = left.getSubmitTime();
            LocalDateTime rightTime = right.getSubmitTime();
            if (leftTime != null && rightTime != null) {
                int compared = rightTime.compareTo(leftTime);
                if (compared != 0) {
                    return compared;
                }
            } else if (leftTime != null) {
                return -1;
            } else if (rightTime != null) {
                return 1;
            }
            Integer leftAttempt = left.getAttemptNumber();
            Integer rightAttempt = right.getAttemptNumber();
            if (leftAttempt != null && rightAttempt != null) {
                return Integer.compare(rightAttempt, leftAttempt);
            }
            if (leftAttempt != null) {
                return -1;
            }
            if (rightAttempt != null) {
                return 1;
            }
            return 0;
        };
    }

    private Map<Long, BigDecimal> parseQuestionScores(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            JsonNode root = JSON.readTree(rawJson);
            if (root == null || !root.isObject()) {
                return Collections.emptyMap();
            }
            Map<Long, BigDecimal> result = new HashMap<>();
            root.fields().forEachRemaining(entry -> {
                try {
                    Long questionId = Long.valueOf(entry.getKey());
                    JsonNode value = entry.getValue();
                    BigDecimal score = value != null && value.isNumber()
                            ? value.decimalValue()
                            : new BigDecimal(value == null ? "" : value.asText());
                    result.put(questionId, score);
                } catch (Exception ignored) {
                    // 单题分值脏数据不影响其余题目
                    log.debug("掌握度计算跳过脏分值题目: {}", ignored.getMessage());
                }
            });
            return result;
        } catch (Exception ignored) {
            // 整批解析失败会让掌握度全空、前端显示「暂无数据」，必须留痕（DEF-05）。
            log.warn("掌握度数据解析失败，返回空结果: {}", ignored.getMessage());
            return Collections.emptyMap();
        }
    }

    private static String paperQuestionKey(Long paperId, Long questionId) {
        return paperId + ":" + questionId;
    }

    private static <T> List<T> safeList(List<T> source) {
        return source == null ? Collections.emptyList() : source;
    }

    private static String levelOf(BigDecimal score) {
        if (score.compareTo(new BigDecimal("85")) >= 0) {
            return "优秀";
        }
        if (score.compareTo(new BigDecimal("70")) >= 0) {
            return "良好";
        }
        if (score.compareTo(new BigDecimal("60")) >= 0) {
            return "合格";
        }
        return "待巩固";
    }
}
