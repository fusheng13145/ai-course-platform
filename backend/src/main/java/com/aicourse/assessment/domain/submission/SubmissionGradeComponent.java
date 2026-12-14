package com.aicourse.assessment.domain.submission;

import com.aicourse.identity.api.TeacherController;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.persistence.JsonUtils;
import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.assessment.model.command.RubricScoreDTO;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.course.model.TaskRubricCriterion;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.ai.infrastructure.rag.RagContract.RagSource;
import com.aicourse.assessment.infrastructure.SubmissionMapper;
import com.aicourse.ai.domain.AIService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.course.domain.TaskRubricService;
import com.aicourse.ai.domain.CourseEvidenceComponent;
import com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 提交评分组件：教师评分 / 教师端批改 / AI 智能评分 / 逾期扣分重算。
 * <p>拆分自原 SubmissionServiceImpl（2026-08-29）。注意：gradeSubmission 的 @Caching 缓存失效注解
 * 保留在门面委托方法上（Spring 缓存代理按方法拦截），本组件只承载业务逻辑。</p>
 */
@Slf4j
@Component
public class SubmissionGradeComponent {

    /** 少于该字数不调用模型：信息量不足时任何评分/亮点都缺乏证据。 */
    private static final int AI_MIN_ANSWER_CHARS = 30;
    /** 模型必须逐字引用学生原文，至少这么长才视为可核验。 */
    private static final int AI_MIN_EVIDENCE_CHARS = 6;

    private final SubmissionMapper submissionMapper;
    private final TaskService taskService;
    private final NotificationService notificationService;
    private final AIService aiService;
    private final SubmissionJsonComponent jsonSupport;
    private final SubmissionWriteComponent writeComponent;
    private final CourseEvidenceComponent evidence;
    private final GradeAutoRecalcComponent gradeAutoRecalc;
    private final TaskRubricService rubricService;

    /** 兼容旧测试的七参构造：无成绩汇总依赖时批改口径与历史完全一致。 */
    public SubmissionGradeComponent(SubmissionMapper submissionMapper,
                                    @Lazy TaskService taskService,
                                    NotificationService notificationService,
                                    AIService aiService,
                                    SubmissionJsonComponent jsonSupport,
                                    SubmissionWriteComponent writeComponent,
                                    CourseEvidenceComponent evidence) {
        this(submissionMapper, taskService, notificationService, aiService,
                jsonSupport, writeComponent, evidence, null, null);
    }

    public SubmissionGradeComponent(SubmissionMapper submissionMapper,
                                    @Lazy TaskService taskService,
                                    NotificationService notificationService,
                                    AIService aiService,
                                    SubmissionJsonComponent jsonSupport,
                                    SubmissionWriteComponent writeComponent,
                                    CourseEvidenceComponent evidence,
                                    GradeAutoRecalcComponent gradeAutoRecalc) {
        this(submissionMapper, taskService, notificationService, aiService,
                jsonSupport, writeComponent, evidence, gradeAutoRecalc, null);
    }

    @Autowired
    public SubmissionGradeComponent(SubmissionMapper submissionMapper,
                                    @Lazy TaskService taskService,
                                    NotificationService notificationService,
                                    AIService aiService,
                                    SubmissionJsonComponent jsonSupport,
                                    SubmissionWriteComponent writeComponent,
                                    CourseEvidenceComponent evidence,
                                    GradeAutoRecalcComponent gradeAutoRecalc,
                                    TaskRubricService rubricService) {
        this.submissionMapper = submissionMapper;
        this.taskService = taskService;
        this.notificationService = notificationService;
        this.aiService = aiService;
        this.jsonSupport = jsonSupport;
        this.writeComponent = writeComponent;
        this.evidence = evidence;
        this.gradeAutoRecalc = gradeAutoRecalc;
        this.rubricService = rubricService;
    }

