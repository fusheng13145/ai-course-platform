package com.aicourse.communication.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.communication.model.command.InterventionCreateDTO;
import com.aicourse.course.model.Course;
import com.aicourse.communication.model.InterventionRecord;
import com.aicourse.communication.model.InterventionRetestVO;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.learning.model.LearningRecord;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.aicourse.assessment.model.Question;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.communication.infrastructure.InterventionRecordMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.communication.domain.InterventionService;
import com.aicourse.learning.domain.LearningRiskService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.learning.model.CourseRiskPredictionVO;
import com.aicourse.communication.model.InterventionPracticeQuestionVO;
import com.aicourse.communication.model.InterventionVO;
import com.aicourse.learning.model.StudentRiskVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 学情干预闭环实现（L1-11）。
 *
 * <p>闭环：教师针对风险预测中的学生发起干预（通知 / 面谈 / 加练）→ 学生收到站内通知
 * → 默认 7 天后进入“待复核” → 教师填写结论关闭。风险等级和分值是发起时快照。</p>
 */
@Service
@Slf4j
public class InterventionServiceImpl implements InterventionService {

    private static final Set<String> ACTION_TYPES = Set.of(
            InterventionRecord.ACTION_NOTICE,
            InterventionRecord.ACTION_MEETING,
            InterventionRecord.ACTION_PRACTICE);

    private static final Map<String, String> RISK_LABEL = Map.of(
            "HIGH", "高风险",
            "MID", "中风险",
            "LOW", "低风险");

    private static final int PRACTICE_MIN = 3;
    private static final int PRACTICE_MAX = 5;
    private static final int FOLLOW_UP_DAYS = 7;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final InterventionRecordMapper interventionMapper;
    private final CourseService courseService;
    private final CourseEnrollmentService enrollmentService;
    private final LearningRiskService riskService;
    private final UserService userService;
    private final WrongQuestionService wrongQuestionService;
    private final QuestionService questionService;
    private final NotificationService notificationService;
    private final LearningRecordService learningRecordService;

    public InterventionServiceImpl(InterventionRecordMapper interventionMapper,
                                    CourseService courseService,
                                    CourseEnrollmentService enrollmentService,
                                    LearningRiskService riskService,
                                    UserService userService,
                                    WrongQuestionService wrongQuestionService,
                                    QuestionService questionService,
                                    NotificationService notificationService,
                                    LearningRecordService learningRecordService) {
        this.interventionMapper = interventionMapper;
        this.courseService = courseService;
        this.enrollmentService = enrollmentService;
        this.riskService = riskService;
        this.userService = userService;
        this.wrongQuestionService = wrongQuestionService;
        this.questionService = questionService;
        this.notificationService = notificationService;
        this.learningRecordService = learningRecordService;
    }

