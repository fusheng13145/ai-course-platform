package com.aicourse.learning.application;

import com.aicourse.assessment.infrastructure.ExamPaperMapper;
import com.aicourse.assessment.infrastructure.ExamQuestionMapper;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.model.constant.ExamSessionStatus;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.learning.domain.KnowledgeMasteryComponent;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.learning.model.DiagnosisResultVO;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.learning.model.WeakPrerequisiteVO;
import com.aicourse.learning.model.WrongQuestion;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 图谱驱动可解释诊断（X-02 Phase B-2，只读派生）。
 *
 * <p>复用 {@link KnowledgeMasteryComponent} 的掌握度与证据优先级；本服务只把
 * 作答/考试/错题证据映射到知识点，输出诊断项、证据链、先修路径与建议动作，
 * 不写库、不改掌握度、不伪造未评估分数。</p>
 */
@Service
public class DiagnosisApplicationService {

    private static final Logger log = LoggerFactory.getLogger(DiagnosisApplicationService.class);
    private static final BigDecimal WEAK_THRESHOLD = new BigDecimal("60");
    private static final String PRACTICE_ACTION = "PRACTICE_ANSWER";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_EVIDENCE_PER_POINT = 8;

    private final KnowledgePointService knowledgePointService;
    private final KnowledgeMasteryComponent masteryComponent;
    private final WrongQuestionService wrongQuestionService;
    private final LearningRecordService learningRecordService;
    private final ExamPaperMapper examPaperMapper;
    private final ExamQuestionMapper examQuestionMapper;
    private final ExamSessionMapper examSessionMapper;
    private final CourseAccessControl courseAccessControl;
    private final CourseEnrollmentService courseEnrollmentService;

    public DiagnosisApplicationService(KnowledgePointService knowledgePointService,
                                       KnowledgeMasteryComponent masteryComponent,
                                       WrongQuestionService wrongQuestionService,
                                       LearningRecordService learningRecordService,
                                       ExamPaperMapper examPaperMapper,
                                       ExamQuestionMapper examQuestionMapper,
                                       ExamSessionMapper examSessionMapper,
                                       CourseAccessControl courseAccessControl,
                                       CourseEnrollmentService courseEnrollmentService) {
        this.knowledgePointService = knowledgePointService;
        this.masteryComponent = masteryComponent;
        this.wrongQuestionService = wrongQuestionService;
        this.learningRecordService = learningRecordService;
        this.examPaperMapper = examPaperMapper;
        this.examQuestionMapper = examQuestionMapper;
        this.examSessionMapper = examSessionMapper;
        this.courseAccessControl = courseAccessControl;
        this.courseEnrollmentService = courseEnrollmentService;
    }

    public DiagnosisResultVO diagnose(Long studentId, Long courseId, Authentication auth) {
        if (studentId == null || courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "studentId 与 courseId 不能为空");
        }
        courseAccessControl.assertCanReadCourse(courseId, auth);
        if (!courseEnrollmentService.hasApprovedEnrollment(studentId, courseId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "该学生不在此课程，无法读取学情诊断");
        }

        List<KnowledgePoint> points = knowledgePointService.listByCourse(courseId);
        Map<Long, MasteryVO> masteryByPoint = points == null || points.isEmpty()
                ? Map.of() : masteryComponent.evaluate(points, studentId);
        Map<Long, List<Long>> linkedQuestionIds = masteryComponent.linkedQuestionIds(points);
        Map<Long, List<DiagnosisResultVO.EvidenceRef>> evidenceByQuestion =
                loadEvidenceByQuestion(studentId, courseId);

        DiagnosisResultVO result = new DiagnosisResultVO();
        result.setStudentId(studentId);
        result.setCourseId(courseId);
        result.setGeneratedAt(LocalDateTime.now());
        result.setLimitations(List.of(
                "诊断仅覆盖课程题库已关联题目产生的作答/考试/错题证据；未作答知识点标记为未评估。",
                "错误归因首期只输出可确定的规则归因，不自动臆测概念混淆或计算错误。"
        ));
        if (points == null || points.isEmpty()) {
            result.setOverallStatus("INSUFFICIENT_EVIDENCE");
            result.getLimitations().add("课程暂无知识点数据");
            return result;
        }

