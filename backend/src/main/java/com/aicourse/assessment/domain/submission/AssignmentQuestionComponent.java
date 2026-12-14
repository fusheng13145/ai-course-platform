package com.aicourse.assessment.domain.submission;

import com.aicourse.assessment.model.Question;
import com.aicourse.course.model.Task;
import com.aicourse.assessment.infrastructure.QuestionMapper;
import com.aicourse.assessment.domain.AssignmentQuestionService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.assessment.domain.question.QuestionGradingComponent;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 作业题目化协作者：取题、按题判分、错题收录。
 *
 * <p><b>解决的问题</b>：章节任务点（{@code chapter_items.question_ids}）已支持挂题与自动判分，
 * 但「作业」（{@code tasks}）没有题目概念——教师只能布置纯文本/附件提交，学生交上去没有判分结果、
 * 也没有错题沉淀。本组件把同一套能力搬到作业侧。</p>
 *
 * <p><b>与章节测验同构</b>：挂题载荷同为 JSON 有序数组，判分口径共用
 * {@link QuestionGradingComponent}，错题收录共用 {@code WrongQuestionService}，
 * 避免同一套规则出现第二份实现。</p>
 *
 * <p><b>判分口径</b>：客观题（选择/判断/填空等有标准答案的题）提交即判，对则得分、
 * 错则给正确答案与解析并收录错题本；主观题（简答/论述等无唯一答案）只记录作答，
 * 分值留给 AI 出建议、教师终审——<b>最终评分权始终在教师</b>。</p>
 */
@Slf4j
@Component
public class AssignmentQuestionComponent implements AssignmentQuestionService {

    /**
     * 主观题题型：这些题不自动判分，交给 AI 建议 + 教师终审。
     *
     * <p>题型取值为大写枚举（见 {@code constants/questionTypes.ts}：SINGLE_CHOICE /
     * MULTIPLE_CHOICE / TRUE_FALSE / FILL_BLANK / ESSAY），比较时统一转小写并把下划线视为连字符，
     * 故此处登记的必须是归一后的连字符形态。</p>
     */
    private static final List<String> SUBJECTIVE_TYPES = List.of("essay", "short-answer", "subjective");

    private final QuestionService questionService;
    private final QuestionGradingComponent grading;
    private final WrongQuestionService wrongQuestionService;
    private final com.aicourse.assessment.infrastructure.SubmissionMapper submissionMapper;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AssignmentQuestionComponent(QuestionService questionService,
                                      QuestionGradingComponent grading,
                                      WrongQuestionService wrongQuestionService,
                                      com.aicourse.assessment.infrastructure.SubmissionMapper submissionMapper) {
        this.questionService = questionService;
        this.grading = grading;
        this.wrongQuestionService = wrongQuestionService;
        this.submissionMapper = submissionMapper;
    }

