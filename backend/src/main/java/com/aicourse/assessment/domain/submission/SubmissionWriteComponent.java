package com.aicourse.assessment.domain.submission;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.persistence.JsonUtils;
import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.course.domain.TaskService;
import com.aicourse.course.domain.chapter.ChapterItemProgressComponent;
import com.aicourse.enrollment.domain.TeachingClassSnapshotResolver;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 提交写组件：提交/草稿/重交/退回 四类写操作 + 逾期扣分共享解析。
 * <p>拆分自原 SubmissionServiceImpl（2026-08-29），组件持有 SubmissionMapper 直接落库（替代 this.getById/save/updateById）。</p>
 */
@Slf4j
@Component
public class SubmissionWriteComponent {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final SubmissionMapper submissionMapper;
    private final TaskService taskService;
    private final SubmissionJsonComponent jsonSupport;
    private final TeachingClassSnapshotResolver teachingClassSnapshotResolver;
    private final SubmissionSubmitGuard submitGuard;
    private final ChapterItemProgressComponent chapterItemProgress;
    private final Counter submissionsCreated;

    public SubmissionWriteComponent(SubmissionMapper submissionMapper,
                                    @Lazy TaskService taskService,
                                    SubmissionJsonComponent jsonSupport,
                                    TeachingClassSnapshotResolver teachingClassSnapshotResolver,
                                    SubmissionSubmitGuard submitGuard,
                                    @Lazy ChapterItemProgressComponent chapterItemProgress,
                                    MeterRegistry meterRegistry) {
        this.submissionMapper = submissionMapper;
        this.taskService = taskService;
        this.jsonSupport = jsonSupport;
        this.teachingClassSnapshotResolver = teachingClassSnapshotResolver;
        this.submitGuard = submitGuard;
        this.chapterItemProgress = chapterItemProgress;
        this.submissionsCreated = Counter.builder("aicourse_submissions_created_total")
                .description("作业正式提交（含草稿转正）累计次数")
                .register(meterRegistry);
    }

    /**
     * 提交作业（含逾期判断、提交次数上限、草稿转正）。
     * <p>Q-02 并发去重：整段读改写序列由 {@link SubmissionSubmitGuard} 按
     * {@code lock:submit:{taskId}:{studentId}} 互斥，并发重复立刻 409 而非撞库唯一键。</p>
     */
    public Submission submitAssignment(Long taskId, Long studentId, String content, List<String> fileUrls) {
        try (SubmissionSubmitGuard.Lease lease = submitGuard.acquire(taskId, studentId)) {
            return doSubmitAssignment(taskId, studentId, content, fileUrls);
        }
    }

    private Submission doSubmitAssignment(Long taskId, Long studentId, String content, List<String> fileUrls) {
        log.info("提交提交");

        // 检查任务是否存在
        Task task = taskService.getById(taskId);
        if (task == null) {
            throw new BusinessException("作业任务不存在");
        }
        if (!Boolean.TRUE.equals(task.getIsPublished())) {
            throw new BusinessException("该作业尚未发布");
        }

        // 统计"正式提交"次数（草稿不计入），用于提交次数上限判断与尝试序号
        LambdaQueryWrapper<Submission> submittedWrapper = new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, taskId)
                .eq(Submission::getStudentId, studentId)
                .ne(Submission::getStatus, SubmissionStatus.DRAFT);
        long submittedCount = submissionMapper.selectCount(submittedWrapper);

        // 提交次数上限（maxSubmissions > 0 时生效），对标超星可配提交上限
        Integer maxSubmissions = task.getMaxSubmissions();
        if (maxSubmissions != null && maxSubmissions > 0 && submittedCount >= maxSubmissions) {
            throw new BusinessException("已达到最大提交次数限制（" + maxSubmissions + "次），无法再次提交");
        }

        // 判断是否逾期
        LocalDateTime now = LocalDateTime.now();
        boolean isLate = false;
        BigDecimal latePenalty = BigDecimal.ZERO;

        if (task.getDueDate() != null && now.isAfter(task.getDueDate())) {
            isLate = true;
            // 计算逾期天数
            long lateDays = ChronoUnit.DAYS.between(task.getDueDate().toLocalDate(), now.toLocalDate());
            if (lateDays < 1) lateDays = 1; // 至少算1天

            // 可配逾期策略：latePenaltyPerDay 为百分比（如10=10%/天），null 时使用默认 10%
            BigDecimal maxScore = task.getMaxScore() != null ? task.getMaxScore() : new BigDecimal("100");
            latePenalty = maxScore.multiply(resolveLateRate(task)).multiply(BigDecimal.valueOf(lateDays));
            // 不超过满分
            if (latePenalty.compareTo(maxScore) > 0) {
                latePenalty = maxScore;
            }
            latePenalty = latePenalty.setScale(2, RoundingMode.HALF_UP);
        }