        List<DiagnosisResultVO.KnowledgeDiagnosisItem> items = new ArrayList<>();
        int assessed = 0;
        for (KnowledgePoint point : points) {
            if (point == null || point.getId() == null) {
                continue;
            }
            MasteryVO mastery = masteryByPoint.get(point.getId());
            if (mastery != null && mastery.isAnswered()) {
                assessed++;
            }
            items.add(buildItem(point, mastery, linkedQuestionIds.get(point.getId()), evidenceByQuestion));
        }
        items.sort(Comparator
                .comparingInt((DiagnosisResultVO.KnowledgeDiagnosisItem item) -> statusOrder(item.getStatus()))
                .thenComparing(item -> item.getImportance() == null ? 0 : item.getImportance(),
                        Comparator.reverseOrder()));
        result.setKnowledgePoints(items);
        result.setOverallStatus(assessed == 0 ? "INSUFFICIENT_EVIDENCE"
                : assessed < items.size() ? "PARTIAL" : "EVALUATED");
        return result;
    }

    private DiagnosisResultVO.KnowledgeDiagnosisItem buildItem(
            KnowledgePoint point, MasteryVO mastery, List<Long> linkedQuestionIds,
            Map<Long, List<DiagnosisResultVO.EvidenceRef>> evidenceByQuestion) {
        DiagnosisResultVO.KnowledgeDiagnosisItem item = new DiagnosisResultVO.KnowledgeDiagnosisItem();
        item.setKnowledgePointId(point.getId());
        item.setName(point.getName());
        item.setPointType(point.getPointType());
        item.setImportance(point.getImportance());
        item.setMastery(mastery == null ? MasteryVO.unknown(0, "暂无掌握度结果") : mastery);

        List<DiagnosisResultVO.EvidenceRef> refs = collectEvidence(linkedQuestionIds, evidenceByQuestion);
        item.setEvidenceRefs(refs);

        if (item.getMastery() == null || !item.getMastery().isAnswered()
                || item.getMastery().getScore() == null) {
            item.setStatus("UNASSESSED");
            item.setConfidence("UNKNOWN");
            item.setRecommendedActions(List.of(action("RETEST", null,
                    "尚无作答证据，先用该知识点的诊断题确认学习起点", 10)));
            return item;
        }

        BigDecimal score = item.getMastery().getScore();
        boolean weak = score.compareTo(WEAK_THRESHOLD) < 0;
        item.setStatus(weak ? "WEAK" : "PROFICIENT");
        item.setConfidence(confidence(item.getMastery()));
        item.setPrerequisitePath(buildPrerequisitePath(item.getMastery().getWeakPrerequisites()));
        item.setErrorCauses(buildErrorCauses(item.getMastery(), weak, refs));
        item.setRecommendedActions(buildActions(item, weak));
        return item;
    }

    private List<DiagnosisResultVO.EvidenceRef> collectEvidence(
            List<Long> linkedQuestionIds,
            Map<Long, List<DiagnosisResultVO.EvidenceRef>> evidenceByQuestion) {
        if (linkedQuestionIds == null || linkedQuestionIds.isEmpty() || evidenceByQuestion.isEmpty()) {
            return List.of();
        }
        List<DiagnosisResultVO.EvidenceRef> refs = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Long questionId : linkedQuestionIds) {
            if (questionId == null) {
                continue;
            }
            for (DiagnosisResultVO.EvidenceRef ref : evidenceByQuestion.getOrDefault(questionId, List.of())) {
                String key = ref.getType() + ":" + ref.getId() + ":" + ref.getQuestionId();
                if (seen.add(key)) {
                    refs.add(ref);
                }
            }
        }
        refs.sort(Comparator.comparing(DiagnosisResultVO.EvidenceRef::getRecordedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return refs.size() > MAX_EVIDENCE_PER_POINT ? refs.subList(0, MAX_EVIDENCE_PER_POINT) : refs;
    }

    private String confidence(MasteryVO mastery) {
        if (mastery == null || !mastery.isAnswered()) {
            return "UNKNOWN";
        }
        if (mastery.getAnsweredQuestions() >= 3) {
            return "HIGH";
        }
        return mastery.getAnsweredQuestions() >= 1 ? "MEDIUM" : "LOW";
    }

    private List<DiagnosisResultVO.ErrorCause> buildErrorCauses(MasteryVO mastery, boolean weak,
                                                               List<DiagnosisResultVO.EvidenceRef> refs) {
        List<DiagnosisResultVO.ErrorCause> causes = new ArrayList<>();
        if (mastery == null || !mastery.isAnswered()) {
            return causes;
        }
        List<DiagnosisResultVO.EvidenceRef> wrongRefs = refs.stream()
                .filter(r -> "WRONG_QUESTION".equals(r.getType()) || "EXAM_QUESTION".equals(r.getType())
                        || "PRACTICE_ANSWER".equals(r.getType()))
                .filter(r -> r.getScoreRatio() == null || r.getScoreRatio().compareTo(BigDecimal.ONE) < 0)
                .toList();
        if (mastery.getWrongQuestions() > 0 && !wrongRefs.isEmpty()) {
            boolean partial = mastery.getScore() != null && mastery.getScore().compareTo(BigDecimal.ZERO) > 0
                    && mastery.getCorrectQuestions() < mastery.getAnsweredQuestions();
            if (partial) {
                causes.add(cause("PARTIAL_SCORE", "部分作答未完全得分", wrongRefs, "MEDIUM"));
            } else {
                causes.add(cause("WRONG_ANSWER", "存在答错/未掌握题目", wrongRefs, "HIGH"));
            }
        } else if (mastery.getWrongQuestions() > 0) {
            causes.add(cause("WRONG_ANSWER", "存在答错/未掌握题目", List.of(), "LOW"));
        }
        if (weak && mastery.getWeakPrerequisites() != null && !mastery.getWeakPrerequisites().isEmpty()) {
            List<DiagnosisResultVO.EvidenceRef> prereqRefs = refs.stream()
                    .filter(r -> "EXAM_QUESTION".equals(r.getType()))
                    .toList();
            causes.add(cause("PREREQUISITE_WEAK", "直接先修知识点同样薄弱", prereqRefs, "MEDIUM"));
        }
        return causes;
    }

    private DiagnosisResultVO.ErrorCause cause(String code, String label,
                                               List<DiagnosisResultVO.EvidenceRef> refs, String confidence) {
        DiagnosisResultVO.ErrorCause cause = new DiagnosisResultVO.ErrorCause();
        cause.setCode(code);
        cause.setLabel(label);
        cause.setEvidenceRefs(new ArrayList<>(refs));
        cause.setSource("DETERMINISTIC");
        cause.setConfidence(confidence);
        return cause;
    }

    private List<DiagnosisResultVO.PrerequisiteRef> buildPrerequisitePath(
            List<WeakPrerequisiteVO> weakPrerequisites) {
        if (weakPrerequisites == null || weakPrerequisites.isEmpty()) {
            return List.of();
        }
        List<DiagnosisResultVO.PrerequisiteRef> path = new ArrayList<>();
        for (WeakPrerequisiteVO prerequisite : weakPrerequisites) {
            if (prerequisite == null || prerequisite.getId() == null) {
                continue;
            }
            DiagnosisResultVO.PrerequisiteRef ref = new DiagnosisResultVO.PrerequisiteRef();
            ref.setKnowledgePointId(prerequisite.getId());
            ref.setName(prerequisite.getName());
            ref.setScore(prerequisite.getScore());
            ref.setDepth(1);
            ref.setRelation("PREREQUISITE");
            ref.setStatus("WEAK");
            path.add(ref);
        }
        return path;
    }

    private List<DiagnosisResultVO.RecommendedAction> buildActions(
            DiagnosisResultVO.KnowledgeDiagnosisItem item, boolean weak) {
        if (!weak) {
            return List.of();
        }
        List<DiagnosisResultVO.RecommendedAction> actions = new ArrayList<>();
        if (item.getPrerequisitePath() != null && !item.getPrerequisitePath().isEmpty()) {
            DiagnosisResultVO.PrerequisiteRef prerequisite = item.getPrerequisitePath().get(0);
            actions.add(action("REVIEW_RESOURCE", prerequisite.getKnowledgePointId(),
                    "先补齐薄弱先修知识点：" + prerequisite.getName(), 20));
        }
        actions.add(action("PRACTICE", item.getKnowledgePointId(),
                "针对该薄弱知识点安排练习，并在完成后进行再测", 25));
        return actions;
    }

    private DiagnosisResultVO.RecommendedAction action(String action, Long targetId,
                                                       String reason, Integer estimatedMinutes) {
        DiagnosisResultVO.RecommendedAction item = new DiagnosisResultVO.RecommendedAction();
        item.setAction(action);
        item.setTargetId(targetId);
        item.setReason(reason);
        item.setEstimatedMinutes(estimatedMinutes);
        return item;
    }

    private int statusOrder(String status) {
        if ("WEAK".equals(status)) {
            return 0;
        }
        if ("UNASSESSED".equals(status)) {
            return 1;
        }
        return 2;
    }

    /** questionId -> 证据列表（考试题目、练习记录、错题本），只读批量查询。 */
    private Map<Long, List<DiagnosisResultVO.EvidenceRef>> loadEvidenceByQuestion(Long studentId, Long courseId) {
        Map<Long, List<DiagnosisResultVO.EvidenceRef>> map = new LinkedHashMap<>();

        // 1) 错题本
        List<WrongQuestion> wrongQuestions = wrongQuestionService.list(
                new LambdaQueryWrapper<WrongQuestion>()
                        .eq(WrongQuestion::getStudentId, studentId)
                        .eq(WrongQuestion::getCourseId, courseId));
        for (WrongQuestion wq : safe(wrongQuestions)) {
            if (wq == null || wq.getQuestionId() == null) {
                continue;
            }
            DiagnosisResultVO.EvidenceRef ref = new DiagnosisResultVO.EvidenceRef();
            ref.setType("WRONG_QUESTION");
            ref.setId(wq.getId());
            ref.setQuestionId(wq.getQuestionId());
            ref.setWrongAnswer(wq.getWrongAnswer());
            ref.setRecordedAt(wq.getLastPracticedAt() != null ? wq.getLastPracticedAt() : wq.getCreatedAt());
            addRef(map, ref);
        }

        // 2) 练习记录
        List<LearningRecord> records = learningRecordService.list(
                new LambdaQueryWrapper<LearningRecord>()
                        .eq(LearningRecord::getUserId, studentId)
                        .eq(LearningRecord::getCourseId, courseId)
                        .eq(LearningRecord::getActionType, PRACTICE_ACTION)
                        .isNotNull(LearningRecord::getMetadata)
                        .orderByDesc(LearningRecord::getCreatedAt)
                        .orderByDesc(LearningRecord::getId));
        Set<Long> seenPractice = new HashSet<>();
        for (LearningRecord record : safe(records)) {
            if (record == null || record.getMetadata() == null || record.getMetadata().isBlank()) {
                continue;
            }
            try {
                JsonNode root = JSON.readTree(record.getMetadata());
                JsonNode qNode = root == null ? null : root.get("questionId");
                if (qNode == null || qNode.isNull()) {
                    continue;
                }
                Long questionId = qNode.isNumber() ? qNode.longValue()
                        : Long.parseLong(qNode.asText().trim());
                if (questionId <= 0 || !seenPractice.add(questionId)) {
                    continue;
                }
                JsonNode correctNode = root.get("correct");
                boolean correct = correctNode != null && !correctNode.isNull()
                        && (correctNode.isBoolean() ? correctNode.booleanValue()
                        : Boolean.parseBoolean(correctNode.asText()));
                DiagnosisResultVO.EvidenceRef ref = new DiagnosisResultVO.EvidenceRef();
                ref.setType("PRACTICE_ANSWER");
                ref.setId(record.getId());
                ref.setQuestionId(questionId);
                ref.setScoreRatio(correct ? BigDecimal.ONE : BigDecimal.ZERO);
                ref.setRecordedAt(record.getCreatedAt());
                addRef(map, ref);
            } catch (Exception e) {
                log.warn("诊断证据解析练习记录失败，跳过该条：recordId={}, studentId={}",
                        record.getId(), studentId, e);
            }
        }

        // 3) 最近一次已阅卷考试
        List<ExamPaper> papers = safe(examPaperMapper.selectList(
                new LambdaQueryWrapper<ExamPaper>().eq(ExamPaper::getCourseId, courseId)));
        List<Long> paperIds = papers.stream()
                .map(ExamPaper::getId)
                .filter(Objects::nonNull)
                .toList();
        if (!paperIds.isEmpty()) {
            Map<String, BigDecimal> pointsByPaperQuestion = new HashMap<>();
            for (ExamQuestion examQuestion : safe(examQuestionMapper.selectList(
                    new LambdaQueryWrapper<ExamQuestion>().in(ExamQuestion::getExamPaperId, paperIds)))) {
                if (examQuestion != null && examQuestion.getExamPaperId() != null
                        && examQuestion.getQuestionId() != null && examQuestion.getPoints() != null) {
                    pointsByPaperQuestion.put(examQuestion.getExamPaperId() + ":" + examQuestion.getQuestionId(),
                            examQuestion.getPoints());
                }
            }
            List<ExamSession> sessions = safe(examSessionMapper.selectList(
                    new LambdaQueryWrapper<ExamSession>()
                            .eq(ExamSession::getStudentId, studentId)
                            .in(ExamSession::getExamPaperId, paperIds)
                            .eq(ExamSession::getStatus, ExamSessionStatus.GRADED)
                            .isNotNull(ExamSession::getQuestionScores)));
            sessions.sort(Comparator.comparing(ExamSession::getSubmitTime,
                    Comparator.nullsLast(Comparator.reverseOrder())));
            Set<Long> seenExamQuestions = new HashSet<>();
            for (ExamSession session : sessions) {
                if (session == null || session.getExamPaperId() == null) {
                    continue;
                }
                Map<Long, BigDecimal> scores = parseQuestionScores(session.getQuestionScores());
                for (Map.Entry<Long, BigDecimal> entry : scores.entrySet()) {
                    Long questionId = entry.getKey();
                    BigDecimal score = entry.getValue();
                    if (questionId == null || score == null || score.compareTo(BigDecimal.ZERO) < 0
                            || !seenExamQuestions.add(questionId)) {
                        continue;
                    }
                    BigDecimal total = pointsByPaperQuestion.get(
                            session.getExamPaperId() + ":" + questionId);
                    BigDecimal ratio = total == null || total.compareTo(BigDecimal.ZERO) <= 0
                            ? null : score.divide(total, 4, RoundingMode.HALF_UP).min(BigDecimal.ONE);
                    DiagnosisResultVO.EvidenceRef ref = new DiagnosisResultVO.EvidenceRef();
                    ref.setType("EXAM_QUESTION");
                    ref.setId(session.getId());
                    ref.setQuestionId(questionId);
                    ref.setScoreRatio(ratio);
                    ref.setRecordedAt(session.getSubmitTime());
                    addRef(map, ref);
                }
            }
        }
        return map;
    }

    private void addRef(Map<Long, List<DiagnosisResultVO.EvidenceRef>> map,
                        DiagnosisResultVO.EvidenceRef ref) {
        map.computeIfAbsent(ref.getQuestionId(), ignored -> new ArrayList<>()).add(ref);
    }

    private Map<Long, BigDecimal> parseQuestionScores(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode root = JSON.readTree(rawJson);
            if (root == null || !root.isObject()) {
                return Map.of();
            }
            Map<Long, BigDecimal> result = new HashMap<>();
            root.fields().forEachRemaining(entry -> {
                try {
                    result.put(Long.valueOf(entry.getKey()),
                            new BigDecimal(entry.getValue().asText()));
                } catch (Exception e) {
                    log.warn("诊断证据解析考试题目分值失败，跳过该题：questionKey={}", entry.getKey(), e);
                }
            });
            return result;
        } catch (Exception e) {
            log.warn("诊断证据解析考试分值 JSON 失败", e);
            return Map.of();
        }
    }

    private <T> List<T> safe(List<T> list) {
        return list == null ? List.of() : list;
    }
}