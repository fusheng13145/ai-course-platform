package com.aicourse.learning.application;

import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.infrastructure.TaskMapper;
import com.aicourse.course.model.Task;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.learning.api.dto.RecommendationEventDTO;
import com.aicourse.learning.infrastructure.LearningRecommendationEventMapper;
import com.aicourse.learning.model.DiagnosisResultVO;
import com.aicourse.learning.model.LearningRecommendationEvent;
import com.aicourse.learning.model.NextBestActionVO;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 学习数据飞轮与自适应推荐（X-04）。
 *
 * <p>复用既有诊断事实（已阅卷考试、练习作答、错题本、任务与提交），不新建重复事实表；
 * 输出“先修薄弱 > 逾期任务 > 同点巩固”的下一步动作排序，每条带知识点、证据、预计时长与完成判定。</p>
 */
@Service
public class NextBestActionService {

    private static final Logger log = LoggerFactory.getLogger(NextBestActionService.class);
    private static final Set<String> EVENT_TYPES = Set.of("VIEW", "CLICK", "COMPLETE");
    private static final int MAX_WEAK_POINTS = 3;
    private static final int MAX_OVERDUE = 3;
    private static final int MAX_CONSOLIDATION = 2;
    private static final int MAX_CLASS_POINTS = 10;
    private static final int MAX_SAMPLES = 5;

    private final DiagnosisApplicationService diagnosisService;
    private final TaskMapper taskMapper;
    private final SubmissionMapper submissionMapper;
    private final CourseEnrollmentMapper enrollmentMapper;
    private final LearningRecommendationEventMapper eventMapper;
    private final CourseAccessControl courseAccessControl;

    public NextBestActionService(DiagnosisApplicationService diagnosisService,
                                 TaskMapper taskMapper,
                                 SubmissionMapper submissionMapper,
                                 CourseEnrollmentMapper enrollmentMapper,
                                 LearningRecommendationEventMapper eventMapper,
                                 CourseAccessControl courseAccessControl) {
        this.diagnosisService = diagnosisService;
        this.taskMapper = taskMapper;
        this.submissionMapper = submissionMapper;
        this.enrollmentMapper = enrollmentMapper;
        this.eventMapper = eventMapper;
        this.courseAccessControl = courseAccessControl;
    }

    /** 学生本人（或教师/管理员按 studentId）下一步最佳动作。 */
    @Transactional(readOnly = true)
    public List<NextBestActionVO> recommend(Long studentId, Long courseId, Authentication auth) {
        DiagnosisResultVO diagnosis = diagnosisService.diagnose(studentId, courseId, auth);
        return buildActions(diagnosis, LocalDateTime.now());
    }

