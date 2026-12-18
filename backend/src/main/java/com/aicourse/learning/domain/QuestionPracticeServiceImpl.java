package com.aicourse.learning.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.knowledge.domain.KnowledgePointNameUtils;
import com.aicourse.course.model.Course;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.learning.domain.QuestionPracticeService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.domain.AnswerNormalizer;
import com.aicourse.shared.persistence.JsonColumnNormalizer;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.learning.model.QuestionPracticeResultVO;
import com.aicourse.learning.model.QuestionPracticeVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 学生题库练习服务实现（P0-A1）。
 */
@Service
public class QuestionPracticeServiceImpl implements QuestionPracticeService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final QuestionService questionService;
    private final CourseService courseService;
    private final CourseAccessControl courseAccessControl;
    private final KnowledgePointService knowledgePointService;
    private final LearningRecordService learningRecordService;

    public QuestionPracticeServiceImpl(QuestionService questionService,
                                       CourseService courseService,
                                       CourseAccessControl courseAccessControl,
                                       KnowledgePointService knowledgePointService,
                                       LearningRecordService learningRecordService) {
        this.questionService = questionService;
        this.courseService = courseService;
        this.courseAccessControl = courseAccessControl;
        this.knowledgePointService = knowledgePointService;
        this.learningRecordService = learningRecordService;
    }

    @Override
    public Page<QuestionPracticeVO> listPracticeQuestions(Long courseId, String type, String difficulty,
                                                          long page, long size, Authentication auth) {
        return listPracticeQuestions(courseId, null, type, difficulty, page, size, auth);
    }

    @Override
    public Page<QuestionPracticeVO> listPracticeQuestions(Long courseId, Long knowledgePointId,
                                                          String type, String difficulty,
                                                          long page, long size, Authentication auth) {
        assertPracticeAllowed(courseId, auth);
        long safePage = Math.max(1, page);
        long safeSize = Math.max(1, Math.min(size, 100));
        LambdaQueryWrapper<Question> wrapper = new LambdaQueryWrapper<Question>()
                .eq(Question::getCourseId, courseId)
                .eq(Question::getIsActive, true)
                .eq(type != null && !type.isBlank(), Question::getType, type)
                .eq(difficulty != null && !difficulty.isBlank(), Question::getDifficulty, difficulty)
                .orderByDesc(Question::getCreatedAt);

        if (knowledgePointId != null) {
            KnowledgePoint point = requirePointInCourse(knowledgePointId, courseId);
            List<Question> matched = safeList(questionService.list(wrapper)).stream()
                    .filter(question -> java.util.Objects.equals(question.getCourseId(), courseId)
                            && Boolean.TRUE.equals(question.getIsActive()))
                    .filter(question -> questionMatchesPoint(question, point))
                    .toList();
            long offset = Math.min(Math.max(0L, (safePage - 1) * safeSize), matched.size());
            Page<QuestionPracticeVO> result = new Page<>(safePage, safeSize, matched.size());
            result.setRecords(matched.stream()
                    .skip(offset)
                    .limit(safeSize)
                    .map(QuestionPracticeVO::from)
                    .toList());
            return result;
        }

        Page<Question> questionPage = questionService.page(Page.of(safePage, safeSize), wrapper);
        Page<QuestionPracticeVO> result = Page.of(safePage, safeSize);
        if (questionPage == null) {
            result.setTotal(0);
            return result;
        }
        result.setTotal(questionPage.getTotal());
        result.setRecords(questionPage.getRecords().stream()
                .map(QuestionPracticeVO::from)
                .toList());
        return result;
    }

    @Override
    public QuestionPracticeResultVO checkAnswer(Long questionId, String answer, Authentication auth) {
        return checkAnswer(questionId, answer, null, auth);
    }

    @Override
    public QuestionPracticeResultVO checkAnswer(Long questionId, String answer, Long knowledgePointId,
                                                Authentication auth) {
        if (questionId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "题目ID不能为空");
        }
        Question question = questionService.getById(questionId);
        if (question == null || !Boolean.TRUE.equals(question.getIsActive())) {
            throw new BusinessException(ApiCode.NOT_FOUND, "题目不存在或已停用");
        }
        if (question.getCourseId() == null) {
            throw new BusinessException(ApiCode.FORBIDDEN, "该题目未归属课程，不能用于学生练习");
        }
        assertPracticeAllowed(question.getCourseId(), auth);
        KnowledgePoint point = knowledgePointId == null
                ? null
                : requirePointInCourse(knowledgePointId, question.getCourseId());
        if (point != null && !questionMatchesPoint(question, point)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该题目未关联当前知识点");
        }
        String correctAnswer = JsonColumnNormalizer.toPlainAnswer(question.getCorrectAnswers());
        String studentAnswer = JsonColumnNormalizer.toPlainAnswer(answer);
        boolean correct = AnswerNormalizer.normalize(correctAnswer)
                .equals(AnswerNormalizer.normalize(studentAnswer));

        Long studentId = courseAccessControl.isStudent(auth) ? AccessSupport.principalId(auth) : null;
        MasteryVO previousMastery = null;
        if (courseAccessControl.isStudent(auth)) {
            if (studentId == null) {
                throw new BusinessException(ApiCode.UNAUTHORIZED, "未登录或登录态无效");
            }
            if (point != null) {
                previousMastery = knowledgePointService.calculateMasteryDetail(point.getId(), studentId);
            }
            // 学生练习才算题库使用；教师/管理员预览判题不计入统计，避免污染正确率
            questionService.recordAnswerStats(questionId, correct);
            savePracticeRecord(question, point, correct, studentId);
        }

        QuestionPracticeResultVO result = new QuestionPracticeResultVO(
                question.getId(), correct, correctAnswer, question.getExplanation());
        if (point != null && studentId != null) {
            result.setKnowledgePointId(point.getId());
            MasteryVO current = knowledgePointService.calculateMasteryDetail(point.getId(), studentId);
            result.setPreviousMastery(previousMastery);
            result.setMastery(current);
            applyRetestOutcome(result, previousMastery, current);
        }
        return result;
    }

    /** 记录本次练习前后的掌握度变化，作为“补救后是否再测提升”的直接证据。 */
    private void applyRetestOutcome(QuestionPracticeResultVO result, MasteryVO previous, MasteryVO current) {
        BigDecimal before = previous == null ? null : previous.getScore();
        BigDecimal after = current == null ? null : current.getScore();
        if (after == null) {
            result.setRetestOutcome("UNKNOWN");
            return;
        }
        if (before == null) {
            result.setRetestOutcome("BASELINE");
            return;
        }
        BigDecimal delta = after.subtract(before);
        result.setMasteryDelta(delta);
        int cmp = delta.signum();
        result.setRetestOutcome(cmp > 0 ? "IMPROVED" : cmp < 0 ? "DECLINED" : "UNCHANGED");
    }

    @Override
    public void assertPracticeAllowed(Long courseId, Authentication auth) {
        if (courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程ID不能为空");
        }
        Course course = courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        // 先做成员关系/教师归属/管理员作用域校验，再判断教师开关，避免未选课学生探测课程设置。
        courseAccessControl.assertCanReadCourse(courseId, auth);
        if (courseAccessControl.isStudent(auth)
                && !Boolean.TRUE.equals(course.getQuestionPracticeEnabled())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "本课程教师尚未开放题库刷题");
        }
    }

    private KnowledgePoint requirePointInCourse(Long knowledgePointId, Long courseId) {
        KnowledgePoint point = knowledgePointService.getById(knowledgePointId);
        if (point == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "知识点不存在");
        }
        if (!java.util.Objects.equals(point.getCourseId(), courseId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "知识点不属于当前课程");
        }
        return point;
    }

    private static boolean questionMatchesPoint(Question question, KnowledgePoint point) {
        if (question == null || point == null || point.getName() == null) {
            return false;
        }
        String expected = KnowledgePointNameUtils.normalize(point.getName());
        return KnowledgePointNameUtils.split(question.getKnowledgePoints()).stream()
                .map(KnowledgePointNameUtils::normalize)
                .anyMatch(expected::equals);
    }

    private void savePracticeRecord(Question question, KnowledgePoint point,
                                    boolean correct, Long studentId) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("questionId", question.getId());
        if (point != null) {
            metadata.put("knowledgePointId", point.getId());
        }
        metadata.put("questionKnowledgePoints",
                KnowledgePointNameUtils.split(question.getKnowledgePoints()));
        metadata.put("correct", correct);

        LearningRecord record = new LearningRecord();
        record.setUserId(studentId);
        record.setCourseId(question.getCourseId());
        record.setActionType("PRACTICE_ANSWER");
        record.setDuration(0);
        try {
            record.setMetadata(JSON.writeValueAsString(metadata));
        } catch (Exception error) {
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "练习记录生成失败");
        }
        learningRecordService.save(record);
    }

    private static <T> List<T> safeList(List<T> source) {
        return source == null ? List.of() : source;
    }
}