    @Override
    @Transactional(readOnly = true)
    public List<InterventionVO> listForCourse(Long teacherId, Long courseId, String status, boolean dueOnly) {
        requireOwnedCourse(teacherId, courseId);
        String normalized = normalizeStatus(status);
        LambdaQueryWrapper<InterventionRecord> wrapper = new LambdaQueryWrapper<InterventionRecord>()
                .eq(InterventionRecord::getCourseId, courseId)
                .eq(normalized != null, InterventionRecord::getStatus, normalized);
        if (dueOnly) {
            wrapper.eq(InterventionRecord::getStatus, InterventionRecord.STATUS_OPEN)
                    .le(InterventionRecord::getFollowUpAt, LocalDateTime.now());
        }
        List<InterventionRecord> rows = new ArrayList<>(interventionMapper.selectList(wrapper));
        rows.sort(Comparator
                .comparing((InterventionRecord row) -> !InterventionRecord.STATUS_OPEN.equals(row.getStatus()))
                .thenComparing(row -> row.getFollowUpAt() == null ? LocalDateTime.MAX : row.getFollowUpAt())
                .thenComparing(InterventionRecord::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        return toVOs(rows);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InterventionVO> listForStudent(Long studentId, Long courseId) {
        if (courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程ID不能为空");
        }
        List<InterventionRecord> rows = interventionMapper.selectList(
                new LambdaQueryWrapper<InterventionRecord>()
                        .eq(InterventionRecord::getStudentId, studentId)
                        .eq(InterventionRecord::getCourseId, courseId)
                        .orderByDesc(InterventionRecord::getCreatedAt));
        return toVOs(rows);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public InterventionVO create(Long teacherId, InterventionCreateDTO dto) {
        if (dto == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "干预内容不能为空");
        }
        Course course = requireOwnedCourse(teacherId, dto.getCourseId());
        CourseAccessControl.assertCourseNotArchived(course);
        if (!enrollmentService.hasApprovedEnrollment(dto.getStudentId(), course.getId())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该学生不在本课程在读名单");
        }
        String actionType = normalizeAction(dto.getActionType());
        StudentRiskVO risk = findRiskStudent(course.getId(), dto.getStudentId());
        if (risk == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该学生不在本课程风险预测名单");
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime followUpAt = dto.getFollowUpAt() != null
                ? dto.getFollowUpAt()
                : now.plusDays(FOLLOW_UP_DAYS);
        if (followUpAt.isBefore(now)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "复核时间不能早于当前时间");
        }

        List<Question> practiceQuestions = List.of();
        if (InterventionRecord.ACTION_PRACTICE.equals(actionType)) {
            if (!Boolean.TRUE.equals(course.getQuestionPracticeEnabled())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "本课程未开放刷题，无法派发加练");
            }
            practiceQuestions = pickPracticeQuestions(dto.getStudentId(), course.getId());
        }

        InterventionRecord record = new InterventionRecord();
        record.setCourseId(course.getId());
        record.setStudentId(dto.getStudentId());
        record.setRiskLevel(risk.getRiskTier());
        record.setRiskScore(risk.getRiskScore());
        record.setActionType(actionType);
        record.setNote(resolveNote(actionType, dto.getNote(), practiceQuestions.size(), followUpAt));
        record.setStatus(InterventionRecord.STATUS_OPEN);
        record.setFollowUpAt(followUpAt);
        record.setPracticeQuestionIds(joinIds(practiceQuestions));
        record.setCreatedBy(teacherId);
        interventionMapper.insert(record);

        sendStudentNotification(course, record, practiceQuestions.size());
        log.info("[intervention] 教师 {} 对课程 {} 学生 {} 发起 {}，记录 {}",
                teacherId, course.getId(), dto.getStudentId(), actionType, record.getId());
        return toVO(record, userMap(List.of(record)));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public InterventionVO close(Long teacherId, Long interventionId, String conclusion) {
        InterventionRecord record = interventionMapper.selectById(interventionId);
        if (record == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "干预记录不存在");
        }
        requireOwnedCourse(teacherId, record.getCourseId());
        if (InterventionRecord.STATUS_CLOSED.equals(record.getStatus())) {
            InterventionVO closed = toVO(record, userMap(List.of(record)));
            closed.setRetest(computeRetest(record));
            return closed;
        }
        String text = conclusion == null ? "" : conclusion.trim();
        if (text.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "关闭结论不能为空");
        }
        record.setStatus(InterventionRecord.STATUS_CLOSED);
        record.setClosedAt(LocalDateTime.now());
        record.setConclusion(text);
        interventionMapper.updateById(record);
        InterventionVO vo = toVO(record, userMap(List.of(record)));
        vo.setRetest(computeRetest(record));
        return vo;
    }

    @Override
    @Transactional(readOnly = true)
    public InterventionRetestVO retestEvidence(Long teacherId, Long interventionId) {
        InterventionRecord record = interventionMapper.selectById(interventionId);
        if (record == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "干预记录不存在");
        }
        requireOwnedCourse(teacherId, record.getCourseId());
        return computeRetest(record);
    }