    /**
     * 取作业题目（供学生作答页渲染）：题面、选项、分值、题型；<b>不含正确答案与解析</b>。
     *
     * @param task 作业
     * @return 题目列表；作业未挂题时返回空列表
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> questionsForStudent(Task task) {
        List<Long> questionIds = questionIdsOf(task);
        if (questionIds.isEmpty()) {
            return Collections.emptyList();
        }
        Map<Long, Question> questions = loadQuestions(questionIds);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Long questionId : questionIds) {
            Question question = questions.get(questionId);
            if (question == null) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("questionId", questionId);
            row.put("type", question.getType());
            row.put("content", question.getContent());
            row.put("options", question.getOptions());
            row.put("score", question.getScore());
            row.put("difficulty", question.getDifficulty());
            row.put("knowledgePoints", question.getKnowledgePoints());
            row.put("subjective", isSubjective(question.getType()));
            rows.add(row);
        }
        return rows;
    }

    /**
     * 判一次作业作答。
     *
     * @param task        作业
     * @param studentId   学生
     * @param answers     题号 → 学生作答
     * @return 判分结果：逐题明细、客观题得分、是否全为客观题（可直接定分）
     */
    public GradeOutcome grade(Task task, Long studentId, Map<Long, String> answers) {
        List<Long> questionIds = questionIdsOf(task);
        if (questionIds.isEmpty()) {
            return GradeOutcome.empty();
        }
        Map<Long, Question> questions = loadQuestions(questionIds);
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal objectiveScore = BigDecimal.ZERO;
        BigDecimal objectiveFull = BigDecimal.ZERO;
        BigDecimal subjectiveFull = BigDecimal.ZERO;
        int correct = 0;
        int objectiveCount = 0;
        boolean hasSubjective = false;

        for (Long questionId : questionIds) {
            Question question = questions.get(questionId);
            if (question == null) {
                continue;
            }
            BigDecimal score = question.getScore() == null ? BigDecimal.ZERO : question.getScore();
            String studentAnswer = answers == null || answers.get(questionId) == null
                    ? "" : answers.get(questionId).trim();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("questionId", questionId);
            row.put("studentAnswer", studentAnswer);

            if (!isAutoGradable(question)) {
                // 主观题（或无标准答案）：不自动判分，分值留给 AI 建议与教师终审
                hasSubjective = true;
                subjectiveFull = subjectiveFull.add(score);
                row.put("type", question.getType());
                row.put("subjective", true);
                row.put("graded", false);
                row.put("score", BigDecimal.ZERO);
                row.put("fullScore", score);
                rows.add(row);
                continue;
            }

            objectiveCount++;
            objectiveFull = objectiveFull.add(score);
            String correctAnswer = grading.plainCorrectAnswer(question.getCorrectAnswers());
            boolean ok = !studentAnswer.isEmpty() && grading.sameAnswer(correctAnswer, studentAnswer);
            BigDecimal gained = ok ? score : BigDecimal.ZERO;
            objectiveScore = objectiveScore.add(gained);
            if (ok) {
                correct++;
            } else {
                recordWrongAnswer(studentId, task.getCourseId(), questionId, studentAnswer);
            }
            row.put("type", question.getType());
            row.put("subjective", false);
            row.put("graded", true);
            row.put("correct", ok);
            row.put("score", gained);
            row.put("fullScore", score);
            // 错题才给正确答案与解析：答对了再泄题没有意义
            if (!ok) {
                row.put("correctAnswer", correctAnswer);
                row.put("explanation", question.getExplanation());
                row.put("knowledgePoints", question.getKnowledgePoints());
            }
            rows.add(row);
        }

        BigDecimal fullScore = objectiveFull.add(subjectiveFull);
        // 全为客观题 → 判完即可定总分；含主观题 → 总分待教师终审
        boolean autoFinalized = !hasSubjective && objectiveCount > 0;
        return new GradeOutcome(rows, objectiveScore, fullScore, correct, objectiveCount, autoFinalized);
    }

    /**
     * 判分并回写提交记录（{@link AssignmentQuestionService} 契约实现）。
     *
     * <p>把「判分 + 写回 {@code submission_data}」合成一次调用，用例层无需接触
     * {@link GradeOutcome}，从而不依赖领域内部组件类型。</p>
     */
    @Override
    public void gradeAndApply(Task task, Long studentId, Map<Long, String> answers,
                              com.aicourse.assessment.model.Submission submission) {
        GradeOutcome outcome = grade(task, studentId, answers);
        applyGradeToSubmission(submission, outcome, answers, task);
    }

