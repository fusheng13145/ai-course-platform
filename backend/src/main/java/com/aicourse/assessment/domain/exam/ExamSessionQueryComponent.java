package com.aicourse.assessment.domain.exam;

import com.aicourse.assessment.model.constant.ExamSessionStatus;
import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.model.Question;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.domain.ExamQuestionService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.assessment.model.ActiveExamSessionVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 考试会话查询组件：成绩报告 / 活跃会话 / 会话题目 / 我的会话与课程排名。
 * <p>拆分自原 ExamSessionServiceImpl（2026-08-29）。</p>
 */
@Slf4j
@Component
public class ExamSessionQueryComponent {

    private final ExamPaperService examPaperService;
    private final ExamQuestionService examQuestionService;
    private final ExamSessionMapper examSessionMapper;
    private final ObjectMapper objectMapper;
    private final CourseService courseService;
    private final UserService userService;
    private final QuestionService questionService;
    private final ExamSessionShuffleComponent shuffleComponent;

    /** 兼容旧测试的六参构造：不注入乱序依赖时退化为原始顺序出卷。 */
    public ExamSessionQueryComponent(ExamPaperService examPaperService,
                                     ExamQuestionService examQuestionService,
                                     ExamSessionMapper examSessionMapper,
                                     ObjectMapper objectMapper,
                                     CourseService courseService,
                                     UserService userService) {
        this(examPaperService, examQuestionService, examSessionMapper, objectMapper,
                courseService, userService, null, null);
    }

    @Autowired
    public ExamSessionQueryComponent(ExamPaperService examPaperService,
                                     ExamQuestionService examQuestionService,
                                     ExamSessionMapper examSessionMapper,
                                     ObjectMapper objectMapper,
                                     CourseService courseService,
                                     UserService userService,
                                     QuestionService questionService,
                                     ExamSessionShuffleComponent shuffleComponent) {
        this.examPaperService = examPaperService;
        this.examQuestionService = examQuestionService;
        this.examSessionMapper = examSessionMapper;
        this.objectMapper = objectMapper;
        this.courseService = courseService;
        this.userService = userService;
        this.questionService = questionService;
        this.shuffleComponent = shuffleComponent;
    }

    /**
     * 生成成绩报告
     */
    public Map<String, Object> generateScoreReport(Long sessionId) {
        log.info("生成考试会话");

        ExamSession session = examSessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException("考试会话不存在");
        }

        ExamPaper examPaper = examPaperService.getById(session.getExamPaperId());

        Map<String, Object> report = new HashMap<>();
        report.put("sessionId", session.getId());
        report.put("examPaperId", session.getExamPaperId());
        report.put("examPaperTitle", examPaper != null ? examPaper.getTitle() : "未知试卷");
        report.put("studentId", session.getStudentId());
        report.put("status", session.getStatus());
        report.put("startTime", session.getStartTime());
        report.put("submitTime", session.getSubmitTime());
        report.put("timeSpent", session.getTimeSpent());
        report.put("attemptNumber", session.getAttemptNumber());
        report.put("totalScore", session.getTotalScore());
        report.put("percentage", session.getPercentage());

        // 解析每题得分详情
        if (session.getQuestionScores() != null) {
            Map<Long, BigDecimal> scores = parseScoresJson(session.getQuestionScores());
            report.put("questionDetails", scores);
        }

        // 人工阅卷评语回传（2026-11-14 P1-8）：与 questionDetails 同键，供报告页展示教师评语
        if (session.getQuestionComments() != null && !"{}".equals(session.getQuestionComments().trim())) {
            try {
                Map<Long, String> comments = objectMapper.readValue(session.getQuestionComments(),
                        new com.fasterxml.jackson.core.type.TypeReference<Map<Long, String>>() {});
                report.put("questionComments", comments);
            } catch (Exception e) {
                log.warn("成绩报告评语解析失败，忽略评语块: sessionId={}, err={}", sessionId, e.getMessage());
            }
        }

        // 等级评定
        if (session.getPercentage() != null) {
            double pct = session.getPercentage().doubleValue();
            String gradeLevel;
            if (pct >= 90) {
                gradeLevel = "优秀";
            } else if (pct >= 80) {
                gradeLevel = "良好";
            } else if (pct >= 70) {
                gradeLevel = "中等";
            } else if (pct >= 60) {
                gradeLevel = "及格";
            } else {
                gradeLevel = "不及格";
            }
            report.put("gradeLevel", gradeLevel);
        }