    /**
     * 汇总干预发起后学生在本课程的练习提交（PRACTICE_ANSWER）作为再测证据；
     * 全部来自已有学习记录，不修改任何掌握度数据。
     */
    private InterventionRetestVO computeRetest(InterventionRecord record) {
        InterventionRetestVO vo = new InterventionRetestVO();
        vo.setInterventionId(record.getId());
        vo.setStudentId(record.getStudentId());
        vo.setCourseId(record.getCourseId());
        LambdaQueryWrapper<LearningRecord> wrapper = new LambdaQueryWrapper<LearningRecord>()
                .eq(LearningRecord::getUserId, record.getStudentId())
                .eq(LearningRecord::getCourseId, record.getCourseId())
                .eq(LearningRecord::getActionType, "PRACTICE_ANSWER")
                .ge(record.getCreatedAt() != null, LearningRecord::getCreatedAt, record.getCreatedAt())
                .orderByDesc(LearningRecord::getCreatedAt);
        List<LearningRecord> rows = learningRecordService.list(wrapper);
        if (rows == null || rows.isEmpty()) {
            vo.setKnowledgePointIds(List.of());
            return vo;
        }
        int correct = 0;
        LocalDateTime last = null;
        Set<Long> pointIds = new LinkedHashSet<>();
        for (LearningRecord row : rows) {
            if (row == null) {
                continue;
            }
            if (last == null && row.getCreatedAt() != null) {
                last = row.getCreatedAt();
            }
            if (row.getMetadata() == null || row.getMetadata().isBlank()) {
                continue;
            }
            try {
                JsonNode root = JSON.readTree(row.getMetadata());
                if (root == null) {
                    continue;
                }
                JsonNode correctNode = root.get("correct");
                if (correctNode != null && !correctNode.isNull()
                        && (correctNode.isBoolean() ? correctNode.booleanValue()
                        : Boolean.parseBoolean(correctNode.asText()))) {
                    correct++;
                }
                JsonNode kpNode = root.get("knowledgePointId");
                if (kpNode != null && !kpNode.isNull() && !kpNode.asText().isBlank()) {
                    pointIds.add(Long.parseLong(kpNode.asText().trim()));
                }
            } catch (Exception e) {
                log.warn("[intervention] 解析练习记录元数据失败，跳过：recordId={}", row.getId(), e);
            }
        }
        vo.setPracticeCount(rows.size());
        vo.setCorrectCount(correct);
        vo.setKnowledgePointIds(new ArrayList<>(pointIds));
        vo.setLastPracticedAt(last);
        vo.setHasEvidence(rows.size() > 0);
        return vo;
    }

