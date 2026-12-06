package com.aicourse.service.component.grade;

import com.aicourse.constant.ExamSessionStatus;
import com.aicourse.constant.SubmissionStatus;
import com.aicourse.entity.CourseEnrollment;
import com.aicourse.entity.ExamPaper;
import com.aicourse.entity.ExamSession;
import com.aicourse.entity.GradeItem;
import com.aicourse.entity.GradePolicy;
import com.aicourse.entity.Submission;
import com.aicourse.entity.Task;
import com.aicourse.mapper.CourseEnrollmentMapper;
import com.aicourse.mapper.ExamPaperMapper;
import com.aicourse.mapper.ExamSessionMapper;
import com.aicourse.mapper.GradeItemMapper;
import com.aicourse.mapper.SubmissionMapper;
import com.aicourse.mapper.TaskMapper;
import com.aicourse.service.GradeService;
import com.aicourse.vo.GradeSyncResultVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 过程性成绩自动汇总组件（P0-7）。
 *
 * <p><b>解决的问题</b>：成绩方案（{@code grade_policies}）、加权算法（{@code GradeServiceImpl#buildFinal}）
 * 与明细表（{@code grade_items}）三者齐备，但生产链路里<b>没有任何一处把考试分/作业分写进明细表</b>，
 * 于是总评的分母恒为空、{@code finalScore} 恒为 0，页面上的「总评」没有真数据。</p>
 *
 * <p><b>维度如何对应到来源</b>：方案 {@code components[]} 里每个维度可带 {@code source} 字段
 * （约定见 {@code GradePolicy} 实体注释：{@code sign_in}/{@code submission}/{@code exam}）。
 * 匹配采用<b>双轨</b>：{@code source} 命中优先；{@code source} 缺失时按 {@code key} 别名回退
 * （存量方案大多只写了 key、没有 source——若只认 source，存量方案将永远无法自动汇总）。</p>
 *
 * <p><b>聚合口径</b>（可解释、可复算）：</p>
 * <ul>
 *   <li>作业维度：同一任务多次提交只取<b>最新一次已批改</b>；跨任务取各任务得分百分比的<b>算术平均</b>；</li>
 *   <li>考试维度：同一试卷多次作答只取<b>最新一场已判分</b>；跨卷取各场得分百分比的<b>算术平均</b>。</li>
 * </ul>
 * <p>归一化分（{@code score}，0~100）参与加权；原始分（{@code raw_score}）仅供追溯，不参与加权。</p>
 *
 * <p><b>不覆盖教师手工录入</b>：只有匹配到自动来源的维度才由本组件托管。某维度来源消失时，
 * 仅清空「自动汇总」标记过的行，教师手工录入的分数保持不动。</p>
 *
 * <p><b>可重放</b>：汇总不依赖事件时序，任何时候都能按当前数据重算（判分/批改后自动触发，
 * 也提供教师手动重算端点），因此历史数据与口径修正后都能得到一致结果。</p>
 */
@Slf4j
@Component
public class GradeSyncComponent {

    /** 自动汇总产生的备注前缀：用于区分「系统汇总写入」与「教师手工录入」，避免误清空教师数据。 */
    static final String AUTO_REMARK_PREFIX = "自动汇总";

    /** 选课口径：与 {@code CourseEnrollmentServiceImpl#hasApprovedEnrollment} 保持一致（在读 + 审批通过）。 */
    private static final String ENROLLMENT_APPROVED = "APPROVED";

    /** 作业任务类型（tasks.task_type）。 */
    private static final String TASK_TYPE_ASSIGNMENT = "assignment";

    /** 成绩方案维度的来源类型。当前只实现有明确数据面、可稳定复算的两类。 */
    public enum AutoSource {
        /** 考试：来自已判分的考试会话（exam_sessions）。 */
        EXAM("考试"),
        /** 作业：来自已批改的作业提交（submissions）。 */
        SUBMISSION("作业");

        private final String label;

        AutoSource(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    /**
     * {@code components[].source} 到来源类型的映射。
     * 未列出的 source（如 {@code sign_in}）视为「无自动来源」，该维度交由教师手工录入。
     */
    private static final Map<String, AutoSource> SOURCE_ALIASES = Map.of(
            "exam", AutoSource.EXAM,
            "submission", AutoSource.SUBMISSION,
            "homework", AutoSource.SUBMISSION);

    /**
     * {@code components[].key} 到来源类型的回退别名。
     * 存量方案的 key 形态不统一（{@code exam}/{@code final}、{@code assignment}/{@code homework}），
     * 这里只收语义明确的别名，避免把「日常」这类综合维度误判成单一来源。
     */
    private static final Map<String, AutoSource> KEY_ALIASES = Map.of(
            "exam", AutoSource.EXAM,
            "final", AutoSource.EXAM,
            "exam_score", AutoSource.EXAM,
            "assignment", AutoSource.SUBMISSION,
            "homework", AutoSource.SUBMISSION,
            "assignment_score", AutoSource.SUBMISSION);

    private final GradeService gradeService;
    private final GradeItemMapper gradeItemMapper;
    private final TaskMapper taskMapper;
    private final SubmissionMapper submissionMapper;
    private final ExamPaperMapper examPaperMapper;
    private final ExamSessionMapper examSessionMapper;
    private final CourseEnrollmentMapper courseEnrollmentMapper;
    private final ObjectMapper objectMapper;

    public GradeSyncComponent(GradeService gradeService, GradeItemMapper gradeItemMapper,
                              TaskMapper taskMapper, SubmissionMapper submissionMapper,
                              ExamPaperMapper examPaperMapper, ExamSessionMapper examSessionMapper,
                              CourseEnrollmentMapper courseEnrollmentMapper, ObjectMapper objectMapper) {
        this.gradeService = gradeService;
        this.gradeItemMapper = gradeItemMapper;
        this.taskMapper = taskMapper;
        this.submissionMapper = submissionMapper;
        this.examPaperMapper = examPaperMapper;
        this.examSessionMapper = examSessionMapper;
        this.courseEnrollmentMapper = courseEnrollmentMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 一次汇总的产出摘要（供 service 层透出到控制器）。
     *
     * @param syncedDimensions 本次写入自动维度的数量
     * @param clearedDimensions 因来源消失而被清空的维度数量
     * @param manualDimensions  无自动来源、需教师手工录入的维度键
     * @param notes             过程中的提示（如方案缺失、来源为空）
     */
    public GradeSyncResultVO syncStudentCourse(Long studentId, Long courseId) {
        if (studentId == null || courseId == null) {
            return new GradeSyncResultVO(0, 0, List.of(), List.of());
        }
        GradePolicy policy = gradeService.getPolicy(courseId);
        if (policy == null || policy.getId() == null) {
            return new GradeSyncResultVO(0, 0, List.of(), List.of("该课程尚未配置成绩方案，跳过自动汇总"));
        }
        List<Map<String, Object>> components = parseComponents(policy.getComponents());
        if (components.isEmpty()) {
            return new GradeSyncResultVO(0, 0, List.of(), List.of("成绩方案未配置构成项，跳过自动汇总"));
        }

        List<String> manual = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        int synced = 0;
        int cleared = 0;
        // 两种来源各聚合一次，跨维度复用，避免同一学生同一课程被重复扫描。
        Aggregate examAgg = aggregateExam(studentId, courseId);
        Aggregate submissionAgg = aggregateSubmission(studentId, courseId);

        for (Map<String, Object> component : components) {
            String key = text(component.get("key"));
            if (key == null) {
                continue;
            }
            AutoSource source = resolveSource(component);
            if (source == null) {
                manual.add(key);
                continue;
            }
            Aggregate aggregate = source == AutoSource.EXAM ? examAgg : submissionAgg;
            if (aggregate != null) {
                gradeService.upsertItem(policy.getId(), studentId, key,
                        aggregate.score(), aggregate.rawScore(), aggregate.sourceId(),
                        null, AUTO_REMARK_PREFIX + "：" + aggregate.remark());
                synced++;
            } else if (clearAutoRow(policy.getId(), studentId, key)) {
                // 来源数据消失且旧值确由本组件写入：清空分数，避免遗留陈旧成绩参与加权。
                cleared++;
            }
        }
        if (!manual.isEmpty()) {
            notes.add("维度 " + String.join("、", manual) + " 无自动来源，需教师手工录入");
        }
        return new GradeSyncResultVO(synced, cleared, manual, notes);
    }

    /**
     * 重算某课程下全部在读学生的自动维度。
     *
     * @param courseId 课程ID
     * @return 汇总统计
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> syncCourse(Long courseId) {
        if (courseId == null) {
            return Map.of("students", 0, "syncedDimensions", 0);
        }
        List<Long> studentIds = listEnrolledStudentIds(courseId);
        int synced = 0;
        int cleared = 0;
        for (Long studentId : studentIds) {
            GradeSyncResultVO result = syncStudentCourse(studentId, courseId);
            synced += result.getSyncedDimensions();
            cleared += result.getClearedDimensions();
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("courseId", courseId);
        summary.put("students", studentIds.size());
        summary.put("syncedDimensions", synced);
        summary.put("clearedDimensions", cleared);
        return summary;
    }

    // ==================== 维度匹配 ====================

    /**
     * 判定方案维度对应的自动来源：{@code source} 优先，缺失时按 {@code key} 别名回退。
     *
     * @return 来源类型；无自动来源时返回 null（该维度交教师手工录入）
     */
    AutoSource resolveSource(Map<String, Object> component) {
        if (component == null) {
            return null;
        }
        String source = text(component.get("source"));
        if (source != null) {
            AutoSource hit = SOURCE_ALIASES.get(source.toLowerCase(Locale.ROOT));
            if (hit != null) {
                return hit;
            }
        }
        String key = text(component.get("key"));
        if (key == null) {
            return null;
        }
        return KEY_ALIASES.get(key.toLowerCase(Locale.ROOT));
    }

    // ==================== 聚合 ====================

    /**
     * 作业维度聚合：同任务取最新一次已批改提交，跨任务取百分比算术平均。
     */
    Aggregate aggregateSubmission(Long studentId, Long courseId) {
        List<Task> tasks = taskMapper.selectList(new LambdaQueryWrapper<Task>()
                .eq(Task::getCourseId, courseId));
        if (tasks == null || tasks.isEmpty()) {
            return null;
        }
        List<Task> assignmentTasks = new ArrayList<>();
        for (Task task : tasks) {
            if (task != null && task.getId() != null
                    && TASK_TYPE_ASSIGNMENT.equalsIgnoreCase(task.getTaskType())) {
                assignmentTasks.add(task);
            }
        }
        if (assignmentTasks.isEmpty()) {
            return null;
        }
        Map<Long, Task> taskById = new HashMap<>();
        for (Task task : assignmentTasks) {
            taskById.put(task.getId(), task);
        }

        List<Submission> submissions = submissionMapper.selectList(new LambdaQueryWrapper<Submission>()
                .in(Submission::getTaskId, taskById.keySet())
                .eq(Submission::getStudentId, studentId)
                .eq(Submission::getStatus, SubmissionStatus.GRADED));
        if (submissions == null || submissions.isEmpty()) {
            return null;
        }

        // 同一任务多次提交只取最新一次已批改，避免重做把历史成绩重复计入。
        Map<Long, Submission> latestByTask = new HashMap<>();
        for (Submission submission : submissions) {
            if (submission == null || submission.getTaskId() == null) {
                continue;
            }
            Submission current = latestByTask.get(submission.getTaskId());
            if (current == null || isLaterSubmission(submission, current)) {
                latestByTask.put(submission.getTaskId(), submission);
            }
        }

        BigDecimal percentSum = BigDecimal.ZERO;
        BigDecimal rawSum = BigDecimal.ZERO;
        int counted = 0;
        Long latestSourceId = null;
        LocalDateTime latestAt = null;
        for (Submission submission : latestByTask.values()) {
            Task task = taskById.get(submission.getTaskId());
            if (task == null || task.getMaxScore() == null
                    || task.getMaxScore().compareTo(BigDecimal.ZERO) <= 0
                    || submission.getScore() == null) {
                continue;
            }
            BigDecimal percent = submission.getScore()
                    .divide(task.getMaxScore(), 4, RoundingMode.HALF_UP)
                    .multiply(new BigDecimal("100"));
            percentSum = percentSum.add(percent);
            rawSum = rawSum.add(submission.getScore());
            counted++;
            if (latestAt == null || (submission.getGradedAt() != null && submission.getGradedAt().isAfter(latestAt))) {
                latestAt = submission.getGradedAt();
                latestSourceId = submission.getId();
            }
        }
        if (counted == 0) {
            return null;
        }
        BigDecimal divisor = BigDecimal.valueOf(counted);
        return new Aggregate(
                percentSum.divide(divisor, 2, RoundingMode.HALF_UP),
                rawSum.divide(divisor, 2, RoundingMode.HALF_UP),
                latestSourceId,
                AutoSource.SUBMISSION.getLabel() + "维度按 " + counted + " 个任务已批改提交的最新一次平均");
    }

    /**
     * 考试维度聚合：同卷取最新一场已判分，跨卷取百分比算术平均。
     */
    Aggregate aggregateExam(Long studentId, Long courseId) {
        List<ExamPaper> papers = examPaperMapper.selectList(new LambdaQueryWrapper<ExamPaper>()
                .eq(ExamPaper::getCourseId, courseId));
        if (papers == null || papers.isEmpty()) {
            return null;
        }
        List<Long> paperIds = new ArrayList<>();
        for (ExamPaper paper : papers) {
            if (paper != null && paper.getId() != null) {
                paperIds.add(paper.getId());
            }
        }
        if (paperIds.isEmpty()) {
            return null;
        }
        List<ExamSession> sessions = examSessionMapper.selectList(new LambdaQueryWrapper<ExamSession>()
                .in(ExamSession::getExamPaperId, paperIds)
                .eq(ExamSession::getStudentId, studentId)
                .eq(ExamSession::getStatus, ExamSessionStatus.GRADED));
        if (sessions == null || sessions.isEmpty()) {
            return null;
        }

        Map<Long, ExamSession> latestByPaper = new HashMap<>();
        for (ExamSession session : sessions) {
            if (session == null || session.getExamPaperId() == null) {
                continue;
            }
            ExamSession current = latestByPaper.get(session.getExamPaperId());
            if (current == null || isLaterSession(session, current)) {
                latestByPaper.put(session.getExamPaperId(), session);
            }
        }

        BigDecimal percentSum = BigDecimal.ZERO;
        BigDecimal rawSum = BigDecimal.ZERO;
        int counted = 0;
        Long latestSourceId = null;
        LocalDateTime latestAt = null;
        for (ExamSession session : latestByPaper.values()) {
            if (session.getPercentage() == null) {
                continue;
            }
            percentSum = percentSum.add(session.getPercentage());
            rawSum = rawSum.add(session.getTotalScore() == null ? BigDecimal.ZERO : session.getTotalScore());
            counted++;
            if (latestAt == null || (session.getSubmitTime() != null && session.getSubmitTime().isAfter(latestAt))) {
                latestAt = session.getSubmitTime();
                latestSourceId = session.getId();
            }
        }
        if (counted == 0) {
            return null;
        }
        BigDecimal divisor = BigDecimal.valueOf(counted);
        return new Aggregate(
                percentSum.divide(divisor, 2, RoundingMode.HALF_UP),
                rawSum.divide(divisor, 2, RoundingMode.HALF_UP),
                latestSourceId,
                AutoSource.EXAM.getLabel() + "维度按 " + counted + " 场已判分会话的最新一次平均");
    }

    /**
     * 清空「自动汇总」写入的旧值。
     *
     * <p>只在既有行确由本组件写入时才清空：教师手工录入的分数口径由教师决定，
     * 自动汇总无权覆盖。普通 update 语义会忽略 {@code null} 字段导致旧值残留，故这里显式 set。</p>
     *
     * @return 是否发生了清空
     */
    private boolean clearAutoRow(Long policyId, Long studentId, String componentKey) {
        GradeItem existing = gradeItemMapper.selectOne(new LambdaQueryWrapper<GradeItem>()
                .eq(GradeItem::getPolicyId, policyId)
                .eq(GradeItem::getStudentId, studentId)
                .eq(GradeItem::getComponentKey, componentKey));
        if (existing == null || !isAutoRemark(existing.getRemark())) {
            return false;
        }
        gradeItemMapper.update(null, new LambdaUpdateWrapper<GradeItem>()
                .eq(GradeItem::getPolicyId, policyId)
                .eq(GradeItem::getStudentId, studentId)
                .eq(GradeItem::getComponentKey, componentKey)
                .set(GradeItem::getScore, null)
                .set(GradeItem::getRawScore, null)
                .set(GradeItem::getSourceId, null)
                .set(GradeItem::getRemark, AUTO_REMARK_PREFIX + "：暂无来源数据"));
        return true;
    }

    /** 判定备注是否为自动汇总写入。 */
    static boolean isAutoRemark(String remark) {
        return remark != null && remark.startsWith(AUTO_REMARK_PREFIX);
    }

    // ==================== 辅助 ====================

    /** 取课程在读学生ID（选课口径与 {@code hasApprovedEnrollment} 一致）。 */
    private List<Long> listEnrolledStudentIds(Long courseId) {
        List<CourseEnrollment> enrollments = courseEnrollmentMapper.selectList(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getIsActive, true)
                        .eq(CourseEnrollment::getApprovalStatus, ENROLLMENT_APPROVED));
        List<Long> ids = new ArrayList<>();
        if (enrollments == null) {
            return ids;
        }
        for (CourseEnrollment enrollment : enrollments) {
            if (enrollment != null && enrollment.getStudentId() != null) {
                ids.add(enrollment.getStudentId());
            }
        }
        return ids;
    }

    private List<Map<String, Object>> parseComponents(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<Map<String, Object>> parsed = objectMapper.readValue(json,
                    new TypeReference<List<Map<String, Object>>>() {});
            return parsed == null ? List.of() : parsed;
        } catch (Exception e) {
            log.error("成绩方案构成项解析失败，跳过自动汇总: {}", e.getMessage());
            return List.of();
        }
    }

    private static String text(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    /**
     * 提交新旧判定：已批改时间较晚者更新，缺失时按ID兜底。
     *
     * <p>包级可见而非 private：这是「同一任务多次提交只取最新一次」的核心语义，
     * 各时间组合（缺失、相同、早于、晚于）都值得直接钉住，靠聚合链路间接覆盖会漏分支。</p>
     */
    static boolean isLaterSubmission(Submission candidate, Submission current) {
        if (candidate.getGradedAt() == null) {
            return current.getGradedAt() == null
                    && candidate.getId() != null && current.getId() != null
                    && candidate.getId() > current.getId();
        }
        if (current.getGradedAt() == null) {
            return true;
        }
        if (candidate.getGradedAt().isAfter(current.getGradedAt())) {
            return true;
        }
        if (candidate.getGradedAt().isEqual(current.getGradedAt())) {
            return candidate.getId() != null && current.getId() != null
                    && candidate.getId() > current.getId();
        }
        return false;
    }

    /**
     * 会话新旧判定：交卷时间较晚者更新，缺失时按ID兜底。
     *
     * <p>包级可见而非 private：与 {@link #isLaterSubmission} 同理，「同一试卷多次作答只取最新一场」
     * 的各时间组合需要直接单测。</p>
     */
    static boolean isLaterSession(ExamSession candidate, ExamSession current) {
        if (candidate.getSubmitTime() == null) {
            return current.getSubmitTime() == null
                    && candidate.getId() != null && current.getId() != null
                    && candidate.getId() > current.getId();
        }
        if (current.getSubmitTime() == null) {
            return true;
        }
        if (candidate.getSubmitTime().isAfter(current.getSubmitTime())) {
            return true;
        }
        if (candidate.getSubmitTime().isEqual(current.getSubmitTime())) {
            return candidate.getId() != null && current.getId() != null
                    && candidate.getId() > current.getId();
        }
        return false;
    }

    /** 聚合结果。 */
    record Aggregate(BigDecimal score, BigDecimal rawScore, Long sourceId, String remark) {
    }
}