        return report;
    }

    /**
     * 试卷回顾（学生 / 教师共用）：题目 + 本人作答 +（可选）标准答案与得分。
     *
     * <p>题目顺序与选项顺序沿用考试当场的快照（{@code question_order} / {@code option_orders}），
     * 否则学生回顾时看到的选项字母与实际作答位置不一致，会把「选对了」看成「选错了」。</p>
     *
     * @param withCorrectAnswer 是否下发标准答案与解析（由试卷 {@code show_correct_answer} 决定）
     * @param withScore         是否下发每题得分（由试卷 {@code show_score} 决定）
     */
    public List<Map<String, Object>> getSessionReview(Long sessionId, boolean withCorrectAnswer,
                                                      boolean withScore) {
        ExamSession session = examSessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException("考试会话不存在");
        }
        List<ExamQuestion> examQuestions = examQuestionService.list(
                new LambdaQueryWrapper<ExamQuestion>()
                        .eq(ExamQuestion::getExamPaperId, session.getExamPaperId())
                        .orderByAsc(ExamQuestion::getOrderIndex));
        if (examQuestions == null || examQuestions.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> actualIds = examQuestions.stream()
                .map(ExamQuestion::getQuestionId)
                .filter(Objects::nonNull)
                .toList();
        List<Long> displayOrder = shuffleComponent == null ? null
                : shuffleComponent.readQuestionOrder(session.getQuestionOrder(), actualIds);
        Map<Long, int[]> optionOrders = shuffleComponent == null
                ? Collections.emptyMap() : shuffleComponent.readOptionOrders(session.getOptionOrders());

        Map<Long, ExamQuestion> byQuestionId = new LinkedHashMap<>();
        for (ExamQuestion eq : examQuestions) {
            if (eq.getQuestionId() != null) {
                byQuestionId.putIfAbsent(eq.getQuestionId(), eq);
            }
        }
        Map<Long, Question> questionById = new HashMap<>();
        if (questionService != null && !actualIds.isEmpty()) {
            List<Question> questions = questionService.listByIds(actualIds);
            if (questions != null) {
                for (Question question : questions) {
                    if (question != null && question.getId() != null) {
                        questionById.put(question.getId(), question);
                    }
                }
            }
        }

        Map<String, Object> answers = parseAnswersJson(session.getAnswers());
        Map<Long, BigDecimal> scores = parseScoresJson(session.getQuestionScores());
        List<Long> orderedIds = displayOrder != null ? displayOrder : actualIds;

        List<Map<String, Object>> review = new ArrayList<>(orderedIds.size());
        for (Long questionId : orderedIds) {
            ExamQuestion eq = byQuestionId.get(questionId);
            if (eq == null) {
                continue;
            }
            Question question = questionById.get(questionId);
            Map<String, Object> item = new HashMap<>();
            item.put("questionId", questionId);
            item.put("orderIndex", eq.getOrderIndex());
            item.put("points", eq.getPoints());
            if (question != null) {
                item.put("type", question.getType());
                item.put("content", question.getContent());
                item.put("options", displayOptions(question, optionOrders.get(questionId)));
                if (withCorrectAnswer) {
                    item.put("correctAnswer", com.aicourse.shared.persistence.JsonColumnNormalizer
                            .toPlainAnswer(question.getCorrectAnswers()));
                    item.put("explanation", question.getExplanation());
                }
            }
            item.put("studentAnswer", answers.get(String.valueOf(questionId)));
            BigDecimal earned = scores.get(questionId);
            if (withScore && earned != null && earned.signum() >= 0) {
                item.put("score", earned);
            }
            item.put("pendingReview", earned != null && earned.signum() < 0);
            review.add(item);
        }
        return review;
    }

    /** 选项按当场展示顺序重排；无映射或解析失败时保留原顺序。 */
    private List<String> displayOptions(Question question, int[] mapping) {
        List<String> options = parseOptionsJson(question.getOptions());
        if (mapping == null || shuffleComponent == null) {
            return options;
        }
        return shuffleComponent.applyOptionOrder(options, mapping);
    }

    private Map<String, Object> parseAnswersJson(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json,
                    new TypeReference<Map<String, Object>>() {});
            return parsed == null ? Collections.emptyMap() : parsed;
        } catch (Exception e) {
            log.warn("考试作答 JSON 解析失败，回顾按无作答处理: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * 获取正在进行的考试列表（B-13 ⑤：VO 化，批量补全试卷名/课程/学生姓名）。
     *
     * <p>participantCount 口径＝同一 examPaperId 当前处于 STARTED 的会话数（不是课程总人数）。
     * 试卷、课程或用户缺失时对应展示字段为 null，会话行本身仍返回，不因关联缺失丢行。</p>
     */
    public List<ActiveExamSessionVO> getActiveExams() {
        List<ExamSession> sessions = examSessionMapper.selectList(new LambdaQueryWrapper<ExamSession>()
                .eq(ExamSession::getStatus, ExamSessionStatus.STARTED)
                .orderByDesc(ExamSession::getStartTime));
        if (sessions.isEmpty()) {
            return new ArrayList<>();
        }

        Set<Long> paperIds = new HashSet<>();
        Set<Long> studentIds = new HashSet<>();
        for (ExamSession s : sessions) {
            if (s.getExamPaperId() != null) paperIds.add(s.getExamPaperId());
            if (s.getStudentId() != null) studentIds.add(s.getStudentId());
        }

        Map<Long, ExamPaper> paperById = new HashMap<>();
        Set<Long> courseIds = new HashSet<>();
        if (!paperIds.isEmpty()) {
            for (ExamPaper p : examPaperService.listByIds(paperIds)) {
                paperById.put(p.getId(), p);
                if (p.getCourseId() != null) courseIds.add(p.getCourseId());
            }
        }
        Map<Long, Course> courseById = new HashMap<>();
        if (!courseIds.isEmpty()) {
            for (Course c : courseService.listByIds(courseIds)) {
                courseById.put(c.getId(), c);
            }
        }
        Map<Long, User> userById = new HashMap<>();
        if (!studentIds.isEmpty()) {
            for (User u : userService.listByIds(studentIds)) {
                userById.put(u.getId(), u);
            }
        }

        Map<Long, Integer> participantByPaper = new HashMap<>();
        for (ExamSession s : sessions) {
            if (s.getExamPaperId() != null) {
                participantByPaper.merge(s.getExamPaperId(), 1, Integer::sum);
            }
        }

        List<ActiveExamSessionVO> result = new ArrayList<>(sessions.size());
        for (ExamSession s : sessions) {
            ActiveExamSessionVO vo = new ActiveExamSessionVO();
            vo.setId(s.getId());
            vo.setExamPaperId(s.getExamPaperId());
            vo.setStudentId(s.getStudentId());
            vo.setStatus(s.getStatus());
            vo.setAttemptNumber(s.getAttemptNumber());
            vo.setStartTime(s.getStartTime());
            vo.setSubmitTime(s.getSubmitTime());
            vo.setTimeSpent(s.getTimeSpent());
            Integer participantCount = participantByPaper.get(s.getExamPaperId());
            vo.setParticipantCount(participantCount == null ? Integer.valueOf(0) : participantCount);

            ExamPaper paper = s.getExamPaperId() == null ? null : paperById.get(s.getExamPaperId());
            if (paper != null) {
                vo.setPaperTitle(paper.getTitle());
                vo.setCourseId(paper.getCourseId());
                Course course = paper.getCourseId() == null ? null : courseById.get(paper.getCourseId());
                if (course != null) {
                    vo.setCourseName(course.getName());
                }
            }
            User student = s.getStudentId() == null ? null : userById.get(s.getStudentId());
            if (student != null) {
                vo.setStudentName(student.getFullName() != null && !student.getFullName().isBlank()
                        ? student.getFullName() : student.getUsername());
            }
            result.add(vo);
        }
        return result;
    }

    /**
     * 获取会话题目列表。
     *
     * <p>兼容契约：仍含 questionId / orderIndex / score 三键。W-07 起附加两个键：</p>
     * <ul>
     *   <li>{@code question}：已隐藏正确答案的题目对象（与试卷级 GET 同口径），供前端直接消费；</li>
     *   <li>{@code optionOrder}：展示位→原题选项下标的 int[]，前端按它重排选项后渲染。</li>
     * </ul>
     * <p>题目顺序由会话固化的 questionOrder 决定；方案缺失/损坏时回退原 orderIndex 顺序。
     * 乱序依赖缺失（旧测试构造）时行为与历史完全一致。</p>
     */
    public List<Map<String, Object>> getSessionQuestions(Long sessionId) {
        ExamSession session = examSessionMapper.selectById(sessionId);
        if (session == null) return Collections.emptyList();
        List<ExamQuestion> examQuestions = examQuestionService.list(
                new LambdaQueryWrapper<ExamQuestion>()
                        .eq(ExamQuestion::getExamPaperId, session.getExamPaperId())
                        .orderByAsc(ExamQuestion::getOrderIndex));
        if (examQuestions == null || examQuestions.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> actualIds = examQuestions.stream()
                .map(ExamQuestion::getQuestionId)
                .filter(Objects::nonNull)
                .toList();
        List<Long> displayOrder = shuffleComponent == null ? null
                : shuffleComponent.readQuestionOrder(session.getQuestionOrder(), actualIds);
        Map<Long, int[]> optionOrders = shuffleComponent == null
                ? Collections.emptyMap() : shuffleComponent.readOptionOrders(session.getOptionOrders());

        Map<Long, ExamQuestion> byQuestionId = new LinkedHashMap<>();
        for (ExamQuestion eq : examQuestions) {
            if (eq.getQuestionId() != null) {
                byQuestionId.putIfAbsent(eq.getQuestionId(), eq);
            }
        }

        Map<Long, Question> questionById = Collections.emptyMap();
        if (shuffleComponent != null && questionService != null && !actualIds.isEmpty()) {
            questionById = new HashMap<>();
            List<Question> qs = questionService.listByIds(actualIds);
            if (qs != null) {
                for (Question q : qs) {
                    if (q != null && q.getId() != null) {
                        questionById.put(q.getId(), q);
                    }
                }
            }
        }

        List<Long> orderedIds = displayOrder != null ? displayOrder : actualIds;
        List<Map<String, Object>> result = new ArrayList<>(orderedIds.size());
        for (Long questionId : orderedIds) {
            ExamQuestion eq = byQuestionId.get(questionId);
            if (eq == null) continue;
            Map<String, Object> item = new HashMap<>();
            item.put("questionId", eq.getQuestionId());
            item.put("orderIndex", eq.getOrderIndex());
            item.put("score", eq.getPoints());
            if (shuffleComponent != null) {
                Question q = questionById.get(questionId);
                if (q != null) {
                    Question safe = toAnswerHidden(q);
                    // 服务端一次性重排选项为展示顺序，前端无需第二套重排逻辑（DRY）。
                    // 判分用同一 optionOrders 反解展示位字母，出卷与判分恒用同一份映射。
                    int[] mapping = optionOrders.get(questionId);
                    if (mapping != null) {
                        List<String> reordered = shuffleComponent.applyOptionOrder(
                                parseOptionsJson(safe.getOptions()), mapping);
                        try {
                            safe.setOptions(objectMapper.writeValueAsString(reordered));
                        } catch (JsonProcessingException e) {
                            log.warn("重排选项序列化失败，保留原选项顺序: questionId={}, err={}",
                                    questionId, e.getMessage());
                        }
                    }
                    item.put("question", safe);
                }
                item.put("optionOrder", optionOrders.get(questionId));
            }
            result.add(item);
        }
        return result;
    }

    /** 解析题库选项 JSON；字符串按换行兜底，异常返回空列表（此时乱序映射不生效）。 */
    private List<String> parseOptionsJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        String value = raw.trim();
        if (value.startsWith("[")) {
            try {
                List<String> parsed = objectMapper.readValue(value, new TypeReference<List<String>>() {});
                return parsed == null ? Collections.emptyList() : parsed;
            } catch (JsonProcessingException e) {
                log.warn("出卷选项非标准 JSON，跳过乱序: {}", e.getMessage());
                return Collections.emptyList();
            }
        }
        List<String> lines = new ArrayList<>();
        for (String line : value.split("\\r?\\n")) {
            if (!line.isBlank()) lines.add(line.trim());
        }
        return lines;
    }

    /** 出卷口径与学生端试卷接口一致：题干/选项可见，正确答案与解析不外泄。 */
    private Question toAnswerHidden(Question q) {
        Question safe = new Question();
        safe.setId(q.getId());
        safe.setCourseId(q.getCourseId());
        safe.setType(q.getType());
        safe.setContent(q.getContent());
        safe.setOptions(q.getOptions());
        safe.setDifficulty(q.getDifficulty());
        safe.setScore(q.getScore());
        safe.setUsageCount(q.getUsageCount());
        safe.setCorrectRate(q.getCorrectRate());
        return safe;
    }

    /**
     * 查询学生全部考试会话并附带课程维度排名。
     * 排名口径：同一课程下，学生所有含得分率（percentage）会话的平均得分率，
     * 与该课程全部参与学生同口径比较，降序得名次（并列同名次，占用位次）。
     */
    public List<Map<String, Object>> getMySessionsWithCourseRank(Long studentId) {
        List<ExamSession> sessions = examSessionMapper.selectList(new LambdaQueryWrapper<ExamSession>()
                .eq(ExamSession::getStudentId, studentId)
                .orderByDesc(ExamSession::getCreatedAt));
        if (sessions.isEmpty()) {
            return new ArrayList<>();
        }

        // 试卷 → 课程 映射
        Set<Long> paperIds = new HashSet<>();
        sessions.forEach(s -> {
            if (s.getExamPaperId() != null) paperIds.add(s.getExamPaperId());
        });
        Map<Long, Long> paperToCourse = new HashMap<>();
        Map<Long, List<Long>> courseToPapers = new HashMap<>();
        if (!paperIds.isEmpty()) {
            examPaperService.listByIds(paperIds).forEach(p -> {
                if (p.getCourseId() != null) {
                    paperToCourse.put(p.getId(), p.getCourseId());
                    courseToPapers.computeIfAbsent(p.getCourseId(), k -> new ArrayList<>()).add(p.getId());
                }
            });
        }

        // 课程 → (studentId → 平均得分率) → 排名
        Map<Long, int[]> courseRankInfo = computeCourseRank(studentId, courseToPapers);

        // 组装返回：原字段 + courseId / courseRank / courseTotalStudents
        List<Map<String, Object>> result = new ArrayList<>(sessions.size());
        for (ExamSession s : sessions) {
            Map<String, Object> item = objectMapper.convertValue(s,
                    new TypeReference<Map<String, Object>>() {});
            Long courseId = paperToCourse.get(s.getExamPaperId());
            item.put("courseId", courseId);
            int[] rank = courseId != null ? courseRankInfo.get(courseId) : null;
            item.put("courseRank", rank != null ? rank[0] : null);
            item.put("courseTotalStudents", rank != null ? rank[1] : null);
            result.add(item);
        }
        return result;
    }

    /**
     * 计算各课程内指定学生的排名与参与总人数。
     * 口径：课程内每个学生取其全部含 percentage 会话的平均得分率，降序排名。
     * @return courseId → [rank, totalStudents]；该课程无有效得分时不含该键
     */
    private Map<Long, int[]> computeCourseRank(Long studentId, Map<Long, List<Long>> courseToPapers) {
        Map<Long, int[]> rankInfo = new HashMap<>();
        for (Map.Entry<Long, List<Long>> entry : courseToPapers.entrySet()) {
            Long courseId = entry.getKey();
            List<Long> papers = entry.getValue();
            // 课程全部参与学生的会话（含未评分，percentage 为空不参与均分）
            List<ExamSession> courseSessions = examSessionMapper.selectList(new LambdaQueryWrapper<ExamSession>()
                    .in(ExamSession::getExamPaperId, papers)
                    .isNotNull(ExamSession::getPercentage));
            if (courseSessions.isEmpty()) continue;

            Map<Long, List<Double>> byStudent = new HashMap<>();
            for (ExamSession cs : courseSessions) {
                if (cs.getPercentage() == null || cs.getStudentId() == null) continue;
                byStudent.computeIfAbsent(cs.getStudentId(), k -> new ArrayList<>())
                        .add(cs.getPercentage().doubleValue());
            }
            if (byStudent.isEmpty() || !byStudent.containsKey(studentId)) continue;

            // 学生平均得分率降序；并列取相同名次（占位次）
            List<double[]> avgs = new ArrayList<>();
            byStudent.forEach((sid, scores) -> {
                double avg = scores.stream().mapToDouble(Double::doubleValue).average().orElse(0);
                avgs.add(new double[]{sid, avg});
            });
            avgs.sort((a, b) -> Double.compare(b[1], a[1]));
            double myAvg = byStudent.get(studentId).stream()
                    .mapToDouble(Double::doubleValue).average().orElse(0);
            int rank = 1;
            for (double[] a : avgs) {
                if (a[1] > myAvg) rank++;
                else break;
            }
            rankInfo.put(courseId, new int[]{rank, avgs.size()});
        }
        return rankInfo;
    }

    /**
     * 解析题目得分JSON字符串为Map（Jackson 严格解析，替代原手写字符串分割）
     */
    public Map<Long, BigDecimal> parseScoresJson(String json) {
        Map<Long, BigDecimal> result = new HashMap<>();
        if (json == null || json.isEmpty() || "{}".equals(json.trim())) {
            return result;
        }
        try {
            Map<Long, BigDecimal> parsed = objectMapper.readValue(json, new TypeReference<Map<Long, BigDecimal>>() {});
            if (parsed != null) {
                result.putAll(parsed);
            }
        } catch (JsonProcessingException e) {
            log.error("查询考试会话失败: {}", e.getMessage(), e);
            // 历史非法数据容错：返回空集合，不向上抛导致成绩查询失败
        }
        return result;
    }
}