    private List<NextBestActionVO> buildActions(DiagnosisResultVO diagnosis, LocalDateTime now) {
        List<NextBestActionVO> actions = new ArrayList<>();
        List<DiagnosisResultVO.KnowledgeDiagnosisItem> weak = diagnosis.getKnowledgePoints().stream()
                .filter(item -> "WEAK".equals(item.getStatus()))
                .sorted(Comparator
                        .comparing((DiagnosisResultVO.KnowledgeDiagnosisItem item) -> masteryScore(item),
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(item -> item.getImportance() == null ? 0 : -item.getImportance()))
                .limit(MAX_WEAK_POINTS)
                .toList();
        for (DiagnosisResultVO.KnowledgeDiagnosisItem item : weak) {
            List<DiagnosisResultVO.RecommendedAction> recommended =
                    item.getRecommendedActions() == null ? List.of() : item.getRecommendedActions();
            for (DiagnosisResultVO.RecommendedAction rec : recommended) {
                if (!"REVIEW_RESOURCE".equals(rec.getAction()) && !"PRACTICE".equals(rec.getAction())) {
                    continue;
                }
                actions.add(action(
                        "kp-" + item.getKnowledgePointId() + "-" + rec.getAction().toLowerCase(),
                        rec.getAction(), "WEAK_FIRST", rec.getTargetId(),
                        rec.getAction().equals("REVIEW_RESOURCE") ? "巩固资源：" + item.getName() : "变式练习：" + item.getName(),
                        item.getKnowledgePointId(),
                        rec.getReason() + "（原因：" + causeText(item) + "）",
                        item.getEvidenceRefs(),
                        rec.getEstimatedMinutes() == null ? (rec.getAction().equals("REVIEW_RESOURCE") ? 15 : 20) : rec.getEstimatedMinutes(),
                        rec.getAction().equals("REVIEW_RESOURCE") ? "阅读资源并标记已完成" : "完成至少 2 道同知识点变式题并作答"));
            }
        }

        List<NextBestActionVO> overdue = buildOverdue(diagnosis.getStudentId(), diagnosis.getCourseId(), now);
        actions.addAll(overdue);

        List<DiagnosisResultVO.KnowledgeDiagnosisItem> proficient = diagnosis.getKnowledgePoints().stream()
                .filter(item -> "PROFICIENT".equals(item.getStatus()))
                .sorted(Comparator.comparing(NextBestActionService::masteryScore,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(MAX_CONSOLIDATION)
                .toList();
        for (DiagnosisResultVO.KnowledgeDiagnosisItem item : proficient) {
            actions.add(action(
                    "kp-" + item.getKnowledgePointId() + "-consolidation",
                    "CONSOLIDATION", "CONSOLIDATION", item.getKnowledgePointId(),
                    "同点巩固：" + item.getName(), item.getKnowledgePointId(),
                    "已掌握（" + masteryScore(item) + " 分），用同点变式题巩固保持",
                    item.getEvidenceRefs(), 10,
                    "完成 2 道同知识点巩固题"));
        }
        for (int i = 0; i < actions.size(); i++) {
            actions.get(i).setRank(i + 1);
        }
        return actions;
    }

    private List<NextBestActionVO> buildOverdue(Long studentId, Long courseId, LocalDateTime now) {
        List<Task> tasks = taskMapper.selectList(new LambdaQueryWrapper<Task>()
                .eq(Task::getCourseId, courseId)
                .eq(Task::getStatus, "PUBLISHED")
                .eq(Task::getIsPublished, true)
                .isNotNull(Task::getDueDate)
                .lt(Task::getDueDate, now)
                .orderByAsc(Task::getDueDate));
        if (tasks.isEmpty()) {
            return List.of();
        }
        List<Long> taskIds = tasks.stream().map(Task::getId).toList();
        Set<Long> submitted = submissionMapper.selectList(new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getStudentId, studentId)
                        .in(Submission::getTaskId, taskIds))
                .stream().map(Submission::getTaskId).filter(Objects::nonNull).collect(Collectors.toSet());
        List<NextBestActionVO> result = new ArrayList<>();
        for (Task task : tasks) {
            if (submitted.contains(task.getId())) {
                continue;
            }
            NextBestActionVO vo = action(
                    "task-" + task.getId() + "-overdue",
                    "OVERDUE_TASK", "OVERDUE", task.getId(),
                    "逾期任务：" + task.getTitle(), null,
                    "截止时间 " + task.getDueDate() + " 已过且未提交",
                    List.of(), 25, "提交该任务");
            result.add(vo);
            if (result.size() >= MAX_OVERDUE) {
                break;
            }
        }
        return result;
    }

    private NextBestActionVO action(String key, String type, String band, Long targetId,
                                    String targetName, Long pointId, String reason,
                                    List<DiagnosisResultVO.EvidenceRef> evidence,
                                    int minutes, String completionRule) {
        NextBestActionVO vo = new NextBestActionVO();
        vo.setActionKey(key);
        vo.setActionType(type);
        vo.setPriorityBand(band);
        vo.setTargetId(targetId);
        vo.setTargetName(targetName);
        vo.setKnowledgePointId(pointId);
        vo.setReason(reason);
        vo.setEvidenceRefs(evidence == null ? new ArrayList<>() : new ArrayList<>(evidence));
        vo.setEstimatedMinutes(minutes);
        vo.setCompletionRule(completionRule);
        return vo;
    }

    private static BigDecimal masteryScore(DiagnosisResultVO.KnowledgeDiagnosisItem item) {
        return item.getMastery() == null ? null : item.getMastery().getScore();
    }

    private static String causeText(DiagnosisResultVO.KnowledgeDiagnosisItem item) {
        if (item.getErrorCauses() == null || item.getErrorCauses().isEmpty()) {
            return "掌握度低于阈值";
        }
        return item.getErrorCauses().stream()
                .map(DiagnosisResultVO.ErrorCause::getLabel)
                .filter(Objects::nonNull).distinct().collect(Collectors.joining("、"));
    }

    /** 学生侧事件上报：同学生+动作键+事件类型幂等。 */
    @Transactional(rollbackFor = Exception.class)
    public NextBestActionVO.Summary recordEvent(Long studentId, RecommendationEventDTO dto, Authentication auth) {
        if (dto == null || dto.getCourseId() == null || dto.getActionKey() == null
                || dto.getActionKey().isBlank() || dto.getEventType() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程、动作键与事件类型不能为空");
        }
        String eventType = dto.getEventType().trim().toUpperCase();
        if (!EVENT_TYPES.contains(eventType)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "事件类型仅支持 VIEW/CLICK/COMPLETE");
        }
        DiagnosisResultVO diagnosis = diagnosisService.diagnose(studentId, dto.getCourseId(), auth);
        String dedupKey = studentId + ":" + dto.getActionKey() + ":" + eventType;
        LearningRecommendationEvent existing = eventMapper.selectOne(
                new LambdaQueryWrapper<LearningRecommendationEvent>()
                        .eq(LearningRecommendationEvent::getDedupKey, dedupKey));
        if (existing == null) {
            LearningRecommendationEvent event = new LearningRecommendationEvent();
            event.setStudentId(studentId);
            event.setCourseId(dto.getCourseId());
            event.setActionKey(dto.getActionKey());
            event.setActionType(dto.getActionType());
            event.setTargetId(dto.getTargetId());
            event.setEventType(eventType);
            event.setDedupKey(dedupKey);
            event.setOverallMastery(overallMastery(diagnosis));
            event.setCreatedAt(LocalDateTime.now());
            try {
                eventMapper.insert(event);
            } catch (DuplicateKeyException duplicate) {
                log.info("推荐事件并发重复已忽略 dedupKey={}", dedupKey);
            }
        }
        return summary(studentId, dto.getCourseId(), diagnosis);
    }

    @Transactional(readOnly = true)
    public NextBestActionVO.Summary summary(Long studentId, Long courseId, Authentication auth) {
        DiagnosisResultVO diagnosis = diagnosisService.diagnose(studentId, courseId, auth);
        return summary(studentId, courseId, diagnosis);
    }

    private NextBestActionVO.Summary summary(Long studentId, Long courseId, DiagnosisResultVO diagnosis) {
        List<LearningRecommendationEvent> events = eventMapper.selectList(
                new LambdaQueryWrapper<LearningRecommendationEvent>()
                        .eq(LearningRecommendationEvent::getStudentId, studentId)
                        .eq(LearningRecommendationEvent::getCourseId, courseId)
                        .orderByAsc(LearningRecommendationEvent::getId));
        NextBestActionVO.Summary summary = new NextBestActionVO.Summary();
        summary.setCourseId(courseId);
        summary.setGeneratedAt(LocalDateTime.now());
        summary.setHasEvents(!events.isEmpty());
        summary.setViewCount(events.stream().filter(e -> "VIEW".equals(e.getEventType())).count());
        summary.setClickCount(events.stream().filter(e -> "CLICK".equals(e.getEventType())).count());
        summary.setCompletionCount(events.stream().filter(e -> "COMPLETE".equals(e.getEventType())).count());
        long actionKeys = events.stream().map(LearningRecommendationEvent::getActionKey).distinct().count();
        if (actionKeys == 0) {
            summary.setCompletionRate(null);
            summary.setNote("暂无推荐事件记录：使用频次、点击与完成率尚未采集");
        } else {
            summary.setCompletionRate(BigDecimal.valueOf(summary.getCompletionCount() * 100.0 / actionKeys)
                    .setScale(1, RoundingMode.HALF_UP));
            LearningRecommendationEvent first = events.get(0);
            BigDecimal after = overallMastery(diagnosis);
            summary.setMasteryBefore(first.getOverallMastery());
            summary.setMasteryAfter(after);
            if (first.getOverallMastery() != null && after != null) {
                summary.setMasteryDelta(after.subtract(first.getOverallMastery()));
            }
            summary.setNote("完成率=已完成动作数/有事件动作数；掌握度变化为同学生同期诊断均值之差，仅作前测后测描述，不构成因果推断");
        }
        return summary;
    }

    private static BigDecimal overallMastery(DiagnosisResultVO diagnosis) {
        List<BigDecimal> scores = diagnosis.getKnowledgePoints().stream()
                .filter(item -> item.getMastery() != null && item.getMastery().getScore() != null)
                .map(item -> item.getMastery().getScore())
                .toList();
        if (scores.isEmpty()) {
            return null;
        }
        BigDecimal sum = scores.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(scores.size()), 1, RoundingMode.HALF_UP);
    }