    @Override
    public List<InterventionPracticeQuestionVO> practiceQuestions(Long studentId, Long interventionId) {
        InterventionRecord record = interventionMapper.selectById(interventionId);
        if (record == null || !Objects.equals(record.getStudentId(), studentId)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "干预记录不存在");
        }
        if (!InterventionRecord.ACTION_PRACTICE.equals(record.getActionType())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该干预没有加练题");
        }
        List<Long> ids = parseIds(record.getPracticeQuestionIds());
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, Question> questions = questionService.listByIds(ids).stream()
                .filter(question -> Boolean.TRUE.equals(question.getIsActive()))
                .collect(Collectors.toMap(Question::getId, Function.identity(), (a, b) -> a));
        List<Question> ordered = ids.stream().map(questions::get).filter(Objects::nonNull).toList();
        return InterventionPracticeQuestionVO.from(ordered);
    }

    private Course requireOwnedCourse(Long teacherId, Long courseId) {
        if (courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程ID不能为空");
        }
        Course course = courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        if (!Objects.equals(teacherId, course.getTeacherId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作该课程干预");
        }
        return course;
    }

    private StudentRiskVO findRiskStudent(Long courseId, Long studentId) {
        CourseRiskPredictionVO prediction = riskService.predictCourseRisk(courseId);
        if (prediction == null || prediction.getStudents() == null) {
            return null;
        }
        return prediction.getStudents().stream()
                .filter(row -> Objects.equals(row.getStudentId(), studentId))
                .findFirst()
                .orElse(null);
    }

    /**
     * 加练只使用学生未掌握错题（练习次数少的先），不足时明确报错，
     * 不再从课程题库随机抽题冒充“针对薄弱点”的加练。
     */
    private List<Question> pickPracticeQuestions(Long studentId, Long courseId) {
        List<Question> picked = new ArrayList<>(
                wrongQuestionService.generatePracticePaper(studentId, courseId, PRACTICE_MAX));
        if (picked.size() < PRACTICE_MIN) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "该学生未掌握错题仅 " + picked.size() + " 道，不足 " + PRACTICE_MIN
                            + " 道，无法派发针对性加练；请改用通知/面谈或补充错题后再派发");
        }
        return picked.size() > PRACTICE_MAX ? picked.subList(0, PRACTICE_MAX) : picked;
    }

    private String normalizeAction(String actionType) {
        String normalized = actionType == null ? "" : actionType.trim().toUpperCase(Locale.ROOT);
        if (!ACTION_TYPES.contains(normalized)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "干预方式只支持 NOTICE / MEETING / PRACTICE");
        }
        return normalized;
    }

    private String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!InterventionRecord.STATUS_OPEN.equals(normalized)
                && !InterventionRecord.STATUS_CLOSED.equals(normalized)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "状态只支持 OPEN / CLOSED");
        }
        return normalized;
    }

    private String resolveNote(String actionType, String note, int practiceCount, LocalDateTime followUpAt) {
        String text = note == null ? "" : note.trim();
        if (!text.isEmpty()) {
            return text;
        }
        return switch (actionType) {
            case InterventionRecord.ACTION_PRACTICE ->
                    "已为你安排 " + practiceCount + " 道加练题，请在复核前完成并回顾错题。";
            case InterventionRecord.ACTION_MEETING ->
                    "老师希望与你面谈一次，聊聊近期学习卡点；请在 " + followUpAt.toLocalDate() + " 前完成。";
            default -> "老师关注到你近期的学习状态，建议先补齐未完成任务点，有困难随时联系。";
        };
    }

    private void sendStudentNotification(Course course, InterventionRecord record, int practiceCount) {
        String courseName = course.getName() == null ? "课程" : course.getName();
        String riskLabel = RISK_LABEL.getOrDefault(record.getRiskLevel(), "学习");
        String title;
        String content;
        String actionUrl;
        switch (record.getActionType()) {
            case InterventionRecord.ACTION_PRACTICE -> {
                title = "【" + courseName + "】加练安排";
                content = "老师为你安排了 " + practiceCount + " 道加练题。"
                        + "请在 " + record.getFollowUpAt().toLocalDate() + " 前完成。";
                actionUrl = "/student/courses/" + course.getId()
                        + "/practice?intervention=" + record.getId();
            }
            case InterventionRecord.ACTION_MEETING -> {
                title = "【" + courseName + "】面谈邀请";
                content = "老师希望与你面谈，了解近期学习情况。"
                        + (record.getNote() == null ? "" : record.getNote());
                actionUrl = "/student/courses/" + course.getId() + "/records";
            }
            default -> {
                title = "【" + courseName + "】学习关注";
                content = riskLabel + "提醒：" + (record.getNote() == null ? "请关注近期学习进度。" : record.getNote());
                actionUrl = "/student/courses/" + course.getId() + "/records";
            }
        }
        String priority = "HIGH".equals(record.getRiskLevel()) ? "HIGH" : "MEDIUM";
        notificationService.sendNotification(record.getStudentId(), title, content, "COURSE",
                "INTERVENTION", priority, actionUrl, null, record.getId(), "INTERVENTION");
    }

    private List<InterventionVO> toVOs(List<InterventionRecord> rows) {
        Map<Long, User> users = userMap(rows);
        return rows.stream().map(row -> toVO(row, users)).toList();
    }

    private Map<Long, User> userMap(List<InterventionRecord> rows) {
        Set<Long> ids = rows.stream().map(InterventionRecord::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userService.listByIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
    }

    private InterventionVO toVO(InterventionRecord row, Map<Long, User> users) {
        InterventionVO vo = new InterventionVO();
        vo.setId(row.getId());
        vo.setCourseId(row.getCourseId());
        vo.setStudentId(row.getStudentId());
        User student = users.get(row.getStudentId());
        if (student != null) {
            vo.setStudentName(student.getFullName() != null ? student.getFullName() : student.getUsername());
            vo.setStudentNo(student.getStudentId());
        }
        vo.setRiskLevel(row.getRiskLevel());
        vo.setRiskScore(row.getRiskScore());
        vo.setActionType(row.getActionType());
        vo.setNote(row.getNote());
        vo.setStatus(row.getStatus());
        vo.setFollowUpAt(row.getFollowUpAt());
        vo.setPracticeQuestionIds(parseIds(row.getPracticeQuestionIds()));
        vo.setCreatedBy(row.getCreatedBy());
        vo.setClosedAt(row.getClosedAt());
        vo.setConclusion(row.getConclusion());
        vo.setCreatedAt(row.getCreatedAt());
        vo.setOverdue(InterventionRecord.STATUS_OPEN.equals(row.getStatus())
                && row.getFollowUpAt() != null
                && row.getFollowUpAt().isBefore(LocalDateTime.now()));
        return vo;
    }

    private String joinIds(List<Question> questions) {
        if (questions == null || questions.isEmpty()) {
            return null;
        }
        return questions.stream().map(question -> String.valueOf(question.getId()))
                .collect(Collectors.joining(","));
    }

    private List<Long> parseIds(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (String part : raw.split(",")) {
            try {
                long id = Long.parseLong(part.trim());
                if (id > 0) {
                    ids.add(id);
                }
            } catch (NumberFormatException ignored) {
                log.warn("[intervention] 忽略非法加练题目ID: {}", part);
            }
        }
        return ids;
    }
}