        // 逾期策略：allow_late 显式关闭时，过截止即拒收（缺省 null 视为允许，保持历史作业可交）
        if (isLate && Boolean.FALSE.equals(task.getAllowLate())) {
            throw new BusinessException("已过截止时间，且该作业不允许逾期提交");
        }

        // 复用该学生的草稿行转为正式提交（避免草稿+正式双行），否则新建
        LambdaQueryWrapper<Submission> draftWrapper = new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, taskId)
                .eq(Submission::getStudentId, studentId)
                .eq(Submission::getStatus, SubmissionStatus.DRAFT)
                .last("LIMIT 1");
        Submission draft = submissionMapper.selectOne(draftWrapper, false);

        // 草稿已预占下一次尝试号（见 saveDraft），转正必须沿用它；否则取当前最大尝试号 + 1。
        // 若仍按 submittedCount + 1 计算，已有提交 1 + 草稿 2 时会与草稿撞号，V24 唯一键直接拒绝。
        int attemptNumber = draft != null && draft.getAttemptNumber() != null
                ? draft.getAttemptNumber()
                : resolveNextAttemptNumber(taskId, studentId);

        Submission submission;
        if (draft != null) {
            submission = draft;
        } else {
            submission = new Submission();
            submission.setTaskId(taskId);
            submission.setStudentId(studentId);
            // WP7 快照：从成员关系解析，不从请求体信任；转班后历史提交不漂移
            submission.setTeachingClassId(
                    teachingClassSnapshotResolver.resolveTeachingClassId(studentId, task.getCourseId()));
        }
        submission.setContent(content);
        if (fileUrls != null && !fileUrls.isEmpty()) {
            submission.setFileUrls(serializeFileUrls(fileUrls));
        } else if (draft != null) {
            submission.setFileUrls(draft.getFileUrls()); // 正式提交未带新附件时保留草稿期附件
        }
        submission.setStatus(SubmissionStatus.SUBMITTED);
        List<String> effectiveFiles = fileUrls != null && !fileUrls.isEmpty()
                ? fileUrls
                : parseFileUrls(submission.getFileUrls());
        assertSubmissionFormat(task, submission.getContent(), effectiveFiles);
        submission.setSubmittedAt(now);
        submission.setAttemptNumber(attemptNumber);
        submission.setIsLate(isLate);
        submission.setLatePenalty(latePenalty);
        submission.setMaxScore(task.getMaxScore());
        submission.setViewCount(draft != null ? (draft.getViewCount() != null ? draft.getViewCount() : 0) : 0);

        if (draft != null) {
            submissionMapper.updateById(submission);
        } else {
            submissionMapper.insert(submission);
        }
        submissionsCreated.increment();
        // V47：作业型任务点「提交即完成」——完成态统一落 chapter_item_progress（唯一完成态真相源）
        chapterItemProgress.markAssignmentSubmitted(studentId, taskId);
        return submission;
    }

    /**
     * 保存作业草稿（对标超星：可先存草稿再正式提交）
     * 每位学生每任务仅保留一份草稿，重复保存覆盖。
     * <p>Q-02：与正式提交共用同一把 (taskId, studentId) 锁 —— 二者操作的是同一组行
     * （草稿转正复用草稿行），并发下若各持不同锁仍会分裂出双行。</p>
     */
    public Submission saveDraft(Long taskId, Long studentId, String content, List<String> fileUrls) {
        return saveDraft(taskId, studentId, content, fileUrls, null);
    }

    public Submission saveDraft(Long taskId, Long studentId, String content, List<String> fileUrls,
                                Map<Long, String> answers) {
        try (SubmissionSubmitGuard.Lease lease = submitGuard.acquire(taskId, studentId)) {
            return doSaveDraft(taskId, studentId, content, fileUrls, answers);
        }
    }

    private Submission doSaveDraft(Long taskId, Long studentId, String content, List<String> fileUrls,
                                   Map<Long, String> answers) {
        log.info("保存提交");

        Task task = taskService.getById(taskId);
        if (task == null) {
            throw new BusinessException("作业任务不存在");
        }
        if (!Boolean.TRUE.equals(task.getIsPublished())) {
            throw new BusinessException("该作业尚未发布");
        }

        LambdaQueryWrapper<Submission> draftWrapper = new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, taskId)
                .eq(Submission::getStudentId, studentId)
                .eq(Submission::getStatus, SubmissionStatus.DRAFT)
                .last("LIMIT 1");
        Submission draft = submissionMapper.selectOne(draftWrapper, false);
        if (draft == null) {
            draft = new Submission();
            draft.setTaskId(taskId);
            draft.setStudentId(studentId);
            draft.setStatus(SubmissionStatus.DRAFT);
            draft.setViewCount(0);
            // 草稿预占“当前最大尝试号 + 1”，避免与已提交记录撞 attempt_number（V24 唯一键）
            draft.setAttemptNumber(resolveNextAttemptNumber(taskId, studentId));
            // WP7 快照：草稿创建时即归属当时的教学班，转正后不再改写
            draft.setTeachingClassId(
                    teachingClassSnapshotResolver.resolveTeachingClassId(studentId, task.getCourseId()));
        }
        draft.setContent(content);
        // 草稿覆盖式保存：空列表表示学生移除了全部附件，必须落空，否则刷新后又「复活」。
        draft.setFileUrls(serializeFileUrls(fileUrls == null ? List.of() : fileUrls));
        if (answers != null) {
            draft.setSubmissionData(writeDraftAnswers(draft.getSubmissionData(), answers));
        }
        draft.setMaxScore(task.getMaxScore());
        if (draft.getId() == null) {
            submissionMapper.insert(draft);
        } else {
            submissionMapper.updateById(draft);
        }
        return draft;
    }

    /** 草稿按题作答写入 submission_data.answers，保留 reviewCount 等既有键。 */
    private String writeDraftAnswers(String existing, Map<Long, String> answers) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (existing != null && !existing.isBlank()) {
            try {
                Map<String, Object> parsed = JSON.readValue(existing, new TypeReference<Map<String, Object>>() {});
                if (parsed != null) {
                    payload.putAll(parsed);
                }
            } catch (Exception e) {
                log.warn("草稿载荷解析失败，按空对象重建: {}", e.getMessage());
            }
        }
        payload.put("answers", answers);
        try {
            return JSON.writeValueAsString(payload);
        } catch (Exception e) {
            throw new BusinessException("草稿保存失败");
        }
    }

    /**
     * 下一次尝试号：取该学生该任务所有记录（含草稿）的最大 attempt_number + 1。
     * 不按 formal 提交数 + 1 计算，避免有空洞或草稿占号时与 V24 唯一键冲突。
     */
    private int resolveNextAttemptNumber(Long taskId, Long studentId) {
        Submission latest = submissionMapper.selectOne(new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, taskId)
                .eq(Submission::getStudentId, studentId)
                .orderByDesc(Submission::getAttemptNumber)
                .last("LIMIT 1"), false);
        return latest == null || latest.getAttemptNumber() == null ? 1 : latest.getAttemptNumber() + 1;
    }

    /**
     * 解析逾期扣分比例（小数）：latePenaltyPerDay 为百分比存储（如10=10%/天），null 时用默认 10%
     */
    public BigDecimal resolveLateRate(Task task) {
        if (task.getLatePenaltyPerDay() != null) {
            return task.getLatePenaltyPerDay().divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        }
        return new BigDecimal("0.1");
    }

    /**
     * 附件以 JSON 数组落库：{@code submissions.file_urls} 是 JSON 列，
     * 逗号串会触发 MySQL ERROR 3140（Invalid JSON text），导致带附件提交直接 500。
     */
    private String serializeFileUrls(List<String> fileUrls) {
        return JsonUtils.toJson(fileUrls);
    }

    /**
     * 提交格式校验：{@code task.submissionFormat} 原本只存不用，教师写了要求也不生效。
     *
     * <p>口径：逗号/顿号/空格分隔的允许形式；{@code TEXT}（或「文本」）表示允许在线文本作答，
     * {@code FILE} 表示附件不限后缀，{@code BOTH} 表示文本与附件皆可（提交方式枚举），
     * 其余按文件后缀匹配（PDF、DOCX…），空表示不限。只要文本或任一附件命中即放行，
     * 避免「要求 PDF 但学生附了 zip 说明」被一刀切拒收。</p>
     */
    private void assertSubmissionFormat(Task task, String content, List<String> fileUrls) {
        String format = task.getSubmissionFormat();
        if (format == null || format.isBlank()) {
            return;
        }
        List<String> tokens = new java.util.ArrayList<>();
        for (String raw : format.split("[,，、/;；\\s]+")) {
            String token = raw.trim().toUpperCase(java.util.Locale.ROOT);
            if (token.startsWith(".")) {
                token = token.substring(1);
            }
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        if (tokens.isEmpty()) {
            return;
        }
        // BOTH 是「提交方式」枚举（文本 + 附件），不是文件后缀：命中即不限格式。
        // 不识别它会让 submission_format='BOTH' 的作业把任何作答都判成「格式不符」
        // （2026-12-06 全栈 e2e 实测：I1/B4/B5 全部 400）。
        if (tokens.contains("BOTH")) {
            return;
        }
        boolean allowsText = tokens.contains("TEXT") || tokens.contains("文本");
        if (allowsText && content != null && !content.isBlank()) {
            return;
        }
        if (tokens.contains("FILE") && fileUrls != null && !fileUrls.isEmpty()) {
            return;
        }
        for (String url : fileUrls == null ? List.<String>of() : fileUrls) {
            String ext = fileExtensionOf(url);
            if (!ext.isEmpty() && tokens.contains(ext)) {
                return;
            }
        }
        throw new BusinessException("提交格式不符合要求：允许 "
                + String.join(" / ", tokens)
                + (allowsText ? "（可直接在线文本作答）" : ""));
    }

    private List<String> parseFileUrls(String fileUrlsJson) {
        if (fileUrlsJson == null || fileUrlsJson.isBlank()) {
            return List.of();
        }
        try {
            com.fasterxml.jackson.databind.JsonNode node = jsonSupport.readTree(fileUrlsJson);
            if (node == null || !node.isArray()) {
                return List.of();
            }
            List<String> urls = new java.util.ArrayList<>();
            for (com.fasterxml.jackson.databind.JsonNode item : node) {
                if (item != null && item.isTextual()) {
                    urls.add(item.asText());
                }
            }
            return urls;
        } catch (Exception e) {
            log.warn("解析提交附件列表失败，按无附件处理: {}", e.getMessage());
            return List.of();
        }
    }

    /** URL → 小写后缀（去 query/fragment）；无后缀返回空串。 */
    private String fileExtensionOf(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String path = url;
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        int fragment = path.indexOf('#');
        if (fragment >= 0) {
            path = path.substring(0, fragment);
        }
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 重新提交。
     * <p>Q-02：锁键由既有行反推 (taskId, studentId)，与正式提交同一命名空间 —— 重交同样在
     * 「查次数上限 → 插新 attempt 行」的读改写窗口内，不放锁会被 maxSubmissions 绕过。</p>
     */
    public Submission resubmit(Long submissionId, String content, List<String> fileUrls) {
        Submission existing = submissionMapper.selectById(submissionId);
        if (existing == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "提交记录不存在");
        }
        try (SubmissionSubmitGuard.Lease lease =
                     submitGuard.acquire(existing.getTaskId(), existing.getStudentId())) {
            return doResubmit(existing, content, fileUrls);
        }
    }

    private Submission doResubmit(Submission existing, String content, List<String> fileUrls) {
        // T-03：重交只认 RETURNED（与状态机一致）；SUBMITTED 未批改不算「退回重做」
        if (!SubmissionStatus.RETURNED.equals(existing.getStatus())) {
            throw new BusinessException("当前状态不允许重新提交");
        }

        // 获取任务信息判断逾期；任务已下架则不允许再交
        Task task = taskService.getById(existing.getTaskId());
        if (task == null || !Boolean.TRUE.equals(task.getIsPublished())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "作业已关闭，无法重交");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean isLate = false;
        BigDecimal latePenalty = BigDecimal.ZERO;

        if (task != null && task.getDueDate() != null && now.isAfter(task.getDueDate())) {
            isLate = true;
            long lateDays = ChronoUnit.DAYS.between(task.getDueDate().toLocalDate(), now.toLocalDate());
            if (lateDays < 1) lateDays = 1;
            BigDecimal maxScore = task.getMaxScore() != null ? task.getMaxScore() : new BigDecimal("100");
            latePenalty = maxScore.multiply(resolveLateRate(task))
                    .multiply(BigDecimal.valueOf(lateDays));
            if (latePenalty.compareTo(maxScore) > 0) {
                latePenalty = maxScore;
            }
            latePenalty = latePenalty.setScale(2, RoundingMode.HALF_UP);
        }

        // 重交也受任务最大提交次数约束（草稿不计入正式尝试数）
        LambdaQueryWrapper<Submission> submittedWrapper = new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, existing.getTaskId())
                .eq(Submission::getStudentId, existing.getStudentId())
                .ne(Submission::getStatus, SubmissionStatus.DRAFT);
        long submittedCount = submissionMapper.selectCount(submittedWrapper);
        Integer maxSubmissions = task != null ? task.getMaxSubmissions() : null;
        if (maxSubmissions != null && maxSubmissions > 0 && submittedCount >= maxSubmissions) {
            throw new BusinessException("已达到最大提交次数限制（" + maxSubmissions + "次），无法再次提交");
        }

        // 有草稿时直接复用草稿行（草稿已预占下一次尝试号），否则新建记录
        LambdaQueryWrapper<Submission> draftWrapper = new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, existing.getTaskId())
                .eq(Submission::getStudentId, existing.getStudentId())
                .eq(Submission::getStatus, SubmissionStatus.DRAFT)
                .last("LIMIT 1");
        Submission draft = submissionMapper.selectOne(draftWrapper, false);

        Submission newSubmission;
        if (draft != null) {
            newSubmission = draft;
        } else {
            newSubmission = new Submission();
            newSubmission.setTaskId(existing.getTaskId());
            newSubmission.setStudentId(existing.getStudentId());
            // WP7 快照：重交是新记录，同样按当前成员关系解析（task 可能已被删，此时快照留空）
            newSubmission.setTeachingClassId(task != null
                    ? teachingClassSnapshotResolver.resolveTeachingClassId(existing.getStudentId(), task.getCourseId())
                    : null);
            newSubmission.setAttemptNumber(resolveNextAttemptNumber(existing.getTaskId(), existing.getStudentId()));
        }
        newSubmission.setContent(content);
        if (fileUrls != null && !fileUrls.isEmpty()) {
            newSubmission.setFileUrls(serializeFileUrls(fileUrls));
        } else if (draft != null) {
            newSubmission.setFileUrls(draft.getFileUrls()); // 未带新附件时保留草稿期附件
        }
        newSubmission.setStatus(SubmissionStatus.RESUBMITTED);
        if (task != null) {
            assertSubmissionFormat(task, newSubmission.getContent(),
                    parseFileUrls(newSubmission.getFileUrls()));
        }
        newSubmission.setSubmittedAt(now);
        newSubmission.setIsLate(isLate);
        newSubmission.setLatePenalty(latePenalty);
        newSubmission.setMaxScore(task != null ? task.getMaxScore() : existing.getMaxScore());
        newSubmission.setViewCount(draft != null && draft.getViewCount() != null ? draft.getViewCount() : 0);

        if (draft != null) {
            submissionMapper.updateById(newSubmission);
        } else {
            submissionMapper.insert(newSubmission);
        }
        return newSubmission;
    }

    /**
     * 退回作业（记录退回原因到feedback字段）
     */
    public Submission returnSubmission(Long submissionId, String reason) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BusinessException("提交记录不存在");
        }
        // T-02：草稿未提交，退回没有语义
        if (SubmissionStatus.DRAFT.equals(submission.getStatus())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "草稿尚未提交，不能退回");
        }
        if (SubmissionStatus.GRADED.equals(submission.getStatus())) {
            throw new BusinessException("已评分的作业无法退回");
        }

        submission.setStatus(SubmissionStatus.RETURNED);
        // 将退回原因写入feedback字段作为returnReason
        String returnReason = reason != null ? reason : "未填写退回原因";
        submission.setFeedback(returnReason);
        submission.setReturnedAt(LocalDateTime.now());
        // 在submissionData中记录退回元数据
        String existingData = submission.getSubmissionData() != null ? submission.getSubmissionData() : "{}";
        String updatedData = jsonSupport.updateJsonField(existingData, "returnReason", returnReason);
        updatedData = jsonSupport.updateJsonField(updatedData, "returnedAt", LocalDateTime.now().toString());
        submission.setSubmissionData(updatedData);
        submissionMapper.updateById(submission);

        return submission;
    }
}
