package com.aicourse.learning.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.persistence.JsonUtils;
import com.aicourse.learning.model.ClassroomQuizActivity;
import com.aicourse.learning.model.ClassroomQuizAnswer;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.learning.infrastructure.ClassroomQuizActivityMapper;
import com.aicourse.learning.infrastructure.ClassroomQuizAnswerMapper;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.learning.domain.ClassroomQuizService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.learning.domain.WrongQuestionService;
import com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent;
import com.aicourse.assessment.domain.question.QuestionGradingComponent;
import com.aicourse.shared.persistence.JsonColumnNormalizer;
import com.aicourse.learning.model.ClassroomQuizVOs;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 随堂练习服务实现（L1-05）。
 *
 * <p>判分只走 {@link QuestionGradingComponent}，与章节测验/作业同源；活动行不冗余成绩，
 * 关闭后由成绩自动来源 {@code CLASSROOM_QUIZ} 读取已提交作答。未提交不按 0 分计入成绩方案，
 * 与「未评分不按 0」一致。</p>
 */
@Slf4j
@Service
public class ClassroomQuizServiceImpl
        extends ServiceImpl<ClassroomQuizActivityMapper, ClassroomQuizActivity>
        implements ClassroomQuizService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<Long>> ID_LIST = new TypeReference<>() {
    };
    private static final TypeReference<Map<Long, String>> ANSWER_MAP = new TypeReference<>() {
    };
    private static final TypeReference<List<Map<String, Object>>> RESULT_LIST = new TypeReference<>() {
    };
    private static final int TIME_LIMIT_GRACE_SECONDS = 60;
    private static final int DEFAULT_TIME_LIMIT_SECONDS = 300;
    private static final int MAX_QUESTIONS = 20;
    private static final String ENROLLMENT_APPROVED = "APPROVED";

    private final ClassroomQuizAnswerMapper answerMapper;
    private final CourseEnrollmentMapper enrollmentMapper;
    private final QuestionService questionService;
    private final WrongQuestionService wrongQuestionService;
    private final QuestionGradingComponent grading;
    private final CourseAccessControl courseAccessControl;
    private final GradeAutoRecalcComponent gradeAutoRecalc;

    public ClassroomQuizServiceImpl(ClassroomQuizAnswerMapper answerMapper,
                                    CourseEnrollmentMapper enrollmentMapper,
                                    QuestionService questionService,
                                    WrongQuestionService wrongQuestionService,
                                    QuestionGradingComponent grading,
                                    CourseAccessControl courseAccessControl,
                                    GradeAutoRecalcComponent gradeAutoRecalc) {
        this.answerMapper = answerMapper;
        this.enrollmentMapper = enrollmentMapper;
        this.questionService = questionService;
        this.wrongQuestionService = wrongQuestionService;
        this.grading = grading;
        this.courseAccessControl = courseAccessControl;
        this.gradeAutoRecalc = gradeAutoRecalc;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ClassroomQuizVOs.ActivityVO create(Long courseId, String title, List<Long> questionIds,
                                              Integer timeLimitSeconds, Long userId,
                                              Authentication auth) {
        courseAccessControl.assertCanManageCourseForWrite(courseId, auth);
        List<Long> ids = normalizeQuestionIds(questionIds);
        List<Question> questions = requireCourseQuestions(courseId, ids);

        ClassroomQuizActivity activity = new ClassroomQuizActivity();
        activity.setCourseId(courseId);
        activity.setTeacherId(userId);
        activity.setTitle(title == null ? null : title.trim());
        activity.setQuestionIds(JsonUtils.toJson(ids));
        if (timeLimitSeconds == null) {
            activity.setTimeLimitSeconds(DEFAULT_TIME_LIMIT_SECONDS);
        } else {
            activity.setTimeLimitSeconds(timeLimitSeconds);
        }
        activity.setStatus(ClassroomQuizActivity.STATUS_OPEN);
        activity.setStartedAt(LocalDateTime.now());
        activity.setCreatedAt(LocalDateTime.now());
        this.save(activity);
        return toActivityVO(activity, questions.size(), 0, 0, null);
    }

    @Override
    public List<ClassroomQuizVOs.ActivityVO> listByCourse(Long courseId, Long userId,
                                                          Authentication auth) {
        courseAccessControl.assertCanManageCourse(courseId, auth);
        List<ClassroomQuizActivity> activities = this.list(new LambdaQueryWrapper<ClassroomQuizActivity>()
                .eq(ClassroomQuizActivity::getCourseId, courseId)
                .orderByDesc(ClassroomQuizActivity::getStartedAt));
        if (activities == null || activities.isEmpty()) {
            return List.of();
        }
        List<Long> activityIds = activities.stream().map(ClassroomQuizActivity::getId).toList();
        List<ClassroomQuizAnswer> answers = answerMapper.selectList(new LambdaQueryWrapper<ClassroomQuizAnswer>()
                .in(ClassroomQuizAnswer::getActivityId, activityIds));
        Map<Long, List<ClassroomQuizAnswer>> byActivity = new HashMap<>();
        if (answers != null) {
            for (ClassroomQuizAnswer answer : answers) {
                byActivity.computeIfAbsent(answer.getActivityId(), ignored -> new ArrayList<>()).add(answer);
            }
        }
        long total = enrollmentMapper.selectCount(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getCourseId, courseId)
                .eq(CourseEnrollment::getIsActive, true)
                .eq(CourseEnrollment::getApprovalStatus, ENROLLMENT_APPROVED));
        List<ClassroomQuizVOs.ActivityVO> rows = new ArrayList<>();
        for (ClassroomQuizActivity activity : activities) {
            List<ClassroomQuizAnswer> rowsOfActivity = byActivity.getOrDefault(activity.getId(), List.of());
            BigDecimal average = averageScore(rowsOfActivity);
            rows.add(toActivityVO(activity, questionIdsOf(activity).size(), rowsOfActivity.size(), total, average));
        }
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ClassroomQuizVOs.ActivityVO close(Long id, Long userId, Authentication auth) {
        ClassroomQuizActivity activity = requireActivity(id);
        courseAccessControl.assertCanManageCourseForWrite(activity.getCourseId(), auth);
        if (ClassroomQuizActivity.STATUS_CLOSED.equals(activity.getStatus())) {
            throw new BusinessException("随堂练习已结束");
        }
        activity.setStatus(ClassroomQuizActivity.STATUS_CLOSED);
        activity.setClosedAt(LocalDateTime.now());
        this.updateById(activity);
        // 关闭才进入成绩方案：提交时不重算，避免进行中的活动提前改变总评
        gradeAutoRecalc.recalcCourseAfterCommit(activity.getCourseId());
        List<ClassroomQuizAnswer> answers = answersOf(activity.getId());
        return toActivityVO(activity, questionIdsOf(activity).size(), answers.size(),
                enrolledCount(activity.getCourseId()), averageScore(answers));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Long userId, Authentication auth) {
        ClassroomQuizActivity activity = requireActivity(id);
        courseAccessControl.assertCanManageCourseForWrite(activity.getCourseId(), auth);
        if (ClassroomQuizActivity.STATUS_OPEN.equals(activity.getStatus())) {
            throw new BusinessException("进行中的随堂练习不能删除，请先结束");
        }
        answerMapper.delete(new LambdaQueryWrapper<ClassroomQuizAnswer>()
                .eq(ClassroomQuizAnswer::getActivityId, id));
        this.removeById(id);
        // 删除已结束活动会改变成绩来源，重算一次让总评回到当前事实
        gradeAutoRecalc.recalcCourseAfterCommit(activity.getCourseId());
    }

    @Override
    public ClassroomQuizVOs.DistributionVO distribution(Long id, Long userId, Authentication auth) {
        ClassroomQuizActivity activity = requireActivity(id);
        courseAccessControl.assertCanManageCourse(activity.getCourseId(), auth);
        List<ClassroomQuizAnswer> answers = answersOf(activity.getId());
        long total = enrolledCount(activity.getCourseId());
        List<Question> questions = questionsOf(activity);

        ClassroomQuizVOs.DistributionVO vo = new ClassroomQuizVOs.DistributionVO();
        vo.setActivityId(activity.getId());
        vo.setTitle(activity.getTitle());
        vo.setStatus(activity.getStatus());
        vo.setSubmittedCount(answers.size());
        vo.setTotalCount(total);
        vo.setNotSubmittedCount(Math.max(0, total - answers.size()));
        vo.setAverageScore(averageScore(answers));
        vo.setAveragePercentage(averagePercentage(answers));
        vo.setBuckets(buildBuckets(answers));
        vo.setQuestions(buildQuestionStats(questions, answers));
        return vo;
    }

    @Override
    public List<ClassroomQuizVOs.StudentActivityVO> listForStudent(Long courseId, Authentication auth) {
        if (courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程ID不能为空");
        }
        courseAccessControl.assertCanReadCourse(courseId, auth);
        Long userId = com.aicourse.shared.security.AccessSupport.requirePrincipalId(auth);
        List<ClassroomQuizActivity> activities = this.list(new LambdaQueryWrapper<ClassroomQuizActivity>()
                .eq(ClassroomQuizActivity::getCourseId, courseId)
                .orderByDesc(ClassroomQuizActivity::getStartedAt));
        if (activities == null || activities.isEmpty()) {
            return List.of();
        }
        List<Long> ids = activities.stream().map(ClassroomQuizActivity::getId).toList();
        List<ClassroomQuizAnswer> mine = answerMapper.selectList(new LambdaQueryWrapper<ClassroomQuizAnswer>()
                .in(ClassroomQuizAnswer::getActivityId, ids)
                .eq(ClassroomQuizAnswer::getStudentId, userId));
        Map<Long, ClassroomQuizAnswer> byActivity = new HashMap<>();
        if (mine != null) {
            mine.forEach(answer -> byActivity.put(answer.getActivityId(), answer));
        }
        List<ClassroomQuizVOs.StudentActivityVO> rows = new ArrayList<>();
        for (ClassroomQuizActivity activity : activities) {
            rows.add(toStudentVO(activity, byActivity.get(activity.getId())));
        }
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ClassroomQuizVOs.SubmitResultVO submit(Long id, Map<Long, String> answers,
                                                  Integer timeSpent, Authentication auth) {
        ClassroomQuizActivity activity = requireActivity(id);
        courseAccessControl.assertCanReadCourse(activity.getCourseId(), auth);
        Long userId = com.aicourse.shared.security.AccessSupport.requirePrincipalId(auth);
        if (!ClassroomQuizActivity.STATUS_OPEN.equals(activity.getStatus())) {
            throw new BusinessException("随堂练习已结束，不能再提交");
        }
        assertWithinTimeLimit(activity, timeSpent);
        if (answerMapper.selectCount(new LambdaQueryWrapper<ClassroomQuizAnswer>()
                .eq(ClassroomQuizAnswer::getActivityId, id)
                .eq(ClassroomQuizAnswer::getStudentId, userId)) > 0) {
            throw new BusinessException("本活动已提交，不能重复作答");
        }
        List<Long> ids = questionIdsOf(activity);
        List<Question> questions = requireCourseQuestions(activity.getCourseId(), ids);
        Map<Long, String> submitted = answers == null ? Collections.emptyMap() : answers;

        BigDecimal total = BigDecimal.ZERO;
        BigDecimal full = BigDecimal.ZERO;
        int correct = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Question question : questions) {
            BigDecimal score = question.getScore() == null ? BigDecimal.ZERO : question.getScore();
            full = full.add(score);
            String studentAnswer = submitted.get(question.getId()) == null
                    ? "" : submitted.get(question.getId()).trim();
            String correctAnswer = grading.plainCorrectAnswer(question.getCorrectAnswers());
            boolean ok = grading.sameAnswer(correctAnswer, studentAnswer);
            if (ok) {
                correct++;
                total = total.add(score);
            } else if (!studentAnswer.isEmpty()) {
                recordWrong(userId, activity.getCourseId(), question.getId(), studentAnswer);
            }
            questionService.recordAnswerStats(question.getId(), ok);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("questionId", question.getId());
            row.put("studentAnswer", studentAnswer);
            row.put("correctAnswer", correctAnswer);
            row.put("correct", ok);
            row.put("score", ok ? score : BigDecimal.ZERO);
            row.put("explanation", question.getExplanation());
            rows.add(row);
        }

        ClassroomQuizAnswer answer = new ClassroomQuizAnswer();
        answer.setActivityId(id);
        answer.setStudentId(userId);
        answer.setAnswers(JsonUtils.toJson(submitted));
        answer.setResult(JsonUtils.toJson(rows));
        answer.setScore(total);
        answer.setFullScore(full);
        answer.setCorrectCount(correct);
        answer.setQuestionCount(questions.size());
        answer.setSubmittedAt(LocalDateTime.now());
        try {
            answerMapper.insert(answer);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("本活动已提交，不能重复作答");
        }
        return toSubmitResult(activity.getId(), answer, rows);
    }

    // ===================== 私有辅助 =====================

    private ClassroomQuizActivity requireActivity(Long id) {
        ClassroomQuizActivity activity = id == null ? null : this.getById(id);
        if (activity == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "随堂练习不存在");
        }
        return activity;
    }

    private List<Long> normalizeQuestionIds(List<Long> questionIds) {
        if (questionIds == null || questionIds.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "至少选择 1 道题");
        }
        if (questionIds.size() > MAX_QUESTIONS) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "一次最多 " + MAX_QUESTIONS + " 道题");
        }
        List<Long> ids = questionIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.size() != questionIds.size()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "题目不能重复或为空");
        }
        return ids;
    }

    /**
     * 只允许本课程的启用客观题：随堂练习要求即时判分，主观题没有可自动判定的标准答案。
     */
    private List<Question> requireCourseQuestions(Long courseId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "随堂练习题目不能为空");
        }
        List<Question> questions = questionService.listByIds(ids);
        Map<Long, Question> byId = new HashMap<>();
        if (questions != null) {
            questions.forEach(question -> byId.put(question.getId(), question));
        }
        List<Question> ordered = new ArrayList<>();
        for (Long id : ids) {
            Question question = byId.get(id);
            if (question == null || !java.util.Objects.equals(question.getCourseId(), courseId)
                    || !Boolean.TRUE.equals(question.getIsActive())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "题目不存在、已停用或不属于本课程");
            }
            if (!isObjective(question.getType())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "随堂练习只支持客观题");
            }
            ordered.add(question);
        }
        return ordered;
    }

    private static boolean isObjective(String type) {
        if (type == null) {
            return false;
        }
        String value = type.trim().toUpperCase(java.util.Locale.ROOT);
        return "SINGLE_CHOICE".equals(value) || "MULTIPLE_CHOICE".equals(value)
                || "TRUE_FALSE".equals(value);
    }

    private void assertWithinTimeLimit(ClassroomQuizActivity activity, Integer timeSpent) {
        Integer limit = activity.getTimeLimitSeconds();
        if (limit == null || limit <= 0 || activity.getStartedAt() == null) {
            return;
        }
        LocalDateTime deadline = activity.getStartedAt().plusSeconds(limit + TIME_LIMIT_GRACE_SECONDS);
        if (LocalDateTime.now().isAfter(deadline)
                || (timeSpent != null && timeSpent > limit + TIME_LIMIT_GRACE_SECONDS)) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "作答已超时（限时 " + limit + " 秒），本次提交未记录");
        }
    }

    private void recordWrong(Long userId, Long courseId, Long questionId, String wrongAnswer) {
        try {
            wrongQuestionService.recordWrongAnswerInNewTx(userId, questionId, courseId,
                    wrongAnswer, "CLASSROOM_QUIZ");
        } catch (RuntimeException e) {
            // 错题收录是派生数据，失败不连累本次判分提交
            log.warn("随堂练习错题收录失败: student={}, question={}, err={}",
                    userId, questionId, e.getMessage());
        }
    }

    private ClassroomQuizVOs.ActivityVO toActivityVO(ClassroomQuizActivity activity, int questionCount,
                                                      long submitted, long total, BigDecimal average) {
        ClassroomQuizVOs.ActivityVO vo = new ClassroomQuizVOs.ActivityVO();
        vo.setId(activity.getId());
        vo.setCourseId(activity.getCourseId());
        vo.setTitle(activity.getTitle());
        vo.setStatus(activity.getStatus());
        vo.setQuestionCount(questionCount);
        vo.setTimeLimitSeconds(activity.getTimeLimitSeconds());
        vo.setStartedAt(activity.getStartedAt());
        vo.setClosedAt(activity.getClosedAt());
        vo.setSubmittedCount(submitted);
        vo.setTotalCount(total);
        vo.setAverageScore(average);
        return vo;
    }

    private ClassroomQuizVOs.StudentActivityVO toStudentVO(ClassroomQuizActivity activity,
                                                           ClassroomQuizAnswer mine) {
        ClassroomQuizVOs.StudentActivityVO vo = new ClassroomQuizVOs.StudentActivityVO();
        vo.setId(activity.getId());
        vo.setCourseId(activity.getCourseId());
        vo.setTitle(activity.getTitle());
        vo.setStatus(activity.getStatus());
        vo.setQuestionCount(questionIdsOf(activity).size());
        vo.setTimeLimitSeconds(activity.getTimeLimitSeconds());
        vo.setStartedAt(activity.getStartedAt());
        vo.setClosedAt(activity.getClosedAt());
        vo.setSubmitted(mine != null);
        vo.setAccepting(isAccepting(activity));
        if (mine != null) {
            vo.setMyScore(mine.getScore());
            vo.setMyFullScore(mine.getFullScore());
            vo.setMyCorrectCount(mine.getCorrectCount());
            vo.setQuestions(questionRowsOf(activity, mine));
        } else {
            vo.setQuestions(questionRowsOf(activity, null));
        }
        return vo;
    }

    private boolean isAccepting(ClassroomQuizActivity activity) {
        if (!ClassroomQuizActivity.STATUS_OPEN.equals(activity.getStatus())) {
            return false;
        }
        Integer limit = activity.getTimeLimitSeconds();
        if (limit == null || limit <= 0 || activity.getStartedAt() == null) {
            return true;
        }
        return !LocalDateTime.now().isAfter(
                activity.getStartedAt().plusSeconds(limit + TIME_LIMIT_GRACE_SECONDS));
    }

    /** 学生题面：未提交时绝不带正确答案与解析；提交后从判分快照回填。 */
    private List<ClassroomQuizVOs.QuestionVO> questionRowsOf(ClassroomQuizActivity activity,
                                                             ClassroomQuizAnswer mine) {
        List<Question> questions = questionsOf(activity);
        Map<Long, Map<String, Object>> resultById = new HashMap<>();
        if (mine != null && mine.getResult() != null) {
            try {
                List<Map<String, Object>> rows = JSON.readValue(mine.getResult(), RESULT_LIST);
                if (rows != null) {
                    for (Map<String, Object> row : rows) {
                        Object raw = row.get("questionId");
                        if (raw != null) {
                            resultById.put(Long.valueOf(String.valueOf(raw)), row);
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("随堂练习判分快照解析失败: activity={}, student={}", activity.getId(), mine.getStudentId());
            }
        }
        List<ClassroomQuizVOs.QuestionVO> rows = new ArrayList<>();
        for (Question question : questions) {
            ClassroomQuizVOs.QuestionVO vo = new ClassroomQuizVOs.QuestionVO();
            vo.setId(question.getId());
            vo.setType(question.getType());
            vo.setContent(question.getContent());
            vo.setOptions(JsonColumnNormalizer.toStringList(question.getOptions()));
            vo.setScore(question.getScore());
            vo.setDifficulty(question.getDifficulty());
            Map<String, Object> result = resultById.get(question.getId());
            if (result != null) {
                vo.setStudentAnswer(stringValue(result.get("studentAnswer")));
                vo.setCorrect(booleanValue(result.get("correct")));
                vo.setCorrectAnswer(stringValue(result.get("correctAnswer")));
                vo.setExplanation(stringValue(result.get("explanation")));
            }
            rows.add(vo);
        }
        return rows;
    }

    private ClassroomQuizVOs.SubmitResultVO toSubmitResult(Long activityId, ClassroomQuizAnswer answer,
                                                           List<Map<String, Object>> rows) {
        ClassroomQuizVOs.SubmitResultVO vo = new ClassroomQuizVOs.SubmitResultVO();
        vo.setActivityId(activityId);
        vo.setScore(answer.getScore());
        vo.setFullScore(answer.getFullScore());
        vo.setPercentage(percentage(answer.getScore(), answer.getFullScore()));
        vo.setCorrectCount(answer.getCorrectCount());
        vo.setQuestionCount(answer.getQuestionCount());
        List<ClassroomQuizVOs.QuestionVO> questions = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            ClassroomQuizVOs.QuestionVO question = new ClassroomQuizVOs.QuestionVO();
            Object rawId = row.get("questionId");
            question.setId(rawId == null ? null : Long.valueOf(String.valueOf(rawId)));
            question.setStudentAnswer(stringValue(row.get("studentAnswer")));
            question.setCorrect(booleanValue(row.get("correct")));
            question.setCorrectAnswer(stringValue(row.get("correctAnswer")));
            question.setExplanation(stringValue(row.get("explanation")));
            Object score = row.get("score");
            if (score != null) {
                question.setScore(new BigDecimal(String.valueOf(score)));
            }
            questions.add(question);
        }
        vo.setQuestions(questions);
        return vo;
    }

    /** 读取态：题目后续被停用/删除时只跳过该题，不让历史活动整页 500。 */
    private List<Question> questionsOf(ClassroomQuizActivity activity) {
        List<Long> ids = questionIdsOf(activity);
        if (ids.isEmpty()) {
            return List.of();
        }
        List<Question> questions = questionService.listByIds(ids);
        Map<Long, Question> byId = new HashMap<>();
        if (questions != null) {
            questions.forEach(question -> byId.put(question.getId(), question));
        }
        List<Question> ordered = new ArrayList<>();
        for (Long id : ids) {
            Question question = byId.get(id);
            if (question != null && java.util.Objects.equals(question.getCourseId(), activity.getCourseId())
                    && Boolean.TRUE.equals(question.getIsActive())) {
                ordered.add(question);
            }
        }
        return ordered;
    }

    private List<Long> questionIdsOf(ClassroomQuizActivity activity) {
        if (activity == null || activity.getQuestionIds() == null || activity.getQuestionIds().isBlank()) {
            return List.of();
        }
        try {
            List<Long> ids = JSON.readValue(activity.getQuestionIds(), ID_LIST);
            return ids == null ? List.of() : ids;
        } catch (Exception e) {
            log.warn("随堂练习题目ID解析失败: activity={}", activity.getId());
            return List.of();
        }
    }

    private List<ClassroomQuizAnswer> answersOf(Long activityId) {
        List<ClassroomQuizAnswer> rows = answerMapper.selectList(new LambdaQueryWrapper<ClassroomQuizAnswer>()
                .eq(ClassroomQuizAnswer::getActivityId, activityId));
        return rows == null ? List.of() : rows;
    }

    private long enrolledCount(Long courseId) {
        return enrollmentMapper.selectCount(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getCourseId, courseId)
                .eq(CourseEnrollment::getIsActive, true)
                .eq(CourseEnrollment::getApprovalStatus, ENROLLMENT_APPROVED));
    }

    private BigDecimal averageScore(List<ClassroomQuizAnswer> answers) {
        if (answers == null || answers.isEmpty()) {
            return null;
        }
        BigDecimal sum = BigDecimal.ZERO;
        int counted = 0;
        for (ClassroomQuizAnswer answer : answers) {
            if (answer.getScore() != null) {
                sum = sum.add(answer.getScore());
                counted++;
            }
        }
        return counted == 0 ? null : sum.divide(BigDecimal.valueOf(counted), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal averagePercentage(List<ClassroomQuizAnswer> answers) {
        if (answers == null || answers.isEmpty()) {
            return null;
        }
        BigDecimal sum = BigDecimal.ZERO;
        int counted = 0;
        for (ClassroomQuizAnswer answer : answers) {
            BigDecimal percent = percentage(answer.getScore(), answer.getFullScore());
            if (percent != null) {
                sum = sum.add(percent);
                counted++;
            }
        }
        return counted == 0 ? null : sum.divide(BigDecimal.valueOf(counted), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal percentage(BigDecimal score, BigDecimal full) {
        if (full == null || full.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal safeScore = score == null ? BigDecimal.ZERO : score;
        return safeScore.divide(full, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .setScale(2, RoundingMode.HALF_UP);
    }

    private List<ClassroomQuizVOs.BucketVO> buildBuckets(List<ClassroomQuizAnswer> answers) {
        String[] labels = {"0-59", "60-69", "70-79", "80-89", "90-100"};
        long[] counts = new long[labels.length];
        for (ClassroomQuizAnswer answer : answers) {
            BigDecimal percent = percentage(answer.getScore(), answer.getFullScore());
            double value = percent == null ? 0 : percent.doubleValue();
            int index = value < 60 ? 0 : value < 70 ? 1 : value < 80 ? 2 : value < 90 ? 3 : 4;
            counts[index]++;
        }
        List<ClassroomQuizVOs.BucketVO> buckets = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            buckets.add(new ClassroomQuizVOs.BucketVO(labels[i], counts[i]));
        }
        return buckets;
    }

    private List<ClassroomQuizVOs.QuestionStatVO> buildQuestionStats(List<Question> questions,
                                                                     List<ClassroomQuizAnswer> answers) {
        Map<Long, long[]> counts = new HashMap<>();
        for (ClassroomQuizAnswer answer : answers) {
            if (answer.getResult() == null) {
                continue;
            }
            try {
                List<Map<String, Object>> rows = JSON.readValue(answer.getResult(), RESULT_LIST);
                if (rows == null) {
                    continue;
                }
                for (Map<String, Object> row : rows) {
                    Object raw = row.get("questionId");
                    if (raw == null) {
                        continue;
                    }
                    Long questionId = Long.valueOf(String.valueOf(raw));
                    long[] pair = counts.computeIfAbsent(questionId, ignored -> new long[2]);
                    if (!stringValue(row.get("studentAnswer")).isEmpty()) {
                        pair[0]++;
                    }
                    if (booleanValue(row.get("correct"))) {
                        pair[1]++;
                    }
                }
            } catch (Exception e) {
                log.warn("随堂练习分布解析失败: answer={}", answer.getId());
            }
        }
        List<ClassroomQuizVOs.QuestionStatVO> rows = new ArrayList<>();
        for (Question question : questions) {
            long[] pair = counts.getOrDefault(question.getId(), new long[2]);
            ClassroomQuizVOs.QuestionStatVO row = new ClassroomQuizVOs.QuestionStatVO();
            row.setId(question.getId());
            row.setContent(question.getContent());
            row.setAnsweredCount(pair[0]);
            row.setCorrectCount(pair[1]);
            row.setCorrectRate(pair[0] == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(pair[1])
                            .divide(BigDecimal.valueOf(pair[0]), 4, RoundingMode.HALF_UP)
                            .multiply(BigDecimal.valueOf(100))
                            .setScale(2, RoundingMode.HALF_UP));
            rows.add(row);
        }
        return rows;
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value != null && Boolean.parseBoolean(String.valueOf(value));
    }
}