    /** 教师侧班级共性薄弱知识点聚合与干预建议。 */
    @Transactional(readOnly = true)
    public NextBestActionVO.ClassSummary classWeakPoints(Long courseId, Authentication auth) {
        courseAccessControl.assertCanReadCourse(courseId, auth);
        List<CourseEnrollment> enrollments = enrollmentMapper.selectList(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getApprovalStatus, "APPROVED")
                        .eq(CourseEnrollment::getIsActive, true));
        NextBestActionVO.ClassSummary summary = new NextBestActionVO.ClassSummary();
        summary.setCourseId(courseId);
        summary.setGeneratedAt(LocalDateTime.now());
        summary.setApprovedStudentCount(enrollments.size());
        Map<Long, ClassAccumulator> acc = new LinkedHashMap<>();
        int evaluatedStudents = 0;
        for (CourseEnrollment enrollment : enrollments) {
            DiagnosisResultVO diagnosis = diagnosisService.diagnose(enrollment.getStudentId(), courseId, auth);
            if (!"INSUFFICIENT_EVIDENCE".equals(diagnosis.getOverallStatus())) {
                evaluatedStudents++;
            }
            for (DiagnosisResultVO.KnowledgeDiagnosisItem item : diagnosis.getKnowledgePoints()) {
                if (!"WEAK".equals(item.getStatus())) {
                    continue;
                }
                ClassAccumulator a = acc.computeIfAbsent(item.getKnowledgePointId(),
                        id -> new ClassAccumulator(id, item.getName()));
                a.weakCount++;
                if (item.getMastery() != null && item.getMastery().getScore() != null) {
                    a.masterySum = a.masterySum.add(item.getMastery().getScore());
                    a.masteryCount++;
                }
                if (item.getErrorCauses() != null) {
                    for (DiagnosisResultVO.ErrorCause cause : item.getErrorCauses()) {
                        if (cause.getLabel() != null) {
                            a.causes.merge(cause.getLabel(), 1, Integer::sum);
                        }
                    }
                }
                a.addSample(enrollment.getStudentId(), masteryScore(item));
            }
        }
        summary.setEvaluatedStudentCount(evaluatedStudents);
        List<NextBestActionVO.ClassWeakPoint> points = new ArrayList<>();
        for (ClassAccumulator a : acc.values()) {
            NextBestActionVO.ClassWeakPoint p = new NextBestActionVO.ClassWeakPoint();
            p.setKnowledgePointId(a.pointId);
            p.setName(a.name);
            p.setWeakStudentCount(a.weakCount);
            p.setWeakRatio(evaluatedStudents == 0 ? null : BigDecimal.valueOf(a.weakCount * 100.0 / evaluatedStudents)
                    .setScale(1, RoundingMode.HALF_UP));
            p.setAvgMastery(a.masteryCount == 0 ? null
                    : a.masterySum.divide(BigDecimal.valueOf(a.masteryCount), 1, RoundingMode.HALF_UP));
            a.causes.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .forEach(entry -> {
                        NextBestActionVO.CauseCount cc = new NextBestActionVO.CauseCount();
                        cc.setLabel(entry.getKey());
                        cc.setCount(entry.getValue());
                        p.getCommonCauses().add(cc);
                    });
            p.setSampleStudents(a.samples);
            int ratio = p.getWeakRatio() == null ? 0 : p.getWeakRatio().intValue();
            p.setSuggestedIntervention(ratio >= 50
                    ? "超过半数薄弱学生：建议安排班级集中讲评，并发起共性加练干预"
                    : "建议在学情干预中对薄弱学生发起练习加练并 7 天后复核");
            points.add(p);
        }
        points.sort(Comparator.comparing(NextBestActionVO.ClassWeakPoint::getWeakStudentCount).reversed()
                .thenComparing(p -> p.getAvgMastery() == null ? BigDecimal.valueOf(101) : p.getAvgMastery()));
        summary.setWeakPoints(points.stream().limit(MAX_CLASS_POINTS).toList());
        summary.getLimitations().add("仅统计状态为 WEAK 的知识点；未评估知识点不计入薄弱比例");
        summary.getLimitations().add("使用频次/点击/完成率需学生触发推荐事件后才有读数，未触发不推断");
        return summary;
    }

    private static final class ClassAccumulator {
        private final Long pointId;
        private final String name;
        private int weakCount;
        private BigDecimal masterySum = BigDecimal.ZERO;
        private int masteryCount;
        private final Map<String, Integer> causes = new LinkedHashMap<>();
        private final List<NextBestActionVO.StudentSample> samples = new ArrayList<>();

        private ClassAccumulator(Long pointId, String name) {
            this.pointId = pointId;
            this.name = name;
        }

        private void addSample(Long studentId, BigDecimal mastery) {
            NextBestActionVO.StudentSample sample = new NextBestActionVO.StudentSample();
            sample.setStudentId(studentId);
            sample.setMastery(mastery);
            samples.add(sample);
            samples.sort(Comparator.comparing(NextBestActionVO.StudentSample::getMastery,
                    Comparator.nullsLast(Comparator.naturalOrder())));
            while (samples.size() > MAX_SAMPLES) {
                samples.remove(samples.size() - 1);
            }
        }
    }
}