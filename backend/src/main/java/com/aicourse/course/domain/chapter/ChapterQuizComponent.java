package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.persistence.JsonUtils;
import com.aicourse.course.domain.chapter.ChapterItemRules;
import com.aicourse.course.model.command.ChapterQuizSubmitDTO;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.learning.model.ChapterQuizAttempt;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.learning.infrastructure.ChapterQuizAttemptMapper;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.assessment.domain.AnswerNormalizer;
import com.aicourse.shared.persistence.JsonColumnNormalizer;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 章节测验协作者：取题（不含答案）、提交判分、作答回看。
 *
 * <p>判分口径与题库练习 {@code /questions/practice/check} 同源：答案经 {@link JsonColumnNormalizer#toPlainAnswer}
 * 转纯文本后按分隔符切分、大写、排序比较；判断题额外归一「对 / 正确 / T / true」这类写法。
 * 答错的客观题沿用既有口径收录错题本，收录失败不影响判分落库。题面在取题时不带答案，
 * 正确答案与解析只随作答结果返回（对应学习通「提交后才可查看答案」）。</p>
 */
@Component
public class ChapterQuizComponent {

    private static final Logger log = LoggerFactory.getLogger(ChapterQuizComponent.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<Map<String, Object>>> RESULT_LIST = new TypeReference<>() {
    };
    private static final TypeReference<Map<Long, String>> ANSWER_MAP = new TypeReference<>() {
    };
    /** 作答序号冲突重试上限：并发双击提交时按最新次数重算，超过即让客户端稍后重试。 */
    private static final int MAX_ATTEMPT_NO_RETRIES = 3;

    private final ChapterItemManageComponent manage;
    private final ChapterItemProgressComponent progressComponent;
    private final ChapterItemViewComponent view;
    private final ChapterQuizAttemptMapper attemptMapper;
    private final QuestionService questionService;
    private final WrongQuestionService wrongQuestionService;
    private final com.aicourse.assessment.domain.question.QuestionGradingComponent grading;
    private final com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc;

    public ChapterQuizComponent(ChapterItemManageComponent manage,
                                ChapterItemProgressComponent progressComponent,
                                ChapterItemViewComponent view,
                                ChapterQuizAttemptMapper attemptMapper,
                                QuestionService questionService,
                                WrongQuestionService wrongQuestionService,
                                com.aicourse.assessment.domain.question.QuestionGradingComponent grading,
                                com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc) {
        this.manage = manage;
        this.progressComponent = progressComponent;
        this.view = view;
        this.attemptMapper = attemptMapper;
        this.questionService = questionService;
        this.wrongQuestionService = wrongQuestionService;
        this.grading = grading;
        this.gradeAutoRecalc = gradeAutoRecalc;
    }

    /** 取题：题面 + 分值 + 作答概况，不含正确答案。 */
    @Transactional(readOnly = true)
    public Map<String, Object> getForStudent(Long userId, Long courseId, Long itemId) {
        ChapterItem item = requireQuizItem(userId, courseId, itemId);
        List<Long> questionIds = view.questionIdsOf(item);
        Map<Long, BigDecimal> scores = view.questionScoresOf(item);
        Map<Long, Question> questions = loadQuestions(questionIds);

        List<Map<String, Object>> questionMaps = new ArrayList<>();
        BigDecimal fullScore = BigDecimal.ZERO;
        for (Long questionId : questionIds) {
            Question question = questions.get(questionId);
            if (question == null) {
                // 题目被停用或删除：整题按 0 分保留占位，避免序号与分值口径漂移
                Map<String, Object> missing = new LinkedHashMap<>();
                missing.put("id", questionId);
                missing.put("available", false);
                missing.put("score", BigDecimal.ZERO);
                questionMaps.add(missing);
                continue;
            }
            BigDecimal score = scores.getOrDefault(questionId,
                    question.getScore() != null ? question.getScore() : BigDecimal.ZERO);
            fullScore = fullScore.add(score);
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", questionId);
            map.put("available", true);
            map.put("type", question.getType());
            map.put("quizType", ChapterItemRules.quizTypeOf(question.getType()));
            map.put("content", question.getContent());
            map.put("options", JsonColumnNormalizer.toStringList(question.getOptions()));
            map.put("score", score);
            map.put("difficulty", question.getDifficulty());
            questionMaps.add(map);
        }

        List<ChapterQuizAttempt> attempts = attemptsOf(userId, itemId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("item", itemView(item));
        result.put("fullScore", fullScore);
        result.put("questions", questionMaps);
        result.put("attempts", attemptSummaries(attempts));
        result.put("attemptCount", attempts.size());
        result.put("bestScore", bestScore(attempts));
        result.put("canRetake", canRetake(item, attempts.size()));
        result.put("timeLimit", item.getTimeLimit() != null ? item.getTimeLimit() : Integer.valueOf(0));
        return result;
    }

    /** 限时容差：交卷请求的网络延迟、前端计时抖动留 60 秒，不把正常自动交卷判成超时。 */
    private static final int TIME_LIMIT_GRACE_SECONDS = 60;

    /**
     * 限时兜底：前端到点会自动交卷，但客户端计时可被绕过，
     * 服务端按提交回传的 time_spent 与 item.time_limit 再判一次（超过限时 + 容差即拒收）。
     */
    private void assertWithinTimeLimit(ChapterItem item, ChapterQuizSubmitDTO dto) {
        Integer limitMinutes = item.getTimeLimit();
        if (limitMinutes == null || limitMinutes <= 0) {
            return;
        }
        int spent = dto.getTimeSpent() == null ? 0 : Math.max(0, dto.getTimeSpent());
        int limitSeconds = limitMinutes * 60;
        if (spent > limitSeconds + TIME_LIMIT_GRACE_SECONDS) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "作答已超时（限时 " + limitMinutes + " 分钟），本次提交未记录");
        }
    }

    /** 提交一次作答：逐题判分 → 落作答记录 → 标记任务点完成。 */    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submit(Long userId, Long courseId, Long itemId, ChapterQuizSubmitDTO dto) {
        ChapterItem item = requireQuizItem(userId, courseId, itemId);
        List<ChapterQuizAttempt> existing = attemptsOf(userId, itemId);
        if (!canRetake(item, existing.size())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "已达本章测验的最多次数");
        }
        assertWithinTimeLimit(item, dto);
        List<Long> questionIds = view.questionIdsOf(item);
        Map<Long, BigDecimal> scores = view.questionScoresOf(item);
        Map<Long, Question> questions = loadQuestions(questionIds);
        Map<Long, String> answers = dto.getAnswers() == null ? Collections.emptyMap() : dto.getAnswers();

        List<Map<String, Object>> rows = new ArrayList<>();
        Map<Long, String> normalizedAnswers = new LinkedHashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal fullScore = BigDecimal.ZERO;
        int correct = 0;
        for (Long questionId : questionIds) {
            Question question = questions.get(questionId);
            BigDecimal score = question != null ? scores.getOrDefault(questionId,
                    question.getScore() != null ? question.getScore() : BigDecimal.ZERO) : BigDecimal.ZERO;
            fullScore = fullScore.add(score);
            String studentAnswer = answers.get(questionId) == null ? "" : answers.get(questionId).trim();
            normalizedAnswers.put(questionId, studentAnswer);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("questionId", questionId);
            row.put("studentAnswer", studentAnswer);
            boolean ok = false;
            String correctAnswer = "";
            if (question != null) {
                correctAnswer = JsonColumnNormalizer.toPlainAnswer(question.getCorrectAnswers());
                ok = !studentAnswer.isEmpty() && sameAnswer(correctAnswer, studentAnswer);
                row.put("explanation", question.getExplanation());
            }
            row.put("correctAnswer", correctAnswer);
            row.put("correct", ok);
            row.put("score", ok ? score : BigDecimal.ZERO);
            if (ok) {
                correct++;
                total = total.add(score);
            } else if (question != null) {
                recordWrongAnswer(userId, courseId, questionId, studentAnswer);
            }
            if (question != null) {
                // 题库统计回写：每次作答计一次使用，正确率按历史累计重算（统计失败不影响判分）
                questionService.recordAnswerStats(questionId, ok);
            }
            rows.add(row);
        }

        ChapterQuizAttempt attempt = new ChapterQuizAttempt();
        attempt.setItemId(itemId);
        attempt.setCourseId(courseId);
        attempt.setChapterId(item.getChapterId());
        attempt.setStudentId(userId);
        attempt.setAttemptNo(existing.size() + 1);
        attempt.setAnswers(JsonUtils.toJson(normalizedAnswers));
        attempt.setResult(JsonUtils.toJson(rows));
        attempt.setTotalScore(total);
        attempt.setFullScore(fullScore);
        attempt.setCorrectCount(correct);
        attempt.setQuestionCount(questionIds.size());
        attempt.setTimeSpent(dto.getTimeSpent() == null ? 0 : Math.max(0, dto.getTimeSpent()));
        attempt.setSubmittedAt(LocalDateTime.now());
        int retries = 0;
        while (true) {
            try {
                attemptMapper.insert(attempt);
                break;
            } catch (DuplicateKeyException e) {
                // 并发双击：按库里最新次数重算序号
                int latest = attemptsOf(userId, itemId).size();
                if (!canRetake(item, latest)) {
                    throw new BusinessException(ApiCode.BAD_REQUEST, "已达本章测验的最多次数");
                }
                attempt.setAttemptNo(latest + 1);
                if (++retries >= MAX_ATTEMPT_NO_RETRIES) {
                    log.warn("章节测验作答序号连续冲突: userId={}, itemId={}", userId, itemId);
                    throw new BusinessException("提交冲突，请稍后重试");
                }
            }
        }
        // 首次提交即完成；成绩以作答记录为准
        Map<String, Object> progress = progressComponent.markQuizSubmitted(userId, item);
        // 章节测验是成绩方案 QUIZ 维度的来源：提交后自动重算该生成绩，不再等教师点「重新汇总」
        gradeAutoRecalc.recalcAfterCommit(userId, courseId);
        List<ChapterQuizAttempt> attempts = attemptsOf(userId, itemId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("attempt", attemptDetail(attempt));
        result.put("attempts", attemptSummaries(attempts));
        result.put("attemptCount", attempts.size());
        result.put("bestScore", bestScore(attempts));
        result.put("canRetake", canRetake(item, attempts.size()));
        result.put("progress", progress);
        return result;
    }

    /** 回看某一次作答（含判分明细与正确答案）。 */
    @Transactional(readOnly = true)
    public Map<String, Object> getAttempt(Long userId, Long courseId, Long itemId, Long attemptId) {
        requireQuizItem(userId, courseId, itemId);
        ChapterQuizAttempt attempt = attemptId == null ? null : attemptMapper.selectById(attemptId);
        if (attempt == null || !Objects.equals(attempt.getStudentId(), userId)
                || !Objects.equals(attempt.getItemId(), itemId)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "作答记录不存在");
        }
        return attemptDetail(attempt);
    }

    // ---------------------------------------------------------------- 判分

    /**
     * 答案比较：委托共享判分组件。
     *
     * <p>2026-12-06：原实现（判断题归一中英文写法，其余按分隔符切分 + 大写 + 排序）在本类内，
     * 作业题目化需要同一套口径；为避免两套实现分叉，口径收敛到
     * {@link com.aicourse.assessment.domain.question.QuestionGradingComponent}，本方法保留为薄委托。</p>
     */
    boolean sameAnswer(String correctAnswer, String studentAnswer) {
        return grading.sameAnswer(correctAnswer, studentAnswer);
    }

    private void recordWrongAnswer(Long userId, Long courseId, Long questionId, String studentAnswer) {
        // 错题收录走独立事务：收录失败只记日志，不拖垮本次判分落库（与练习判分同口径）
        try {
            wrongQuestionService.recordWrongAnswerInNewTx(userId, questionId, courseId, studentAnswer, "QUIZ");
        } catch (RuntimeException e) {
            log.warn("章节测验错题收录失败: userId={}, questionId={}, err={}", userId, questionId, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 读取

    private ChapterItem requireQuizItem(Long userId, Long courseId, Long itemId) {
        ChapterItem item = progressComponent.requireStudentItem(userId, courseId, itemId);
        if (!ChapterItem.TYPE_QUIZ.equals(item.getItemType())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该任务点不是章节测验");
        }
        return item;
    }

    private Map<Long, Question> loadQuestions(List<Long> questionIds) {
        if (questionIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Question> indexed = new LinkedHashMap<>();
        for (Question question : questionService.listByIds(questionIds)) {
            if (question != null && Boolean.TRUE.equals(question.getIsActive())) {
                indexed.put(question.getId(), question);
            }
        }
        return indexed;
    }

    private List<ChapterQuizAttempt> attemptsOf(Long userId, Long itemId) {
        return attemptMapper.selectList(new LambdaQueryWrapper<ChapterQuizAttempt>()
                .eq(ChapterQuizAttempt::getStudentId, userId)
                .eq(ChapterQuizAttempt::getItemId, itemId)
                .orderByAsc(ChapterQuizAttempt::getAttemptNo));
    }

    private boolean canRetake(ChapterItem item, int attemptCount) {
        int max = item.getMaxAttempts() == null ? 0 : item.getMaxAttempts();
        return max == 0 || attemptCount < max;
    }

    private BigDecimal bestScore(List<ChapterQuizAttempt> attempts) {
        BigDecimal best = null;
        for (ChapterQuizAttempt attempt : attempts) {
            if (attempt.getTotalScore() != null && (best == null || attempt.getTotalScore().compareTo(best) > 0)) {
                best = attempt.getTotalScore();
            }
        }
        return best;
    }

    private List<Map<String, Object>> attemptSummaries(List<ChapterQuizAttempt> attempts) {
        List<Map<String, Object>> summaries = new ArrayList<>();
        for (ChapterQuizAttempt attempt : attempts) {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("id", attempt.getId());
            summary.put("attemptNo", attempt.getAttemptNo());
            summary.put("totalScore", attempt.getTotalScore());
            summary.put("fullScore", attempt.getFullScore());
            summary.put("correctCount", attempt.getCorrectCount());
            summary.put("questionCount", attempt.getQuestionCount());
            summary.put("timeSpent", attempt.getTimeSpent());
            summary.put("submittedAt", attempt.getSubmittedAt() != null ? attempt.getSubmittedAt().toString() : null);
            summaries.add(summary);
        }
        return summaries;
    }

    private Map<String, Object> attemptDetail(ChapterQuizAttempt attempt) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("id", attempt.getId());
        detail.put("attemptNo", attempt.getAttemptNo());
        detail.put("totalScore", attempt.getTotalScore());
        detail.put("fullScore", attempt.getFullScore());
        detail.put("correctCount", attempt.getCorrectCount());
        detail.put("questionCount", attempt.getQuestionCount());
        detail.put("timeSpent", attempt.getTimeSpent());
        detail.put("submittedAt", attempt.getSubmittedAt() != null ? attempt.getSubmittedAt().toString() : null);
        detail.put("answers", parse(attempt.getAnswers(), ANSWER_MAP, Collections.emptyMap()));
        detail.put("result", parse(attempt.getResult(), RESULT_LIST, Collections.emptyList()));
        return detail;
    }

    private <T> T parse(String json, TypeReference<T> type, T fallback) {
        if (json == null || json.isBlank()) {
            return fallback;
        }
        try {
            T value = JSON.readValue(json, type);
            return value == null ? fallback : value;
        } catch (Exception e) {
            log.warn("章节测验作答载荷无法解析，按空处理: err={}", e.getMessage());
            return fallback;
        }
    }

    private Map<String, Object> itemView(ChapterItem item) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", item.getId());
        map.put("chapterId", item.getChapterId());
        map.put("title", item.getTitle());
        map.put("questionCount", view.questionIdsOf(item).size());
        map.put("maxAttempts", item.getMaxAttempts() != null ? item.getMaxAttempts() : Integer.valueOf(0));
        map.put("isTaskPoint", Boolean.TRUE.equals(item.getIsTaskPoint()));
        return map;
    }
}