    /**
     * 教师评分
     */
    public Submission gradeSubmission(Long submissionId, BigDecimal score, String feedback, Long graderId) {
        return gradeSubmission(submissionId, score, feedback, graderId, null);
    }

    /**
     * 教师评分（按题给分版）。
     *
     * @param questionScores 题目ID → 得分；非空时只允许覆盖主观题，总分改为逐题合计
     */
    public Submission gradeSubmission(Long submissionId, BigDecimal score, String feedback, Long graderId,
                                      Map<Long, BigDecimal> questionScores) {
        return gradeSubmission(submissionId, score, feedback, graderId, questionScores, null);
    }

    /**
     * 教师评分（量规给分版）：rubricScores 非空时以各分项合计作为总分，并写回 rubricGrade 明细。
     */
    public Submission gradeSubmissionWithRubric(Long submissionId, BigDecimal score, String feedback,
                                                Long graderId, List<RubricScoreDTO> rubricScores) {
        return gradeSubmission(submissionId, score, feedback, graderId, null, rubricScores);
    }

    private Submission gradeSubmission(Long submissionId, BigDecimal score, String feedback, Long graderId,
                                       Map<Long, BigDecimal> questionScores, List<RubricScoreDTO> rubricScores) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BusinessException("提交记录不存在");
        }
        // T-02：草稿未提交，不参与批改。否则教师可给一条学生还没交的记录打分并置 GRADED。
        if (SubmissionStatus.DRAFT.equals(submission.getStatus())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "草稿尚未提交，不能批改");
        }

        // P0-1：评分不得超过任务满分。GradeDTO 只能给外层护栏（0~1000），
        // 具体满分只有服务端拿得到；不在这里拦，100 分制会出现 999 分与 >100% 的百分比。
        // 注意：Submission.maxScore 是 @TableField(exist=false) 的展示字段，selectById 永不赋值；
        // 满分的唯一权威来源是 tasks.max_score，必须经 taskService 取，否则真实路径封顶恒被跳过。
        Task task = taskService.getById(submission.getTaskId());
        BigDecimal maxScore = task != null && task.getMaxScore() != null
                ? task.getMaxScore() : submission.getMaxScore();
        boolean perQuestion = questionScores != null && !questionScores.isEmpty();
        boolean perRubric = rubricScores != null && !rubricScores.isEmpty();
        if (perQuestion && perRubric) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "量规给分与按题给分不能同时使用");
        }
        if (!perQuestion && !perRubric && maxScore != null && maxScore.compareTo(BigDecimal.ZERO) > 0
                && score.compareTo(maxScore) > 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "分数不能超过满分 " + maxScore.stripTrailingZeros().toPlainString());
        }
        // 回填展示字段（不落库），使批改响应 VO 携带满分与百分比
        submission.setMaxScore(maxScore);

        // 按题给分：先回写逐题得分并重算总分，再叠加逾期扣分。
        String existingData = submission.getSubmissionData() != null ? submission.getSubmissionData() : "{}";
        BigDecimal baseScore = score;
        if (questionScores != null && !questionScores.isEmpty()) {
            QuestionScoreResult questionResult = applyQuestionScores(existingData, questionScores);
            existingData = questionResult.submissionData();
            baseScore = questionResult.totalScore();
            if (maxScore != null && maxScore.compareTo(BigDecimal.ZERO) > 0
                    && baseScore.compareTo(maxScore) > 0) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "逐题合计不能超过满分 " + maxScore.stripTrailingZeros().toPlainString());
            }
        }
        if (perRubric) {
            RubricScoreResult rubricResult = applyRubricScores(existingData, rubricScores, task);
            existingData = rubricResult.submissionData();
            baseScore = rubricResult.totalScore();
            if (maxScore != null && maxScore.compareTo(BigDecimal.ZERO) > 0
                    && baseScore.compareTo(maxScore) > 0) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "量规合计不能超过满分 " + maxScore.stripTrailingZeros().toPlainString());
            }
        }

        // 计算实际得分（扣除逾期扣分）
        BigDecimal finalScore = baseScore;
        if (Boolean.TRUE.equals(submission.getIsLate()) && submission.getLatePenalty() != null &&
                submission.getLatePenalty().compareTo(BigDecimal.ZERO) > 0) {
            finalScore = baseScore.subtract(submission.getLatePenalty());
            if (finalScore.compareTo(BigDecimal.ZERO) < 0) {
                finalScore = BigDecimal.ZERO;
            }
        }

        submission.setScore(finalScore);
        submission.setFeedback(feedback);
        submission.setGraderId(graderId);
        submission.setGradedAt(LocalDateTime.now());
        submission.setStatus(SubmissionStatus.GRADED);

        // 计算百分比（用已解析的任务满分；percentage 同为展示字段，不落库）
        if (maxScore != null && maxScore.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal percentage = finalScore.divide(maxScore, 4, RoundingMode.HALF_UP)
                    .multiply(new BigDecimal("100"))
                    .setScale(2, RoundingMode.HALF_UP);
            submission.setPercentage(percentage);
        }

        // 在submissionData中记录批阅次数（reviewCount）
        int currentReviewCount = jsonSupport.extractIntFromJson(existingData, "reviewCount");
        String updatedData = jsonSupport.updateJsonField(existingData, "reviewCount", String.valueOf(currentReviewCount + 1));
        updatedData = jsonSupport.updateJsonField(updatedData, "lastReviewAt", LocalDateTime.now().toString());
        updatedData = jsonSupport.updateJsonField(updatedData, "lastGraderId", String.valueOf(graderId));

        // 及格分自动打回：教师评分低于任务及格分时置 RETURNED，学生可重做。
        // 分数与教师评语仍保留，退回原因单列在 submissionData，避免覆盖评语。
        if (task != null && task.getPassScore() != null
                && finalScore.compareTo(task.getPassScore()) < 0) {
            String returnReason = "未达到及格分 "
                    + task.getPassScore().stripTrailingZeros().toPlainString() + "，已自动退回重做";
            submission.setStatus(SubmissionStatus.RETURNED);
            submission.setReturnedAt(LocalDateTime.now());
            updatedData = jsonSupport.updateJsonField(updatedData, "autoReturned", "true");
            updatedData = jsonSupport.updateJsonField(updatedData, "returnReason", returnReason);
        }
        submission.setSubmissionData(updatedData);

        submissionMapper.updateById(submission);

        // 修复 P1-1：作业批阅完成后自动通知学生（铃铛不再失效）
        try {
            notificationService.publishEvent(
                    new com.aicourse.communication.domain.NotificationEvent.SubmissionGraded(
                            submission.getStudentId(), task != null ? task.getTitle() : "", submission.getId()),
                    submission.getId() != null ? "SUBMISSION_GRADED:" + submission.getId() : null);
        } catch (RuntimeException e) {
            log.warn("作业批阅通知学生失败: submissionId={}", submissionId, e);
            // 通知失败不影响批阅主流程
        }

        // 批改落库后触发过程性成绩重算（P0-7）：作业分是成绩方案「作业」维度的来源。
        recalcGradeItems(submission, task);

        return submission;
    }

    /**
     * 量规给分：每个分项都必须给分且落在 0~分项满分内；总分=各分项合计。
     * 明细写回 {@code submission_data.rubricGrade.rows}，学生与教师均可逐项回看。
     */
    private RubricScoreResult applyRubricScores(String existingData, List<RubricScoreDTO> rubricScores, Task task) {
        if (rubricService == null || task == null || task.getId() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "量规服务不可用");
        }
        List<TaskRubricCriterion> criteria = rubricService.listByTask(task.getId());
        if (criteria == null || criteria.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该任务未配置评分量规");
        }
        Map<Long, BigDecimal> scoreByCriterion = new LinkedHashMap<>();
        Map<Long, String> commentByCriterion = new LinkedHashMap<>();
        for (RubricScoreDTO item : rubricScores) {
            if (item == null || item.getCriterionId() == null || item.getScore() == null) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "量规分项得分不能为空");
            }
            if (scoreByCriterion.put(item.getCriterionId(), item.getScore()) != null) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "量规分项 #" + item.getCriterionId() + " 重复给分");
            }
            if (item.getComment() != null && !item.getComment().isBlank()) {
                commentByCriterion.put(item.getCriterionId(), item.getComment().trim());
            }
        }
        if (scoreByCriterion.size() != criteria.size()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "量规分项与任务配置不一致");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (TaskRubricCriterion criterion : criteria) {
            BigDecimal value = scoreByCriterion.get(criterion.getId());
            if (value == null) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "请填写分项「" + criterion.getName() + "」的得分");
            }
            if (value.compareTo(BigDecimal.ZERO) < 0
                    || (criterion.getMaxScore() != null && value.compareTo(criterion.getMaxScore()) > 0)) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "分项「" + criterion.getName() + "」得分需在 0~"
                                + criterion.getMaxScore().stripTrailingZeros().toPlainString() + " 之间");
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("criterionId", criterion.getId());
            row.put("name", criterion.getName());
            row.put("maxScore", criterion.getMaxScore());
            row.put("score", value);
            String comment = commentByCriterion.get(criterion.getId());
            if (comment != null) {
                row.put("comment", comment);
            }
            rows.add(row);
            total = total.add(value);
        }
        Map<String, Object> rubricGrade = new LinkedHashMap<>();
        rubricGrade.put("rows", rows);
        rubricGrade.put("totalScore", total);
        Map<String, Object> data = jsonSupport.parseData(existingData);
        data.put("rubricGrade", rubricGrade);
        data.put("teacherScored", "true");
        return new RubricScoreResult(jsonSupport.serializeData(data), total);
    }

    private record RubricScoreResult(String submissionData, BigDecimal totalScore) {
    }

    /**
     * 把教师按题给分写回 {@code submission_data.questionGrade.rows}，返回逐题合计。
     * 只允许改主观题；客观题分数由自动判分产生，避免同一题出现两套口径。
     */
    @SuppressWarnings("unchecked")
    private QuestionScoreResult applyQuestionScores(String existingData, Map<Long, BigDecimal> questionScores) {
        Map<String, Object> data = jsonSupport.parseData(existingData);
        Object gradeObject = data.get("questionGrade");
        if (!(gradeObject instanceof Map<?, ?>)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该提交没有逐题判分明细，不能按题给分");
        }
        Map<String, Object> grade = (Map<String, Object>) gradeObject;
        Object rowsObject = grade.get("rows");
        if (!(rowsObject instanceof List<?>)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该提交没有逐题判分明细，不能按题给分");
        }
        List<Map<String, Object>> rows = (List<Map<String, Object>>) rowsObject;
        for (Map.Entry<Long, BigDecimal> entry : questionScores.entrySet()) {
            Map<String, Object> row = rows.stream()
                    .filter(item -> String.valueOf(item.get("questionId")).equals(String.valueOf(entry.getKey())))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ApiCode.BAD_REQUEST,
                            "题目 #" + entry.getKey() + " 不属于本次提交"));
            if (!Boolean.TRUE.equals(row.get("subjective"))) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "题目 #" + entry.getKey() + " 是客观题，由系统判分，不能单独改分");
            }
            BigDecimal fullScore = toDecimal(row.get("fullScore"));
            BigDecimal value = entry.getValue();
            if (value == null || value.compareTo(BigDecimal.ZERO) < 0
                    || (fullScore != null && value.compareTo(fullScore) > 0)) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "题目 #" + entry.getKey() + " 得分需在 0"
                                + (fullScore == null ? "" : "~" + fullScore.stripTrailingZeros().toPlainString())
                                + " 之间");
            }
            row.put("score", value);
            row.put("graded", true);
        }
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) {
            BigDecimal score = toDecimal(row.get("score"));
            if (score != null) {
                total = total.add(score);
            }
        }
        data.put("questionGrade", grade);
        data.put("teacherScored", "true");
        return new QuestionScoreResult(jsonSupport.serializeData(data), total);
    }

    private BigDecimal toDecimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                log.warn("分数值无法解析为数字，按缺失处理：{}", text);
                return null;
            }
        }
        return null;
    }

    private record QuestionScoreResult(String submissionData, BigDecimal totalScore) {
    }

    /**
     * 触发本次批改涉及的过程性成绩重算（P0-7）。
     *
     * <p>与考试判分同一口径：批改事务提交后再在独立事务里重算，批改响应不再被成绩聚合拖慢；
     * 汇总失败也不会把已经成功的批改标记成 rollback-only（早期直连汇总的隐患）。
     * 聚合规则仍只在 {@code GradeSyncComponent}，这里只负责「何时触发」。</p>
     */
    private void recalcGradeItems(Submission submission, Task task) {
        if (gradeAutoRecalc == null || submission == null
                || submission.getStudentId() == null || task == null || task.getCourseId() == null) {
            return;
        }
        gradeAutoRecalc.recalcAfterCommit(submission.getStudentId(), task.getCourseId());
    }

    /**
     * 教师端批改作业（TeacherController.gradeSubmission 业务下沉）。
     * <p>2026-11-14 P1-2 批阅语义统一：本路径此前「直写字段落库」，与
     * {@link #gradeSubmission}（逾期扣分/百分比/reviewCount/通知）行为分叉——同一教师批阅
     * 动作两条入口两种结果。现归属一致性校验通过后直接委托 {@link #gradeSubmission}，
     * 落库口径单一化。</p>
     */
    public Submission gradeSubmissionByTeacher(Long assignmentId, Long submissionId, Submission grade, Long graderId) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BusinessException("提交记录不存在");
        }
        if (!assignmentId.equals(submission.getTaskId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "提交记录不属于该作业");
        }
        return gradeSubmission(submissionId, grade.getScore(), grade.getFeedback(), graderId);
    }

    /**
     * AI智能评分（增强版：LLM 返回评分+评语并解析结构化分数）
     * <p>
     * 1) 构建结构化提示词要求 LLM 输出 JSON：{ "score": 85, "feedback": "...", "highlights": "...", "suggestions": "..." }
     * 2) 解析分数，存入 submissionData.aiSuggestedScore + aiSuggestedFeedback
     * 3) 教师可在批阅时参考 AI 建议分数，一键确认或人工调整
     */
    public Submission aiGradeSubmission(Long submissionId) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BusinessException("提交记录不存在");
        }
        if (submission.getContent() == null || submission.getContent().isEmpty()) {
            throw new BusinessException("提交内容为空，无法进行AI评分");
        }

        String answer = normalizeAnswer(submission.getContent());
        int answerChars = answer.codePointCount(0, answer.length());
        if (answerChars < AI_MIN_ANSWER_CHARS) {
            return markInsufficient(submission,
                    "学生作答仅 " + answerChars + " 字，信息不足，AI 未生成评分/亮点。请教师人工评阅。");
        }

        try {
            Task task = taskService.getById(submission.getTaskId());
            String maxScoreStr = task != null && task.getMaxScore() != null
                    ? task.getMaxScore().toString() : "100";
            String requirements = task != null && task.getRequirements() != null
                    ? task.getRequirements() : "无额外要求";

            // 课程证据：引擎召回资料 + 知识图谱命中知识点（任何一步失败都降级为空，不阻断批改）
            Long courseId = task != null ? task.getCourseId() : null;
            String taskTitle = task != null && task.getTitle() != null ? task.getTitle() : "";
            String evidenceQuery = (taskTitle + " " + requirements).trim();
            List<RagSource> sources = evidence.retrieve(evidenceQuery, courseId, 5);
            List<KnowledgePoint> points = evidence.loadPoints(courseId);
            List<KnowledgePoint> matched = evidence.matchPoints(points, evidenceQuery);

            StringBuilder evidenceContext = new StringBuilder();
            boolean hasEvidence = false;
            if (!sources.isEmpty()) {
                evidenceContext.append("\n【课程参考资料】\n").append(evidence.renderSources(sources));
                hasEvidence = true;
            }
            if (!matched.isEmpty()) {
                evidenceContext.append("\n【课程知识点（知识图谱）】\n").append(evidence.renderPoints(matched));
                hasEvidence = true;
            } else if (!points.isEmpty()) {
                String scope = evidence.scopeText(points);
                if (!scope.isBlank()) {
                    evidenceContext.append("\n【课程知识点范围】\n").append(scope).append('\n');
                    hasEvidence = true;
                }
            }
            if (hasEvidence) {
                evidenceContext.append("\n批改口径：以课程资料与知识点为准；学生答案覆盖要点计分，明显违背课程资料时扣分；"
                        + "资料未覆盖处按一般学科标准判断，不得臆造课程事实。\n");
            }

            // 结构化提示词：要求 LLM 返回 JSON，包含评分、评语、亮点、改进建议
            // 关键约束：作业要求/课程资料只是评分口径，学生答案才是唯一事实来源；
            // evidence 必须逐字引用学生原文，否则后端会丢弃整份 AI 建议。
            String prompt = "请以一位严格的大学教师身份批改以下学生作业，满分" + maxScoreStr + "分。\n"
                    + "【作业要求（仅用于判断对错，不是学生答案）】\n" + requirements + "\n"
                    + "【学生提交内容（唯一评分依据）】\n" + answer + "\n"
                    + evidenceContext
                    + "\n评分纪律：\n"
                    + "1. 只依据【学生提交内容】评分；不得把作业要求、课程资料或你的常识补充当成学生已写的内容。\n"
                    + "2. 学生没有写到的概念、步骤、结论，不得写入评语、亮点或建议。\n"
                    + "3. 若学生作答不足以判断，score 返回 null，并在 feedback 说明信息不足。\n"
                    + "4. evidence 必须逐字摘录【学生提交内容】中至少 " + AI_MIN_EVIDENCE_CHARS
                    + " 个连续字符；无法摘录则返回 null。\n"
                    + "\n请返回纯JSON（不要Markdown代码块）：\n"
                    + "{\n"
                    + "  \"score\": 数字分数(0-" + maxScoreStr + ")或null,\n"
                    + "  \"feedback\": \"总体评语（100字以内，必须能由学生答案支撑）\",\n"
                    + "  \"highlights\": \"亮点分析（50字以内，必须引用学生答案中的依据）\",\n"
                    + "  \"suggestions\": \"改进建议（100字以内）\",\n"
                    + "  \"evidence\": \"逐字摘录学生答案中的原文片段，无法摘录则为null\"\n"
                    + "}";

            String aiResponse = aiService.generateContent("homework_grading", prompt);

            // 解析 LLM 返回的 JSON
            BigDecimal aiScore = null;
            String aiFeedback = null;
            String highlights = null;
            String suggestions = null;
            String answerEvidence = null;
            try {
                // LLM 常把 JSON 包进 ```json 栅栏；不先剥壳就会解析失败并走到下面的"原始文本当评语"
                // 分支——那是把 ``` 连同栅栏一起存进学生可见的 aiFeedback，且分数丢失（DR-87 同族）。
                JsonNode root = jsonSupport.readTree(JsonUtils.extractJsonObject(aiResponse));
                if (root.has("score") && !root.get("score").isNull()) {
                    aiScore = new BigDecimal(root.get("score").asText());
                }
                if (root.has("feedback") && !root.get("feedback").isNull()) {
                    aiFeedback = root.get("feedback").asText();
                }
                if (root.has("highlights") && !root.get("highlights").isNull()) {
                    highlights = root.get("highlights").asText();
                }
                if (root.has("suggestions") && !root.get("suggestions").isNull()) {
                    suggestions = root.get("suggestions").asText();
                }
                if (root.has("evidence") && !root.get("evidence").isNull()) {
                    answerEvidence = root.get("evidence").asText();
                }
            } catch (Exception parseEx) {
                log.warn("AI评分JSON解析失败: {}", parseEx.getMessage());
                return markEvidenceRejected(submission,
                        "AI 返回格式异常，已丢弃本次自动评分。请教师人工评阅。");
            }

            // 分数越界视为无效，不把模型异常输出变成教师可一键采纳的建议分。
            BigDecimal maxScore = new BigDecimal(maxScoreStr);
            if (aiScore != null
                    && (aiScore.compareTo(BigDecimal.ZERO) < 0 || aiScore.compareTo(maxScore) > 0)) {
                aiScore = null;
            }

            // 证据校验：引用必须真的出现在学生原文里；否则丢弃分数/亮点/建议，只留失败提示。
            if (!containsAnswerEvidence(answer, answerEvidence)) {
                return markEvidenceRejected(submission,
                        "AI 未能引用学生原文，已丢弃本次自动评分。请教师人工评阅。");
            }

            // 保存 AI 评语到 aiFeedback 字段
            if (aiFeedback != null) {
                submission.setAiFeedback(aiFeedback);
            }

            // 保存 AI 建议分数和结构化评语到 submissionData JSON
            String existingData = submission.getSubmissionData() != null ? submission.getSubmissionData() : "{}";
            if (aiScore != null) {
                existingData = jsonSupport.updateJsonField(existingData, "aiSuggestedScore", aiScore.toString());
            }
            if (highlights != null) {
                existingData = jsonSupport.updateJsonField(existingData, "aiHighlights", highlights);
            }
            if (suggestions != null) {
                existingData = jsonSupport.updateJsonField(existingData, "aiSuggestions", suggestions);
            }
            existingData = jsonSupport.updateJsonField(existingData, "aiAnswerEvidence", answerEvidence);
            // 记录本次批改实际依据的证据名（无证据则不写该字段，避免伪造溯源）
            existingData = jsonSupport.removeJsonFields(existingData, "aiEvidence", "aiInsufficient");
            List<String> names = evidence.evidenceNames(sources, matched.isEmpty() ? points : matched);
            if (!names.isEmpty()) {
                existingData = jsonSupport.updateJsonField(existingData, "aiEvidence", String.join("、", names));
            }
            existingData = jsonSupport.updateJsonField(existingData, "aiGradedAt", LocalDateTime.now().toString());
            submission.setSubmissionData(existingData);

            updateAiColumns(submissionId, aiFeedback, existingData);

            log.info("AI评分完成: submissionId={}, aiScore={}, hasFeedback={}",
                    submissionId, aiScore, aiFeedback != null);

        } catch (RuntimeException e) {
            // AI评分失败不影响主流程，仅记录错误信息；同样只写 AI 列，不用陈旧实体整行更新
            log.error("AI评分失败: submissionId={}", submissionId, e);
            return markEvidenceRejected(submission, "AI评分失败：" + e.getMessage() + "。请教师人工评阅。");
        }

        return submission;
    }

    /** 去掉 HTML 标签与多余空白，只保留学生真正写下的文本。 */
    private String normalizeAnswer(String content) {
        return content.replaceAll("(?s)<[^>]+>", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /** 引用片段必须能在学生原文中逐字找到，避免模型引用作业要求或课程资料。 */
    private boolean containsAnswerEvidence(String answer, String evidence) {
        if (evidence == null || evidence.isBlank()) {
            return false;
        }
        String compactEvidence = evidence.replaceAll("\\s+", "");
        String compactAnswer = answer.replaceAll("\\s+", "");
        return compactEvidence.length() >= AI_MIN_EVIDENCE_CHARS && compactAnswer.contains(compactEvidence);
    }

    /** 作答过短：不调用模型，清掉旧 AI 建议，只留可解释的人工评阅提示。 */
    private Submission markInsufficient(Submission submission, String message) {
        return clearAiSuggestion(submission, message, true);
    }

    /** 证据不足/模型异常：丢弃所有可采纳字段，避免旧建议分继续被教师一键采纳。 */
    private Submission markEvidenceRejected(Submission submission, String message) {
        return clearAiSuggestion(submission, message, false);
    }

    private Submission clearAiSuggestion(Submission submission, String message, boolean insufficient) {
        String data = submission.getSubmissionData() != null ? submission.getSubmissionData() : "{}";
        data = jsonSupport.removeJsonFields(data, "aiSuggestedScore", "aiHighlights",
                "aiSuggestions", "aiAnswerEvidence", "aiEvidence", "aiInsufficient");
        data = jsonSupport.updateJsonField(data, "aiGradedAt", LocalDateTime.now().toString());
        if (insufficient) {
            data = jsonSupport.updateJsonField(data, "aiInsufficient", "true");
        }
        submission.setAiFeedback(message);
        submission.setSubmissionData(data);
        updateAiColumns(submission.getId(), message, data);
        return submission;
    }

    /**
     * 只更新 AI 派生列。异步预批改读到的是一条陈旧快照，整行 updateById 会把窗口内
     * 教师已写入的 status/score/graderId/gradedAt 一并冲回 SUBMITTED。
     */
    private void updateAiColumns(Long submissionId, String aiFeedback, String submissionData) {
        LambdaUpdateWrapper<Submission> update = new LambdaUpdateWrapper<Submission>()
                .eq(Submission::getId, submissionId);
        boolean hasSet = false;
        if (aiFeedback != null) {
            update.set(Submission::getAiFeedback, aiFeedback);
            hasSet = true;
        }
        if (submissionData != null) {
            update.set(Submission::getSubmissionData, submissionData);
            hasSet = true;
        }
        if (hasSet) {
            // update(null, wrapper) 不会触发实体上的 INSERT_UPDATE 自动填充，显式补时间戳
            update.set(Submission::getUpdatedAt, LocalDateTime.now());
            submissionMapper.update(null, update);
        }
    }

    /**
     * 计算逾期扣分
     */
    public BigDecimal calculateLatePenalty(Long submissionId) {
        Submission submission = submissionMapper.selectById(submissionId);
        if (submission == null) {
            throw new BusinessException("提交记录不存在");
        }
        if (submission.getLatePenalty() != null) {
            return submission.getLatePenalty();
        }

        // 如果还没有计算过，重新计算
        Task task = taskService.getById(submission.getTaskId());
        if (task == null || task.getDueDate() == null || submission.getSubmittedAt() == null) {
            return BigDecimal.ZERO;
        }

        if (submission.getSubmittedAt().isAfter(task.getDueDate())) {
            long lateDays = ChronoUnit.DAYS.between(task.getDueDate().toLocalDate(),
                    submission.getSubmittedAt().toLocalDate());
            if (lateDays < 1) lateDays = 1;

            BigDecimal maxScore = task.getMaxScore() != null ? task.getMaxScore() : new BigDecimal("100");
            BigDecimal penalty = maxScore.multiply(writeComponent.resolveLateRate(task))
                    .multiply(BigDecimal.valueOf(lateDays));

            if (penalty.compareTo(maxScore) > 0) {
                penalty = maxScore;
            }
            return penalty.setScale(2, RoundingMode.HALF_UP);
        }

        return BigDecimal.ZERO;
    }
}