    /**
     * 把学生的主观题作答拼成一段文本，供既有 AI 批改链路直接使用。
     *
     * <p>这样 AI 预批改（读 {@code submissions.content}）无需改动即可吃到主观题作答，
     * 保持「AI 出建议、教师终审」的口径不被绕开。</p>
     *
     * @param task    作业
     * @param answers 题号 → 作答
     * @return 主观题作答文本；无主观题时返回空串
     */
    @Override
    public String subjectiveText(Task task, Map<Long, String> answers) {
        List<Long> questionIds = questionIdsOf(task);
        if (questionIds.isEmpty() || answers == null) {
            return "";
        }
        Map<Long, Question> questions = loadQuestions(questionIds);
        StringBuilder sb = new StringBuilder();
        for (Long questionId : questionIds) {
            Question question = questions.get(questionId);
            // 只收主观题：客观题已自动判分，把它的选项字母拼进 content 只会污染 AI 预批与教师视图
            if (question == null || isAutoGradable(question)) {
                continue;
            }
            String answer = answers.get(questionId);
            if (answer == null || answer.isBlank()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            sb.append("【第 ").append(questionId).append(" 题】")
                    .append(question.getContent() == null ? "" : question.getContent()).append("\n")
                    .append("作答：").append(answer.trim());
        }
        return sb.toString();
    }

    /**
     * 把判分结果与学生作答写回提交记录。
     *
     * <p>写入既有 {@code submissions.submission_data}（JSON），不新增字段、不加表：
     * {@code answers} 存按题作答，{@code questionGrade} 存判分明细与客观题得分。
     * 既有的 {@code reviewCount} 等键原样保留（批阅次数不能被覆盖）。</p>
     *
     * <p>全为客观题时直接定总分并置 GRADED（交上去就知道结果）；含主观题时只记客观题得分，
     * 总分与状态留给 AI 建议 + 教师终审——<b>最终评分权始终在教师</b>。</p>
     *
     * @param submission 提交记录
     * @param outcome    判分结果
     * @param answers    学生按题作答
     */
    public void applyGradeToSubmission(com.aicourse.assessment.model.Submission submission,
                                       GradeOutcome outcome,
                                       Map<Long, String> answers) {
        applyGradeToSubmission(submission, outcome, answers, null);
    }

    /**
     * 写回判分结果，并按任务及格分决定是否自动退回。
     *
     * @param task 作业；为 null 时保持历史行为（全客观题自动 GRADED）
     */
    public void applyGradeToSubmission(com.aicourse.assessment.model.Submission submission,
                                       GradeOutcome outcome,
                                       Map<Long, String> answers,
                                       Task task) {
        if (submission == null || submission.getId() == null || outcome == null || outcome.rows().isEmpty()) {
            return;
        }
        Map<String, Object> payload = readPayload(submission.getSubmissionData());
        payload.put("answers", answers == null ? Map.of() : answers);
        Map<String, Object> grade = new LinkedHashMap<>();
        grade.put("rows", outcome.rows());
        grade.put("objectiveScore", outcome.objectiveScoreRounded());
        grade.put("fullScore", outcome.fullScore());
        grade.put("correct", outcome.correct());
        grade.put("objectiveCount", outcome.objectiveCount());
        grade.put("autoFinalized", outcome.autoFinalized());
        payload.put("questionGrade", grade);

        // 题库统计回写：只统计已自动判分的客观题；主观题没有被判对错，计入会把正确率拉偏。
        // 统计失败由 service 内部消化，不影响本次提交与判分落库。
        for (Map<String, Object> row : outcome.rows()) {
            Object questionId = row.get("questionId");
            if (questionId instanceof Long id && Boolean.TRUE.equals(row.get("graded"))) {
                questionService.recordAnswerStats(id, Boolean.TRUE.equals(row.get("correct")));
            }
        }

        com.aicourse.assessment.model.Submission update = new com.aicourse.assessment.model.Submission();
        update.setId(submission.getId());
        boolean autoReturned = false;
        if (outcome.autoFinalized()) {
            update.setScore(outcome.objectiveScoreRounded());
            update.setStatus(com.aicourse.assessment.model.constant.SubmissionStatus.GRADED);
            // 客观题全自动判分同样受及格分约束：低于及格线自动退回，学生可重做。
            if (task != null && task.getPassScore() != null
                    && outcome.objectiveScoreRounded().compareTo(task.getPassScore()) < 0) {
                autoReturned = true;
                String returnReason = "未达到及格分 "
                        + task.getPassScore().stripTrailingZeros().toPlainString() + "，已自动退回重做";
                update.setStatus(com.aicourse.assessment.model.constant.SubmissionStatus.RETURNED);
                update.setReturnedAt(java.time.LocalDateTime.now());
                payload.put("autoReturned", "true");
                payload.put("returnReason", returnReason);
            }
        }
        update.setSubmissionData(writeJson(payload));
        submissionMapper.updateById(update);
        submission.setSubmissionData(update.getSubmissionData());
        if (outcome.autoFinalized()) {
            submission.setScore(update.getScore());
            submission.setStatus(update.getStatus());
            if (autoReturned) {
                submission.setReturnedAt(update.getReturnedAt());
            }
        }
    }

    /** 读取既有 submission_data（非法 JSON 时按空对象处理，不丢原有键）。 */
    private Map<String, Object> readPayload(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
            return parsed == null ? new LinkedHashMap<>() : new LinkedHashMap<>(parsed);
        } catch (Exception e) {
            log.warn("提交载荷解析失败，判分结果将覆盖原载荷: err={}", e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    private String writeJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.error("判分结果序列化失败: {}", e.getMessage());
            throw new com.aicourse.shared.web.exception.BusinessException("判分结果保存失败");
        }
    }

    /** 作业挂题ID（JSON 有序数组解析；载荷缺失或损坏时按未挂题处理）。 */
    @Override
    public List<Long> questionIdsOf(Task task) {        if (task == null || task.getQuestionIds() == null || task.getQuestionIds().isBlank()) {
            return Collections.emptyList();
        }
        try {
            List<Long> ids = objectMapper.readValue(task.getQuestionIds(), new TypeReference<List<Long>>() {});
            return ids == null ? Collections.emptyList() : ids;
        } catch (Exception e) {
            log.warn("作业挂题载荷无法解析，按未挂题处理: taskId={}, err={}", task.getId(), e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 该题是否为主观题（题型语义上无唯一标准答案）。
     *
     * <p>仅看题型；是否「能自动判」还要看有没有标准答案，见 {@link #isAutoGradable(Question)}。</p>
     */
    public boolean isSubjective(String type) {
        if (type == null) {
            return false;
        }
        return SUBJECTIVE_TYPES.contains(normalizeType(type));
    }

    /**
     * 该题能否自动判分。
     *
     * <p>客观题（选择/判断/填空）有标准答案即可自动判；<b>主观题一律不可自动判</b>；
     * 此外若题型未登记且标准答案为空，也判不了——此时不能按「答错」记 0 分，
     * 否则会把教师本该给分的主观题误判为错题。</p>
     */
    public boolean isAutoGradable(Question question) {
        if (question == null || isSubjective(question.getType())) {
            return false;
        }
        String correct = question.getCorrectAnswers();
        return correct != null && !correct.isBlank();
    }

    /** 题型归一：转小写，下划线视为连字符（single_choice 与 single-choice 视为同型）。 */
    private static String normalizeType(String type) {
        return type.trim().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
    }

    /** 错题收录：复用既有错题本服务（独立事务，失败只记日志不拖垮判分）。 */
    private void recordWrongAnswer(Long studentId, Long courseId, Long questionId, String studentAnswer) {
        try {
            wrongQuestionService.recordWrongAnswerInNewTx(studentId, questionId, courseId, studentAnswer, "ASSIGNMENT");
        } catch (RuntimeException e) {
            log.warn("作业错题收录失败: studentId={}, questionId={}, err={}", studentId, questionId, e.getMessage());
        }
    }

    private Map<Long, Question> loadQuestions(List<Long> questionIds) {
        if (questionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Question> byId = new LinkedHashMap<>();
        for (Question question : questionService.listByIds(questionIds)) {
            if (question != null && question.getId() != null) {
                byId.put(question.getId(), question);
            }
        }
        return byId;
    }

    /**
     * 一次判分的结果。
     *
     * @param rows        逐题明细（含学生作答、对错、正确答案、解析、知识点）
     * @param objectiveScore 客观题得分
     * @param fullScore   本次判分覆盖的总分（客观题满分 + 主观题满分）
     * @param correct     客观题答对数
     * @param objectiveCount 客观题总数
     * @param autoFinalized 是否可直接定总分（无主观题）
     */
    public record GradeOutcome(List<Map<String, Object>> rows, BigDecimal objectiveScore,
                               BigDecimal fullScore, int correct, int objectiveCount,
                               boolean autoFinalized) {
        public static GradeOutcome empty() {
            return new GradeOutcome(List.of(), BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, false);
        }

        /** 客观题得分（2 位小数）。 */
        public BigDecimal objectiveScoreRounded() {
            return objectiveScore.setScale(2, RoundingMode.HALF_UP);
        }
    }
}
